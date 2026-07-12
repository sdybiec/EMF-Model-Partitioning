package com.humanfactor.emf.partitioning.access;

import java.util.Objects;
import java.util.function.Supplier;

import com.humanfactor.emf.partitioning.maintenance.DeltaSource;
import com.humanfactor.emf.partitioning.maintenance.NotificationDeltaSource;

/**
 * Plain-EMF {@link ModelAccessStrategy} (spec §11.3). Access wrapping is a
 * near-no-op pass-through — no transaction tax (§11.4) — and the change source is
 * the eager {@link NotificationDeltaSource}. The commit boundary is the explicit
 * {@code PartitionManager.save()}, driven here via {@link #fireCommitBoundary()}.
 */
public final class PlainModelAccessStrategy implements ModelAccessStrategy {

    private final NotificationDeltaSource changeSource;
    private Runnable enforcement = () -> { };

    public PlainModelAccessStrategy(NotificationDeltaSource changeSource) {
        this.changeSource = Objects.requireNonNull(changeSource, "changeSource");
    }

    @Override
    public AccessMode mode() {
        return AccessMode.PLAIN;
    }

    @Override
    public <T> T read(Supplier<T> action) {
        return action.get();
    }

    @Override
    public void write(Runnable action) {
        action.run();
    }

    @Override
    public DeltaSource changeSource() {
        return changeSource;
    }

    @Override
    public void onCommitBoundary(Runnable enforcement) {
        this.enforcement = Objects.requireNonNull(enforcement, "enforcement");
    }

    /** Run the registered enforcement — invoked by the manager at {@code save()}. */
    public void fireCommitBoundary() {
        enforcement.run();
    }
}
