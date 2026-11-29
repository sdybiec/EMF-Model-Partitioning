// SPDX-License-Identifier: EPL-2.0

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

    /**
     * Temporarily stop emitting deltas. The framework brackets its own structural repartitioning
     * (a {@code promoteToPartition}/{@code inlinePartition} — spec §14) with
     * {@link #suspend()}/{@link #resume()}: those moves <em>are</em> partitioning, not user edits,
     * so feeding them back into maintenance would be circular (and, mid-move under eviction, drive
     * reconciliation into an unbounded whole-model scan). Nesting-safe via a counter is the
     * implementor's concern; the framework brackets a single move at a time. Default: no-op.
     */
    default void suspend() {
    }

    /** Resume emitting deltas after {@link #suspend()}. Default: no-op. */
    default void resume() {
    }
}
