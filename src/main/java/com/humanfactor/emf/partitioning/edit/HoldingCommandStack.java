// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.PartitionLifecycleListener;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.eclipse.emf.common.command.Command;
import org.eclipse.emf.common.command.CommandWrapper;
import org.eclipse.emf.common.command.CompoundCommand;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.edit.command.AddCommand;
import org.eclipse.emf.edit.command.DeleteCommand;
import org.eclipse.emf.edit.command.MoveCommand;
import org.eclipse.emf.edit.command.RemoveCommand;
import org.eclipse.emf.edit.command.ReplaceCommand;
import org.eclipse.emf.edit.command.SetCommand;

/**
 * A command stack whose undo and redo work after an eviction. A command keeps the objects it was executed on, and
 * once their partition is evicted those are dead copies: undoing the command would write to them, and Tessera
 * refuses ({@code StaleObjectException}). This stack keeps the partitions of the objects each command in its history
 * acts on loaded ({@link DefaultPartitionManager#hold}) while the command is undoable or redoable, and releases them
 * when the command leaves the history: when it is discarded by a new command after an undo, or by {@link #flush}.
 *
 * <p>So that the history cannot keep the whole model in memory, it holds at most {@code maxHeldPartitions}
 * partitions. When a new command would take it past that, the oldest commands are dropped from the history, as a
 * history limit drops them, until it fits again; the newest command is always kept. The application is told how many
 * were dropped, to tell the user that undo now goes back less far.
 *
 * <p>The holds start before the command runs, not after: running a command can load other partitions and so evict,
 * and an object the command was given must not become a dead copy halfway through. EMF.Edit's {@link RemoveCommand}
 * finds what it removes by walking its owner's list, which loads every partition in it; without the hold, the walk
 * could evict the object being removed, and the command failed. A removed object whose partition was evicted while
 * the command ran was a proxy afterwards, and undoing the removal put the proxy back. A command that does not join the
 * history releases them when it returns.
 *
 * <p>The objects a command acts on are, by default, the owners of EMF.Edit's basic commands ({@link SetCommand},
 * {@link AddCommand}, {@link RemoveCommand}, {@link MoveCommand}, {@link ReplaceCommand}) and the objects they add,
 * remove, move or set, found through compound and wrapper commands ({@link CompoundCommand}, {@link CommandWrapper},
 * so {@code CreateChildCommand} too); the objects a {@link DeleteCommand} deletes, before it has prepared; and each
 * command's affected objects with their containers. An application with commands of its own overrides
 * {@link #objectsOf}.
 *
 * <p>A command that fails is handed to the application, as {@link ReportingCommandStack} does.
 *
 * @since 2.5.0
 */
public class HoldingCommandStack extends ReportingCommandStack {

    private final DefaultPartitionManager manager;
    private final int maxHeldPartitions;
    private final IntConsumer onTrimmed;
    /** For each command in {@link #commandList}, at the same index: the partitions it holds, and the hold. */
    private final List<Held> held = new ArrayList<>();

    private record Held(Set<String> partitionIds, DefaultEvictionManager.Hold hold) {
        void release() {
            if (hold != null) {
                hold.close();
            }
        }
    }

    /**
     * A command stack over {@code manager}'s model whose history holds at most {@code maxHeldPartitions} partitions.
     *
     * @param onError told of each exception a command throws
     * @param onTrimmed told how many of the oldest commands were dropped to stay within the limit
     */
    public HoldingCommandStack(DefaultPartitionManager manager, int maxHeldPartitions,
                               Consumer<? super Exception> onError, IntConsumer onTrimmed) {
        super(onError);
        if (maxHeldPartitions < 1) {
            throw new IllegalArgumentException("a history holds at least one partition: " + maxHeldPartitions);
        }
        this.manager = Objects.requireNonNull(manager, "manager");
        this.maxHeldPartitions = maxHeldPartitions;
        this.onTrimmed = Objects.requireNonNull(onTrimmed, "onTrimmed");
        manager.addLifecycleListener(new PartitionLifecycleListener() {
            @Override
            public void saved() {
                rehold();
            }
        });
    }

    /**
     * After a save, holds again the partitions of every command in the history: the save gave the objects a command
     * created their own partitions, which the history must hold too, or the budget evicts them before Undo needs them.
     * The new holds are taken before the old are released, so nothing the history held is evicted between.
     */
    private void rehold() {
        for (int index = 0; index < held.size() && index < commandList.size(); index++) {
            Held before = held.get(index);
            Held now = hold(commandList.get(index));
            if (now.partitionIds().equals(before.partitionIds())) {
                now.release();
            } else {
                held.set(index, now);
                before.release();
            }
        }
    }

