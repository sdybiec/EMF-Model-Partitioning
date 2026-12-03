// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.command.Command;
import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.change.ChangeDescription;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.InternalEList;
import org.eclipse.emf.transaction.ResourceSetChangeEvent;
import org.eclipse.emf.transaction.ResourceSetListenerImpl;
import org.eclipse.emf.transaction.RollbackException;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalEditingDomain;
import org.eclipse.emf.transaction.impl.TransactionalCommandStackImpl;
import org.eclipse.emf.transaction.util.CompositeChangeDescription;

/**
 * The transactional command stack of an editing domain whose resource set a partition manager splits into
 * partitions (spec §7.3, §11.3): it keeps resident the partitions its undo history refers to, up to a limit.
 *
 * <p>An undo or a redo replays a command's recorded changes onto the objects it changed. EMF's {@code unload()}
 * turns an evicted partition's objects into dead copies in place, so a command replayed after its partition was
 * evicted would change those copies, and the undo would be silently lost. So while a command is in the history,
 * on the undo or the redo side, the partitions of the objects its notifications came from are held
 * ({@link PartitionHolds}); they are released when it leaves the history: flushed, discarded by a new command
 * after an undo, or dropped as below.
 *
 * <p>A command executed without recording undo ({@code OPTION_NO_UNDO}, given or a default of the domain, as
 * {@code EmfTransactionModelAccessStrategy.setUndoEnabled(false)} sets) flushes the history: it cannot be undone,
 * and no command before it can be undone correctly past its changes.
 *
 * <p>The history holds at most {@link #setPartitionLimit a limit} of distinct partitions. When a new command
 * takes it past the limit, the oldest commands leave the history until it is back within it, the newest last:
 * one command that alone changes more partitions than the limit leaves the history empty. The application sees
 * this as {@code canUndo()} turning false sooner, never as an undo that does nothing.
 */
public class HistoryCommandStack extends TransactionalCommandStackImpl {

    /** The default {@linkplain #setPartitionLimit limit}: partitions the history keeps resident. */
    public static final int DEFAULT_PARTITION_LIMIT = 16;

    private final Map<Command, Entry> entries = new IdentityHashMap<>();
    /** The notifiers of the command being executed on this thread, collected at its commit; else {@code null}. */
    private final ThreadLocal<Set<Object>> collecting = new ThreadLocal<>();
    /** The recorded changes of the command being executed on this thread, taken at its commit; else {@code null}. */
    private final ThreadLocal<ChangeDescription[]> recording = new ThreadLocal<>();
    private PartitionHolds holds;
    private int partitionLimit = DEFAULT_PARTITION_LIMIT;
    private boolean listening;

    /**
     * A command in the history: the objects it changed, the partitions they are in, what holds those, and its
     * recorded changes, which its undo and redo apply ({@code null} if not known).
     */
    private record Entry(Set<Object> notifiers, Set<String> partitionIds, Runnable release, ChangeDescription change) {
    }

    /** Hold the history's partitions through {@code partitionHolds} from now on. */
    void bind(PartitionHolds partitionHolds) {
        this.holds = partitionHolds;
        if (!listening) {
            listening = true;
            getDomain().addResourceSetListener(new NotifierCollector());
        }
    }

    /** The most partitions the history keeps resident ({@link #DEFAULT_PARTITION_LIMIT} unless set). */
    public int partitionLimit() {
        return partitionLimit;
    }

