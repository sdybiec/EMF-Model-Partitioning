package com.humanfactor.emf.partitioning.maintenance;

/**
 * A source of normalized deltas, supplied by the active {@code ModelAccessStrategy}
 * (spec §11.2). The maintenance core subscribes to it.
 *
 * <p>Implementations differ only in cadence (§6.1):
 * <ul>
 *   <li><b>plain</b> — an {@code EContentAdapter} on the {@code ResourceSet}
 *       normalizes each {@code Notification} and emits it eagerly;</li>
 *   <li><b>EMF Transaction</b> — a post-commit {@code ResourceSetListener}
 *       normalizes and <em>dedupes</em> the transaction's notifications, emitting
 *       the batch at commit.</li>
 * </ul>
 */
public interface DeltaSource {

    /** Register a listener (typically the {@link MaintenanceCore}) to receive deltas. */
    void subscribe(DeltaListener listener);
}
