package com.humanfactor.emf.partitioning.eviction;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Default LRU {@link EvictionManager} (spec §7.3). Tracks resident partitions in
 * least-recently-used order and, on memory pressure, unloads the coldest ones
 * until the resident count is within budget. Unloading replaces a partition's
 * objects with proxies, so a later access transparently re-resolves it.
 *
 * <p>The resident budget here is a partition <em>count</em>; a byte-estimate
 * budget is a drop-in replacement for {@link #withinBudget()}.
 *
 * <p>Subclasses may protect specific partitions from eviction by overriding
 * {@link #isProtected(Partition)} — e.g. {@link FairEvictionManager} keeps each
 * model a minimum resident floor so one hot model cannot starve another (§7.3).
 */
public class DefaultEvictionManager implements EvictionManager {

    /** Access-ordered set: iteration head is least-recently-used, tail most-recent. */
    private final LinkedHashSet<Partition> resident = new LinkedHashSet<>();
    private final Set<Partition> pinned = new LinkedHashSet<>();

    private long residentBudget = Long.MAX_VALUE;
    private DirtyPolicy dirtyPolicy = DirtyPolicy.SAVE_THEN_EVICT;

    @Override
    public void setResidentBudget(long budget) {
        this.residentBudget = budget;
    }

    @Override
    public void setDirtyPolicy(DirtyPolicy policy) {
        this.dirtyPolicy = Objects.requireNonNull(policy, "policy");
    }

    @Override
    public void touch(Partition partition) {
        resident.remove(partition);
        resident.add(partition); // re-insert at the tail = most-recently-used
    }

    @Override
    public void pin(Partition partition) {
        pinned.add(partition);
    }

    @Override
    public void unpin(Partition partition) {
        pinned.remove(partition);
    }

    @Override
    public void onMemoryPressure() {
        while (!withinBudget()) {
            Partition victim = firstEvictable();
            if (victim == null) {
                break; // nothing evictable (all pinned, or all dirty under REFUSE_DIRTY)
            }
            evict(victim);
        }
    }

    private boolean withinBudget() {
        return resident.size() <= residentBudget;
    }

    private Partition firstEvictable() {
        for (Partition partition : resident) {
            if (pinned.contains(partition)) {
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
        return List.copyOf(resident);
    }

    private void evict(Partition partition) {
        Resource resource = partition.resource();
        if (partition.isDirty() && dirtyPolicy == DirtyPolicy.SAVE_THEN_EVICT) {
            try {
                resource.save(Collections.emptyMap());
            } catch (IOException e) {
                throw new UncheckedIOException("failed to save dirty partition before eviction", e);
            }
        }
        resource.unload(); // objects become proxies; re-access re-resolves (§7.3)
        resident.remove(partition);
    }
}
