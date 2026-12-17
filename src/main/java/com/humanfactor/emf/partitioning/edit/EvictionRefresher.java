// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.PartitionLifecycleListener;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A {@link PartitionLifecycleListener} that runs one refresh of the application's views after partitions leave or
 * return, on the executor it is given: in an SWT application, {@code display::asyncExec}. However many passes and
 * reloads come before it runs, the refresh runs once.
 *
 * <p>A listener is told inside Tessera's eviction pass and must not write the model; this one only schedules. The
 * refresh runs later, outside the pass, where it may read the model, and loading what it reads may start another
 * pass. Evictions and reloads that the refresh itself causes don't schedule another: a view that shows more
 * partitions than the budget holds would otherwise refresh for ever, each refresh loading what it shows and evicting
 * what the last one loaded. What that refresh evicted stays shown as it was read, as a dead copy, until the next
 * refresh another eviction schedules.
 *
 * @since 2.5.0
 */
public final class EvictionRefresher implements PartitionLifecycleListener {

    private final Executor executor;
    private final Runnable refresh;
    private final boolean onReload;
    private final AtomicBoolean pending = new AtomicBoolean();
    private final AtomicBoolean refreshing = new AtomicBoolean();

    /** Runs {@code refresh} on {@code executor} after partitions are evicted. */
    public EvictionRefresher(Executor executor, Runnable refresh) {
        this(executor, refresh, false);
    }

    /** Runs {@code refresh} on {@code executor} after partitions are evicted, and, if {@code onReload}, reloaded. */
    public EvictionRefresher(Executor executor, Runnable refresh, boolean onReload) {
        this.executor = Objects.requireNonNull(executor, "executor");
        this.refresh = Objects.requireNonNull(refresh, "refresh");
        this.onReload = onReload;
    }

    @Override
    public void evicted(List<Partition> partitions) {
        schedule();
    }

    @Override
    public void reloaded(Partition partition) {
        if (onReload) {
            schedule();
        }
    }

    private void schedule() {
        if (refreshing.get()) {
            return; // caused by the refresh itself
        }
        if (pending.compareAndSet(false, true)) {
            executor.execute(() -> {
                pending.set(false);
                refreshing.set(true);
                try {
                    refresh.run();
                } finally {
                    refreshing.set(false);
                }
            });
        }
    }
}
