// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import java.util.Objects;
import java.util.function.Supplier;

import org.eclipse.emf.ecore.resource.ResourceSet;

import com.humanfactor.emf.partitioning.maintenance.DeltaSource;
import com.humanfactor.emf.partitioning.maintenance.NotificationDeltaSource;

/**
 * Plain-EMF {@link ModelAccessStrategy} (spec §11.3). Access wrapping is a
 * near-no-op pass-through — no transaction tax (§11.4) — and the change source is
 * the eager {@link NotificationDeltaSource}. The commit boundary is the explicit
 * {@code PartitionManager.save()}.
 */
public final class PlainModelAccessStrategy implements ModelAccessStrategy {

    private final NotificationDeltaSource changeSource = new NotificationDeltaSource();
    private Runnable enforcement = () -> { };
    private PartitionHolds holds;

    @Override
    public AccessMode mode() {
        return AccessMode.PLAIN;
    }

    @Override
    public <T> T read(Supplier<T> action) {
        return action.get();
    }

    /** Runs {@code action} as an operation: the partitions it changes stay loaded until it returns (§7.3). */
    @Override
    public void write(Runnable action) {
        PartitionHolds partitionHolds = holds;
        if (partitionHolds == null) {
            action.run();
            return;
        }
        AutoCloseable operation = partitionHolds.operation();
        try {
            action.run();
        } finally {
            try {
                operation.close();
            } catch (Exception e) {
                throw new IllegalStateException("ending an operation failed", e);
            }
        }
    }

    @Override
    public void attach(PartitionHolds partitionHolds) {
        this.holds = partitionHolds;
    }

    @Override
    public DeltaSource changeSource() {
        return changeSource;
    }

    @Override
    public void onCommitBoundary(Runnable enforcement) {
        this.enforcement = Objects.requireNonNull(enforcement, "enforcement");
    }

    @Override
    public void startObserving(ResourceSet resourceSet) {
        resourceSet.eAdapters().add(changeSource); // eager per-notification delivery
    }

    @Override
    public void fireCommitBoundary() {
        enforcement.run();
    }
}
