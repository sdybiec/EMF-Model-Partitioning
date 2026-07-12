package com.humanfactor.emf.partitioning.access;

import java.util.function.Supplier;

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
     * Register work to run at the commit boundary (§6.3): explicit {@code save()}
     * for plain, write-transaction commit for EMF Transaction. This is where
     * enforcement (phase 2) is triggered.
     */
    void onCommitBoundary(Runnable enforcement);
}