    /**
     * Keep at most {@code limit} partitions resident for the history, dropping its oldest commands if it holds more
     * now. 0 keeps no history at all.
     */
    public void setPartitionLimit(int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("a partition limit cannot be negative: " + limit);
        }
        this.partitionLimit = limit;
        if (trim()) {
            notifyListeners();
        }
    }

    /** The ids of the partitions the history holds resident now. */
    public Set<String> heldPartitionIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (Command command : commandList) {
            Entry entry = entries.get(command);
            if (entry != null) {
                ids.addAll(entry.partitionIds());
            }
        }
        return ids;
    }

    /**
     * Run the command as an operation ({@code DefaultEvictionManager.operation()}): the partitions it changes stay
     * loaded until its transaction has committed, and the pass that then ends the operation may save and evict them.
     * Under EMF Transaction, edits are made in transactions, so each command is the operation that brackets them.
     */
    @Override
    public void execute(Command command, Map<?, ?> options) throws InterruptedException, RollbackException {
        AutoCloseable operation = operation();
        try {
            super.execute(command, options);
        } finally {
            end(operation);
        }
    }

    @Override
    protected void doExecute(Command command, Map<?, ?> options) throws InterruptedException, RollbackException {
        Set<Object> notifiers = new LinkedHashSet<>();
        ChangeDescription[] change = new ChangeDescription[1];
        Set<Object> outer = collecting.get();
        ChangeDescription[] outerChange = recording.get();
        collecting.set(notifiers);
        recording.set(change);
        try {
            super.doExecute(command, options);
        } finally {
            collecting.set(outer);
            recording.set(outerChange);
        }
        if (!recordsUndo(options)) {
            // Nothing was recorded, so this command cannot be undone, nor can any before it be undone correctly
            // past its changes; EMF's stack would offer them all the same.
            flush();
            return;
        }
        if (holds != null && containsIdentical(command) && command.canUndo() && !entries.containsKey(command)) {
            Set<String> ids = holds.partitionIdsOf(objectsOf(notifiers, change[0]));
            entries.put(command, new Entry(notifiers, ids, holds.hold(ids), change[0]));
        }
        boolean trimmed = trim();
        releaseDeparted();
        if (trimmed) {
            notifyListeners();
        }
    }

    /**
     * Hold the partitions the history's objects are in now. A save makes a new fragment root a partition of its
     * own, a split moves objects into one, a merge out of one: a command's objects may no longer be where they were
     * when it ran, and the partitions they are in now are what its undo needs. The partition manager calls this
     * after each ({@link ModelAccessStrategy#onRepartitioned}). May drop old commands, if the history now holds
     * more partitions than the limit.
     */
    void refresh() {
        if (holds == null) {
            return;
        }
        for (Map.Entry<Command, Entry> each : entries.entrySet()) {
            Entry entry = each.getValue();
            relocateProxies(entry.change());
            Set<String> ids = holds.partitionIdsOf(objectsOf(entry.notifiers(), entry.change()));
            if (!ids.equals(entry.partitionIds())) {
                Runnable release = holds.hold(ids); // hold the new before releasing the old: none is let go between
                entry.release().run();
                each.setValue(new Entry(entry.notifiers(), ids, release, entry.change()));
            }
        }
        if (trim()) {
            notifyListeners();
        }
    }

    /**
     * The partition manager reloaded {@code partitionIds} ({@code refresh}) or let them go ({@code releaseModel}):
     * the objects a command recorded changes to in them are dead copies, and undoing or redoing it would change
     * those, and leave the live model as it is. Drop every command that touched one of them, and, as undo goes newest
     * first, every older one too; drop the commands to redo if any touched one.
     */
    void forget(Set<String> partitionIds) {
        int newest = -1;
        for (int i = 0; i <= top && i < commandList.size(); i++) {
            Entry entry = entries.get(commandList.get(i));
            if (entry != null && !java.util.Collections.disjoint(entry.partitionIds(), partitionIds)) {
                newest = i;
            }
        }
        boolean dropRedo = false;
        for (int i = top + 1; i < commandList.size(); i++) {
            Entry entry = entries.get(commandList.get(i));
            if (entry != null && !java.util.Collections.disjoint(entry.partitionIds(), partitionIds)) {
                dropRedo = true;
            }
        }
        if (newest < 0 && !dropRedo) {
            return;
        }
        if (dropRedo) {
            while (commandList.size() > top + 1) {
                drop(commandList.remove(commandList.size() - 1));
            }
            if (saveIndex > top) {
                saveIndex = -2; // the saved state was ahead, among the commands dropped
            }
        }
        for (int i = 0; i <= newest; i++) {
            Command oldest = commandList.remove(0);
            top--;
            saveIndex = saveIndex > 0 ? saveIndex - 1 : -2;
            drop(oldest);
        }
        notifyListeners();
    }

    /** Let go of a command the history no longer has. */
    private void drop(Command command) {
        if (mostRecentCommand == command) {
            mostRecentCommand = null;
        }
        Entry entry = entries.remove(command);
        if (entry != null) {
            entry.release().run();
        }
        command.dispose();
    }

    /** Undo as an operation, as {@link #execute(Command, Map)} runs a command. */
    @Override
    public void undo() {
        AutoCloseable operation = operation();
        try {
            super.undo();
            releaseDeparted();
        } finally {
            end(operation);
        }
    }

    /** Redo as an operation, as {@link #execute(Command, Map)} runs a command. */
    @Override
    public void redo() {
        AutoCloseable operation = operation();
        try {
            super.redo();
            releaseDeparted();
        } finally {
            end(operation);
        }
    }

    /** An operation of the partition manager this stack is bound to, if any. */
    private AutoCloseable operation() {
        return holds == null ? () -> { } : holds.operation();
    }

    private static void end(AutoCloseable operation) {
        try {
            operation.close();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("ending an operation failed", e);
        }
    }

    @Override
    public void flush() {
        super.flush();
        releaseDeparted();
    }

    @Override
    public void dispose() {
        super.dispose();
        releaseDeparted();
    }

    /**
     * Point the proxies in {@code change}, the values an undo or redo would put back, at where their targets are now.
     * A merge or split moves objects to other partitions and rewrites the proxies in loaded partitions, but not
     * these: an undo would put back a reference to a partition the merge deleted. Resolves nothing.
     */
    private void relocateProxies(ChangeDescription change) {
        relocateProxies(change, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private void relocateProxies(ChangeDescription change, Set<EObject> visited) {
        if (change == null) {
            return;
        }
        if (change instanceof CompositeChangeDescription composite) {
            // A transaction's changes nest its children's; the composite's own maps are views over them that EMF
            // cannot iterate (BasicEMap fails with an ArrayStoreException), so each child is walked instead.
            for (ChangeDescription child : childrenOf(composite)) {
                relocateProxies(child, visited);
            }
            return;
        }
        relocateWithin(change, visited); // feature and list changes, and the objects an undo puts back
    }

    /**
     * The objects whose partitions a command's undo and redo need loaded: the ones it changed, and the ones its
     * recorded changes refer to and put back by reference. A moved book is neither of the lists it moved between;
     * once a split makes it a partition of its own, that partition is none of theirs either. Evicted, the book the
     * changes refer to was a dead copy, and the undo put it back in place of the live one, which it took out.
     */
    private Set<Object> objectsOf(Set<Object> notifiers, ChangeDescription change) {
        Set<Object> objects = Collections.newSetFromMap(new IdentityHashMap<>());
        objects.addAll(notifiers);
        referencedBy(change, objects);
        return objects;
    }

    /** Add the objects in a resource that {@code change}'s tree refers to. Resolves nothing. */
    private static void referencedBy(ChangeDescription change, Set<Object> into) {
        if (change == null) {
            return;
        }
        if (change instanceof CompositeChangeDescription composite) {
            for (ChangeDescription child : childrenOf(composite)) { // its own maps cannot be iterated: see relocateProxies
                referencedBy(child, into);
            }
            return;
        }
        for (var contents = EcoreUtil.getAllContents(java.util.List.of(change), false); contents.hasNext(); ) {
            if (!(contents.next() instanceof EObject part)) {
                continue;
            }
            for (var values = ((InternalEList<?>) part.eCrossReferences()).basicIterator(); values.hasNext(); ) {
                if (values.next() instanceof EObject value && !value.eIsProxy() && value.eResource() != null) {
                    into.add(value);
                }
            }
        }
    }

    /**
     * Point the proxies {@code root}'s tree refers to at where their targets are now, and those of the detached
     * objects it refers to: what a removal took out of the model, kept whole for the undo that puts it back, with
     * its own references as they were. Resolves nothing.
     */
    private void relocateWithin(EObject root, Set<EObject> visited) {
        for (var contents = EcoreUtil.getAllContents(java.util.List.of(root), false); contents.hasNext(); ) {
            Object next = contents.next();
            if (!(next instanceof EObject object) || object.eIsProxy() || !visited.add(object)) {
                continue;
            }
            for (var values = ((InternalEList<?>) object.eCrossReferences()).basicIterator(); values.hasNext(); ) {
                if (!(values.next() instanceof InternalEObject value)) {
                    continue;
                }
                if (value.eIsProxy()) {
                    URI now = value.eProxyURI() == null ? null : holds.relocated(value.eProxyURI());
                    if (now != null && !now.equals(value.eProxyURI())) {
                        value.eSetProxyURI(now);
                    }
                } else if (value.eResource() == null && !visited.contains(value)) {
                    EObject top = value;
                    while (top.eContainer() != null && !top.eContainer().eIsProxy()) {
                        top = top.eContainer();
                    }
                    if (top.eResource() == null) {
                        relocateWithin(top, visited); // detached: no merge or split rewrote it
                    }
                }
            }
        }
    }

    /** The changes a composite holds. EMF Transaction keeps them private; 1.10 names the field {@code changes}. */
    @SuppressWarnings("unchecked")
    private static List<ChangeDescription> childrenOf(CompositeChangeDescription composite) {
        try {
            java.lang.reflect.Field changes = CompositeChangeDescription.class.getDeclaredField("changes");
            changes.setAccessible(true);
            return List.copyOf((List<ChangeDescription>) changes.get(composite));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return List.of(); // another EMF Transaction: leave the proxies as recorded
        }
    }

    /** Whether a transaction with {@code options} records undo: unless {@code OPTION_NO_UNDO}, given or by default. */
    private boolean recordsUndo(Map<?, ?> options) {
        Object noUndo = options != null && options.containsKey(Transaction.OPTION_NO_UNDO)
                ? options.get(Transaction.OPTION_NO_UNDO)
                : getDomain() instanceof TransactionalEditingDomain.DefaultOptions defaults
                        ? defaults.getDefaultTransactionOptions().get(Transaction.OPTION_NO_UNDO) : null;
        return !Boolean.TRUE.equals(noUndo);
    }

    /** Release what the commands no longer in the history held. */
    private void releaseDeparted() {
        Set<Command> present = Collections.newSetFromMap(new IdentityHashMap<>());
        present.addAll(commandList);
        for (Command command : new ArrayList<>(entries.keySet())) {
            if (!present.contains(command)) {
                entries.remove(command).release().run();
            }
        }
    }

    /**
     * Drop the oldest commands while the history holds more partitions than the limit. {@code BasicCommandStack}
     * keeps its history unbounded and has no way to drop its oldest entry, so this adjusts its indexes: {@code top}
     * moves down with the list, and a save point that leaves the history can no longer be returned to.
     *
     * @return whether anything was dropped
     */
    private boolean trim() {
        boolean trimmed = false;
        while (!commandList.isEmpty() && heldPartitionIds().size() > partitionLimit) {
            Command oldest = commandList.remove(0);
            top--;
            saveIndex = saveIndex > 0 ? saveIndex - 1 : -2; // -2: the saved state is gone, never equal to top
            if (mostRecentCommand == oldest) {
                mostRecentCommand = null;
            }
            Entry entry = entries.remove(oldest);
            if (entry != null) {
                entry.release().run();
            }
            oldest.dispose();
            trimmed = true;
        }
        return trimmed;
    }

    private boolean containsIdentical(Command command) {
        for (Command each : commandList) {
            if (each == command) {
                return true;
            }
        }
        return false;
    }

    /** Collects, at its commit, the notifiers of the command this stack is executing on the thread. */
    private final class NotifierCollector extends ResourceSetListenerImpl {

        @Override
        public boolean isPostcommitOnly() {
            return true;
        }

        @Override
        public void resourceSetChanged(ResourceSetChangeEvent event) {
            Set<Object> notifiers = collecting.get();
            Transaction transaction = event.getTransaction();
            ChangeDescription[] change = recording.get();
            if (change != null && transaction != null && !Boolean.TRUE.equals(
                    transaction.getOptions().get(Transaction.OPTION_IS_UNDO_REDO_TRANSACTION))) {
                change[0] = transaction.getChangeDescription();
            }
            if (notifiers == null || transaction != null
                    && Boolean.TRUE.equals(transaction.getOptions().get(Transaction.OPTION_IS_UNDO_REDO_TRANSACTION))) {
                return;
            }
            for (Notification notification : event.getNotifications()) {
                if (notification.getNotifier() != null) {
                    notifiers.add(notification.getNotifier());
                }
            }
        }
    }
}
