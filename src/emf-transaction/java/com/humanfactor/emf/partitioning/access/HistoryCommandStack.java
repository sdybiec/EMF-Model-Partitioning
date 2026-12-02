// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.command.Command;
import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.transaction.ResourceSetChangeEvent;
import org.eclipse.emf.transaction.ResourceSetListenerImpl;
import org.eclipse.emf.transaction.RollbackException;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalEditingDomain;
import org.eclipse.emf.transaction.impl.TransactionalCommandStackImpl;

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
    private PartitionHolds holds;
    private int partitionLimit = DEFAULT_PARTITION_LIMIT;
    private boolean listening;

    /** A command in the history: the objects it changed, the partitions they are in, and what holds those. */
    private record Entry(Set<Object> notifiers, Set<String> partitionIds, Runnable release) {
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

    @Override
    protected void doExecute(Command command, Map<?, ?> options) throws InterruptedException, RollbackException {
        Set<Object> notifiers = new LinkedHashSet<>();
        Set<Object> outer = collecting.get();
        collecting.set(notifiers);
        try {
            super.doExecute(command, options);
        } finally {
            collecting.set(outer);
        }
        if (!recordsUndo(options)) {
            // Nothing was recorded, so this command cannot be undone, nor can any before it be undone correctly
            // past its changes; EMF's stack would offer them all the same.
            flush();
            return;
        }
        if (holds != null && containsIdentical(command) && command.canUndo() && !entries.containsKey(command)) {
            Set<String> ids = holds.partitionIdsOf(notifiers);
            entries.put(command, new Entry(notifiers, ids, holds.hold(ids)));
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
            Set<String> ids = holds.partitionIdsOf(entry.notifiers());
            if (!ids.equals(entry.partitionIds())) {
                Runnable release = holds.hold(ids); // hold the new before releasing the old: none is let go between
                entry.release().run();
                each.setValue(new Entry(entry.notifiers(), ids, release));
            }
        }
        if (trim()) {
            notifyListeners();
        }
    }

    @Override
    public void undo() {
        super.undo();
        releaseDeparted();
    }

    @Override
    public void redo() {
        super.redo();
        releaseDeparted();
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
