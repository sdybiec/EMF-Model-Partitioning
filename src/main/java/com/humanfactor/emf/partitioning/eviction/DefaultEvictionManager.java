package com.humanfactor.emf.partitioning.eviction;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToLongFunction;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Default LRU {@link EvictionManager} (spec §7.3). Tracks resident partitions in
 * least-recently-used order and, on memory pressure, unloads the coldest ones
 * until the resident load is within budget. Unloading replaces a partition's
 * objects with proxies, so a later access transparently re-resolves it.
 *
 * <p><b>Two independent, composable policy axes:</b>
 * <ul>
 *   <li><b>Budget unit</b> — the budget is measured in whatever {@link #sizeOf(Partition)}
 *       returns. By default each partition counts as {@code 1} (a partition-<em>count</em>
 *       budget); supply {@link #setSizeEstimator} with a byte estimate for a
 *       <em>byte</em>-budget. The budget then means bytes.</li>
 *   <li><b>Protection</b> — subclasses override {@link #isProtected(Partition)} to hold
 *       specific partitions resident regardless of LRU order, e.g. {@link FairEvictionManager}
 *       (an equal per-model floor) and {@link WeightedEvictionManager} (per-model quotas
 *       proportional to a weight). Protection composes with either budget unit (§7.3, §10.5).</li>
 * </ul>
 *
 * <p>A <b>low-water mark</b> gives hysteresis: eviction triggers when resident load exceeds
 * the budget (high-water) and then frees down to the low-water mark, so eviction runs in
 * bursts rather than on every marginal admission, and leaves a margin under the budget.
 *
 * <p>Thread-safe: mutation and eviction are guarded by a monitor, so a partition manager can
 * drive eviction on load while callers still {@link #pin}/{@link #unpin} partitions.
 */
public class DefaultEvictionManager implements EvictionManager {

    /** Access-ordered set: iteration head is least-recently-used, tail most-recent. */
    private final LinkedHashSet<Partition> resident = new LinkedHashSet<>();
    private final Set<Partition> pinned = new LinkedHashSet<>();
    private final Object lock = new Object();

    private volatile long residentBudget = Long.MAX_VALUE;
    private volatile long lowWaterMark = Long.MAX_VALUE; // unset → free only down to the budget
    private volatile DirtyPolicy dirtyPolicy = DirtyPolicy.SAVE_THEN_EVICT;
    private volatile ToLongFunction<Partition> sizeEstimator = partition -> 1L; // count budget by default
    private volatile DirtySaver dirtySaver = DefaultEvictionManager::saveUnconditionally;

    @Override
    public void setResidentBudget(long budget) {
        this.residentBudget = budget;
    }

    /**
     * The load to free down to once eviction triggers (spec §7.3), in {@link #sizeOf}
     * units. Setting it below the budget adds hysteresis and leaves headroom so the next
     * admissions do not immediately breach the budget. Unset means "free just to the budget".
     */
    public void setLowWaterMark(long lowWater) {
        this.lowWaterMark = lowWater;
    }

    /**
     * Set how each partition's contribution to the resident budget is measured
     * (spec §7.3). The default counts each partition as {@code 1}; pass a byte
     * estimate (e.g. persisted file size) for a byte-budget. The value passed to
     * {@link #setResidentBudget} is then interpreted in the same unit.
     */
    public void setSizeEstimator(ToLongFunction<Partition> estimator) {
        this.sizeEstimator = Objects.requireNonNull(estimator, "estimator");
    }

    @Override
    public void setDirtyPolicy(DirtyPolicy policy) {
        this.dirtyPolicy = Objects.requireNonNull(policy, "policy");
    }

    /**
     * Set how a dirty partition is persisted before {@code SAVE_THEN_EVICT} eviction (spec §7.3).
     * The default writes unconditionally; a store-backed manager installs one that writes with an
     * {@code If-Match} ETag CAS, keeping a partition resident (rather than clobbering a concurrent
     * write) when the CAS conflicts (§13.5).
     */
    public void setDirtySaver(DirtySaver saver) {
        this.dirtySaver = Objects.requireNonNull(saver, "saver");
    }

    @Override
    public void touch(Partition partition) {
        synchronized (lock) {
            resident.remove(partition);
            resident.add(partition); // re-insert at the tail = most-recently-used
        }
    }

    @Override
    public void pin(Partition partition) {
        synchronized (lock) {
            pinned.add(partition);
        }
    }

    @Override
    public void unpin(Partition partition) {
        synchronized (lock) {
            pinned.remove(partition);
        }
    }

    @Override
    public void forget(Partition partition) {
        synchronized (lock) {
            resident.remove(partition);
            pinned.remove(partition);
        }
    }

    @Override
    public void onMemoryPressure() {
        synchronized (lock) {
            if (residentLoad() <= residentBudget) {
                return; // below the high-water mark — nothing to do
            }
            long target = Math.min(lowWaterMark, residentBudget); // free down to low-water
            Set<Partition> unevictable = new LinkedHashSet<>(); // could not be saved this pass (§13.5)
            while (residentLoad() > target) {
                Partition victim = firstEvictable(unevictable);
                if (victim == null) {
                    break; // nothing evictable (pinned, dirty under REFUSE_DIRTY, or save-conflicted)
                }
                if (!evict(victim)) {
                    unevictable.add(victim); // its dirty save conflicted — keep it resident
                }
            }
        }
    }

    /** The current resident budget (in {@link #sizeOf} units), for subclass quotas. */
    protected final long budget() {
        return residentBudget;
    }

    /** This partition's contribution to the resident budget (spec §7.3). */
    protected final long sizeOf(Partition partition) {
        return sizeEstimator.applyAsLong(partition);
    }

    /** Total resident load = the sum of {@link #sizeOf} over resident partitions. */
    protected final long residentLoad() {
        long total = 0;
        for (Partition partition : resident) {
            total += sizeOf(partition);
        }
        return total;
    }

    private Partition firstEvictable(Set<Partition> exclude) {
        for (Partition partition : resident) {
            if (exclude.contains(partition) || pinned.contains(partition)) {
                continue;
            }
            if (dirtyPolicy == DirtyPolicy.REFUSE_DIRTY && partition.isDirty()) {
                continue;
            }
            if (isProtected(partition)) {
                continue; // fairness/policy hold (§7.3) — e.g. a per-model floor
            }
            return partition;
        }
        return null;
    }

    /**
     * Whether {@code partition} is protected from eviction by a subclass policy
     * (beyond pinning and the dirty policy). The base manager protects nothing.
     */
    protected boolean isProtected(Partition partition) {
        return false;
    }

    /**
     * The resident partitions in least-recently-used order (head = LRU, tail =
     * MRU), as a stable snapshot for subclasses computing protection.
     */
    protected final List<Partition> residentInLruOrder() {
        synchronized (lock) {
            return List.copyOf(resident);
        }
    }

    private boolean evict(Partition partition) {
        if (partition.isDirty() && dirtyPolicy == DirtyPolicy.SAVE_THEN_EVICT
                && !dirtySaver.trySave(partition)) {
            return false; // could not persist (e.g. a store CAS conflict) — keep it resident (§13.5)
        }
        partition.resource().unload(); // objects become proxies; re-access re-resolves (§7.3)
        resident.remove(partition);
        return true;
    }

    private static boolean saveUnconditionally(Partition partition) {
        try {
            partition.resource().save(Collections.emptyMap());
            return true;
        } catch (IOException e) {
            throw new UncheckedIOException("failed to save dirty partition before eviction", e);
        }
    }
}