    @Override
    public void execute(Command command) {
        Held running = command == null ? new Held(Set.of(), null) : hold(command); // while it prepares and runs
        try {
            int topBefore = top;
            super.execute(command);
            if (top != topBefore + 1 || top >= commandList.size() || commandList.get(top) != command) {
                return; // not added to the history: it could not execute, or it failed
            }
            while (held.size() > top) {
                held.remove(held.size() - 1).release(); // the redo side, which the new command discarded
            }
            held.add(hold(command)); // taken before the running hold is released, so nothing is evicted between
            trim();
        } finally {
            running.release();
        }
    }

    @Override
    public void flush() {
        super.flush();
        held.forEach(Held::release);
        held.clear();
    }

    /** The IDs of the partitions the history holds now. */
    public Set<String> heldPartitionIds() {
        Set<String> ids = new LinkedHashSet<>();
        held.forEach(h -> ids.addAll(h.partitionIds()));
        return ids;
    }

    /**
     * The objects {@code command} acts on, whose partitions its undo and redo need loaded. Override it for commands
     * of the application's own; objects that are dead copies or in no partition are left out.
     */
    protected Collection<EObject> objectsOf(Command command) {
        Set<EObject> objects = new LinkedHashSet<>();
        collect(command, objects);
        return objects;
    }

    private static void collect(Command command, Set<EObject> objects) {
        if (command instanceof CompoundCommand compound) {
            compound.getCommandList().forEach(c -> collect(c, objects));
        } else if (command instanceof CommandWrapper wrapper && wrapper.getCommand() != null) {
            collect(wrapper.getCommand(), objects);
        }
        EObject owner = null;
        if (command instanceof DeleteCommand delete) {
            addObjects(delete.getCollection(), objects); // before it prepares, its compound holds nothing yet
        }
        if (command instanceof SetCommand set) {
            owner = set.getOwner();
            addObject(set.getValue(), objects);
        } else if (command instanceof AddCommand add) {
            owner = add.getOwner();
            addObjects(add.getCollection(), objects);
        } else if (command instanceof RemoveCommand remove) {
            owner = remove.getOwner();
            addObjects(remove.getCollection(), objects);
        } else if (command instanceof MoveCommand move) {
            owner = move.getOwner();
            addObject(move.getValue(), objects);
        } else if (command instanceof ReplaceCommand replace) {
            owner = replace.getOwner();
            addObject(replace.getValue(), objects);
            addObjects(replace.getCollection(), objects);
        }
        if (owner != null) {
            objects.add(owner);
        }
        Collection<?> affectedObjects = command.getAffectedObjects();
        for (Object affected : affectedObjects == null ? List.of() : affectedObjects) { // null before it runs
            if (affected instanceof EObject object) {
                objects.add(object);
                if (object.eContainer() != null) {
                    objects.add(object.eContainer());
                }
            }
        }
    }

    private static void addObject(Object value, Set<EObject> objects) {
        if (value instanceof EObject object) {
            objects.add(object);
        }
    }

    private static void addObjects(Collection<?> values, Set<EObject> objects) {
        if (values != null) {
            values.forEach(value -> addObject(value, objects));
        }
    }

    private Held hold(Command command) {
        Map<String, EObject> byPartition = new LinkedHashMap<>();
        for (EObject object : objectsOf(command)) {
            if (object == null || object.eIsProxy()) {
                continue;
            }
            Partition partition = manager.partitionOf(object);
            if (partition != null) {
                byPartition.putIfAbsent(partition.id(), object);
            }
        }
        if (byPartition.isEmpty()) {
            return new Held(Set.of(), null);
        }
        return new Held(Set.copyOf(byPartition.keySet()),
                manager.hold(byPartition.values().toArray(EObject[]::new)));
    }

    /** Drops the oldest undoable commands until the history holds at most the limit; keeps the newest. */
    private void trim() {
        int dropped = 0;
        while (heldPartitionIds().size() > maxHeldPartitions && top > 0) {
            held.remove(0).release();
            commandList.remove(0).dispose();
            top--;
            if (saveIndex >= 0) {
                saveIndex--;
            }
            dropped++;
        }
        if (dropped > 0) {
            onTrimmed.accept(dropped);
            notifyListeners();
        }
    }
}
