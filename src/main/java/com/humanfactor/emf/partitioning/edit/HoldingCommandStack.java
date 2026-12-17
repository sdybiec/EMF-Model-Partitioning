// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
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
 * <p>The objects a command acts on are, by default, the owners of EMF.Edit's basic commands ({@link SetCommand},
 * {@link AddCommand}, {@link RemoveCommand}, {@link MoveCommand}, {@link ReplaceCommand}), found through compound and
 * wrapper commands ({@link CompoundCommand}, {@link CommandWrapper}, so {@code DeleteCommand} and
 * {@code CreateChildCommand} too), and each command's affected objects with their containers. An application with
 * commands of its own overrides {@link #objectsOf}.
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
    }

    @Override
    public void execute(Command command) {
        int topBefore = top;
        super.execute(command);
        if (top != topBefore + 1 || top >= commandList.size() || commandList.get(top) != command) {
            return; // not added to the history: it could not execute, or it failed
        }
        while (held.size() > top) {
            held.remove(held.size() - 1).release(); // the redo side, which the new command discarded
        }
        held.add(hold(command));
        trim();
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
        if (command instanceof SetCommand set) {
            owner = set.getOwner();
        } else if (command instanceof AddCommand add) {
            owner = add.getOwner();
        } else if (command instanceof RemoveCommand remove) {
            owner = remove.getOwner();
        } else if (command instanceof MoveCommand move) {
            owner = move.getOwner();
        } else if (command instanceof ReplaceCommand replace) {
            owner = replace.getOwner();
        }
        if (owner != null) {
            objects.add(owner);
        }
        for (Object affected : command.getAffectedObjects()) {
            if (affected instanceof EObject object) {
                objects.add(object);
                if (object.eContainer() != null) {
                    objects.add(object.eContainer());
                }
            }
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
