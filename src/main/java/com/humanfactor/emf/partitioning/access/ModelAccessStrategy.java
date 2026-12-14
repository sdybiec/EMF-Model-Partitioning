// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import java.util.function.Supplier;

import org.eclipse.emf.ecore.resource.ResourceSet;

import com.humanfactor.emf.partitioning.maintenance.DeltaSource;

/**
 * The transaction-support SPI (spec §11.2). {@code PartitionManager} and the
 * maintenance core depend only on this interface; the two concrete strategies
 * ({@link AccessMode#PLAIN} and {@link AccessMode#EMF_TRANSACTION}) differ solely
 * in change source, access wrapping, commit boundary, and in-process locking
 * (§11.3).
 *
 * <p>Fairness note (§11.4): in {@code PLAIN} mode {@link #read} and {@link #write}
 * are near-no-op pass-throughs, so the transaction path is not measured against a
 * plain path that pays a transaction-shaped tax.
 */
public interface ModelAccessStrategy {

    /** Which strategy this is. */
    AccessMode mode();

    /**
     * Run a read action within the strategy's read context.
     *
     * <p>Plain: invoke directly. EMF Transaction: run inside a read transaction
     * (so lazy proxy resolution triggered by navigation is permitted, §7.1).
     */
    <T> T read(Supplier<T> action);

    /**
     * Run a structural mutation within the strategy's write context.
     *
     * <p>Plain: acquire the per-partition lock(s) and invoke. EMF Transaction: run
     * inside a write transaction (a {@code RecordingCommand}) so the change is
     * atomic and rollback-able (§11.3, Layer-1).
     */
    void write(Runnable action);

    /**
     * The change source feeding the maintenance core (§11.2) — eager for plain,
     * batched for transaction.
     */
    DeltaSource changeSource();

    /**
     * Register the enforcement work to run at the commit boundary (§6.3).
     */
    void onCommitBoundary(Runnable enforcement);

    /**
     * Begin delivering deltas from the model. Plain attaches its {@code EContentAdapter}
     * to the resource set; EMF Transaction already listens on its editing domain (no-op).
     * Called by the manager after initial migration so migration is not observed.
     */
    void startObserving(ResourceSet resourceSet);

    /**
     * Called once by the partition manager that adopts this strategy, with the means to keep partitions
     * resident: for a strategy that keeps model state beyond a transaction, as an undo history does.
     * Plain: nothing to keep.
     */
    default void attach(PartitionHolds holds) {
    }

    /**
     * Called by the partition manager after it changed which partition objects are in: a save (which makes new
     * fragment roots partitions and deletes removed ones), a split, a merge. A strategy holding partitions for
     * objects ({@link #attach}) holds theirs again. Plain: nothing to do.
     */
    default void onRepartitioned() {
    }

    /**
     * Whether a write context is open on this thread whose changes the {@link #changeSource()} has not delivered
     * yet: an EMF Transaction write transaction, whose notifications reach the maintenance core only when it
     * commits. While one is open, the manager does not save a dirty partition to evict it: what the open
     * transaction changed in it (a move, a new fragment root) is not yet pending maintenance, and unloading the
     * partition would turn those objects into proxies before the commit reports them.
     *
     * <p>Plain: never (its change source delivers each change as it happens).
     */
    default boolean hasUndeliveredChanges() {
        return false;
    }

    /**
     * Run the registered enforcement now, at the manager's {@code save()} boundary —
     * directly for plain, inside a write transaction for EMF Transaction.
     */
    void fireCommitBoundary();

    /**
     * Whether this strategy serializes access to the model across threads itself, as EMF Transaction's editing domain
     * does. If it does not, the partition manager makes its operations exclusive: one thread's operation at a time
     * (docs/adr/0013-one-thread-at-a-time.md).
     *
     * <p>Plain: no.
     */
    default boolean serializesAccess() {
        return false;
    }

    /**
     * The partition manager reloaded these partitions from storage ({@code refresh}), or let them go
     * ({@code releaseModel}): their objects are new ones, or gone, and what still refers to the old ones (an undo
     * history) can no longer change them. Called under the manager's structural lock.
     *
     * <p>Plain: nothing to do.
     */
    default void onReloaded(java.util.Set<String> partitionIds) {
    }

    /**
     * Run {@code action}, the manager loading or unloading a partition, so that the application's transaction keeps
     * no record of it. Its notifications still reach every adapter as they are raised; only a transaction that
     * collects them, to give its listeners when it closes, keeps none, as they would keep the partition alive until
     * then.
     *
     * <p>Plain: nothing collects them; run it.
     *
     * @since 2.2.0
     */
    default void unrecorded(Runnable action) {
        action.run();
    }
}
