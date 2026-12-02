// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToLongFunction;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;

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
 * <p>By default an <b>in-use model's root</b> is held resident automatically (a model's navigation
 * hub, so evicting it under an active traversal thrashes) — see {@link #setProtectRoots}. This is
 * scoped to in-use models, so idle roots stay evictable and resident memory still tracks the working
 * set, not the fleet (§10.5).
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
    /** Operands held resident for the duration of a structural move (§14.5); see {@link #holdResident}. */
    private final Set<Partition> heldForOperation = new LinkedHashSet<>();
    private final Object lock = new Object();
    /** Open {@link Hold}s per partition; a held partition is never evicted. Guarded by {@code lock}. */
    private final Map<Partition, Integer> holds = new HashMap<>();

    private volatile long residentBudget = Long.MAX_VALUE;
    private volatile long lowWaterMark = Long.MAX_VALUE; // unset → free only down to the budget
    private volatile DirtyPolicy dirtyPolicy = DirtyPolicy.SAVE_THEN_EVICT;
    private volatile ToLongFunction<Partition> sizeEstimator = partition -> 1L; // count budget by default
    private volatile DirtySaver dirtySaver = DefaultEvictionManager::saveUnconditionally;
    private volatile boolean protectRoots = true; // hold an in-use model's root resident (§7.3)
    /** The last partition admitted: the next admission's pass spares it, with its ancestors. */
    private volatile Partition lastAdmitted;
    /** Whether the last admission's pass was put off until its partition was linked to its container. */
    private volatile boolean admissionPassDeferred;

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
     * Whether to hold a model's <b>root</b> partition resident while that model is <em>in use</em> —
     * i.e. while any other partition of the same model is resident (default {@code true}, spec §7.3).
     *
     * <p>A model's root is its navigation hub and holds the proxies to its children, so evicting it
     * during an active traversal causes reload churn (it reloads on the next top-level access). This
     * removes that footgun without requiring a manual {@link #pin} — forgetting to pin the root is no
     * longer a silent performance cliff. It is deliberately scoped to <em>in-use</em> models: a fully
     * idle model (only its root resident) stays evictable, so this does not pin the roots of an entire
     * fleet resident (§10.5) — resident memory still tracks the working set. Set {@code false} to
     * restore pure LRU with no root protection.
     */
    public void setProtectRoots(boolean protectRoots) {
        this.protectRoots = protectRoots;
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
            heldForOperation.remove(partition);
            holds.remove(partition);
            if (lastAdmitted == partition) {
                lastAdmitted = null;
            }
        }
    }

    /**
     * Keep {@code partitions} resident until the returned scope is closed: a scoped, counted pin (§7.3).
     * Most callers hold objects rather than partitions: {@code DefaultPartitionManager.hold(EObject...)}.
     *
     * <p>Eviction unloads a partition with EMF's {@code unload()}, which turns its objects into proxies in
     * place. A reference kept across an eviction then sees a stale proxy: its attributes read as last
     * loaded, a write through it is lost, it is no longer {@code ==} to the object re-navigation returns,
     * and adapters attached to it are gone. Code that keeps references across loads holds their partitions:
     * <pre>{@code
     * try (DefaultEvictionManager.Hold held = manager.hold(book)) {
     *     ... // book stays loaded, whatever else is loaded meanwhile
     * }
     * }</pre>
     *
     * <p>Unlike {@link #pin}, holds are counted: each scope releases only its own, and closing one never
     * unpins a partition a caller pinned. A hold keeps a partition from eviction only; a partition deleted
     * or merged into another ({@code inlinePartition}) or refreshed from the store is still unloaded. Keep
     * what is held well under the budget, as with pins: held partitions count against it.
     *
     * @return the open scope; close it, best with try-with-resources
     */
    public Hold hold(Partition... partitions) {
        List<Partition> held = List.of(partitions);
        synchronized (lock) {
            for (Partition partition : held) {
                holds.merge(partition, 1, Integer::sum);
            }
        }
        return new Hold(() -> {
            synchronized (lock) {
                for (Partition partition : held) {
                    holds.computeIfPresent(partition, (p, count) -> count == 1 ? null : count - 1);
                }
            }
        });
    }

    /** Whether an open {@link Hold} holds {@code partition}. */
    public boolean isHeld(Partition partition) {
        synchronized (lock) {
            return holds.containsKey(partition);
        }
    }

    /**
     * A scope keeping partitions resident ({@link DefaultEvictionManager#hold}). Closing it twice does
     * nothing. Closing it evicts nothing by itself: the next eviction pass may.
     */
    public static final class Hold implements AutoCloseable {

        private final Runnable release;
        private boolean closed;

        /** A scope that runs {@code release} once, on its first close. */
        public Hold(Runnable release) {
            this.release = release;
        }

        @Override
        public synchronized void close() {
            if (!closed) {
                closed = true;
                release.run();
            }
        }
    }

    /**
     * Hold {@code partition} resident for the duration of an in-flight structural move (spec §14.5):
     * a promote/inline that creates or reloads other partitions must not let a mid-operation eviction
     * pass unload its own operands (the source aggregate, the new partition, a referrer being
     * rewritten) out from under it. This is separate from {@link #pin} — it never disturbs a caller's
     * pins — and is cleared en masse by {@link #releaseHeld}. Nesting is additive.
     */
    public void holdResident(Partition partition) {
        synchronized (lock) {
            heldForOperation.add(partition);
        }
    }

    /** Release every partition held by {@link #holdResident} once the structural move completes. */
    public void releaseHeld() {
        synchronized (lock) {
            heldForOperation.clear();
        }
    }

    @Override
    public void onMemoryPressure() {
        admissionPassDeferred = false;
        evictToTarget(Set.of());
    }

    /**
     * The eviction pass that follows loading {@code admitted}: as {@link #onMemoryPressure()}, except that
     * it never evicts {@code admitted}. The partition was loaded because something is reading it;
     * evicting it here would unload it inside its own load, which happened whenever pins and other
     * held partitions filled the budget. Resident load can then exceed the budget by that one partition
     * until the next pass (§7.3: eviction is reactive).
     *
     * <p>Nor does it evict the partitions that contain {@code admitted}: code navigating from a parent
     * loads the child, so the parents are in use ({@link #addWithAncestors}). A partition loaded by
     * resolving a containment proxy is not yet linked to its container when this pass runs: EMF links it
     * once the load returns. Its parents are then unknown, and the pass is put off to the next admission,
     * which spares this one with its ancestors, linked by then. One pass is put off at a time, so a walk
     * that loads a run of such partitions still evicts on every other load.
     *
     * <p>Nor does it evict the partition admitted before {@code admitted}, or that one's ancestors. EMF's
     * content iterators ({@code eContents()}, {@code eAllContents()}, {@code EcoreUtil.getAllContents} when
     * resolving) resolve one element ahead: about to return a child, the iterator resolves the next one, and
     * that load's pass would evict the child the reader has not yet received. The reader would then walk
     * the child's evicted tree, every object a proxy with its last-loaded values. The previous admission is
     * usually that child; or, after a deferred pass, the partition the reader went into. Resident load can
     * then exceed the budget by two partitions until the next pass: the one admitted and the one before it.
     */
    public void onAdmission(Partition admitted) {
        Set<Partition> spared = new LinkedHashSet<>();
        boolean linked = addWithAncestors(admitted, spared);
        Partition previous = lastAdmitted;
        lastAdmitted = admitted;
        if (previous != null && previous != admitted && resident.contains(previous)) {
            addWithAncestors(previous, spared);
        }
        if (!linked && !admissionPassDeferred) {
            admissionPassDeferred = true; // the next admission spares this one and its ancestors
            return;
        }
        admissionPassDeferred = false;
        evictToTarget(spared);
    }

    /**
     * Add {@code partition} and the resident partitions that contain it to {@code spared}.
     *
     * <p>A load is how code navigating from a parent reaches a child, so the parents are in use. EMF's
     * unload proxifies a partition's objects in place, and a traversal still iterating an evicted
     * parent's lists would carry on in a dead tree, reading proxies that cannot resolve from their
     * proxied owner.
     *
     * <p>Returns whether the partition's place in the model is known: it is linked to its container (or
     * names it by a proxy), or it is a model root. {@code false} for a partition not yet linked.
     *
     * <p>Reads containers without resolving: a container that is a proxy (a partition loaded from disk
     * names its parent by {@code href} when the containment has a container reference as its opposite) is
     * matched to a resident partition by its URI.
     */
    private boolean addWithAncestors(Partition partition, Set<Partition> spared) {
        spared.add(partition);
        if (!partition.isLoaded()) {
            return true;
        }
        EObject object = partition.root();
        if (object == null || ((InternalEObject) object).eInternalContainer() == null) {
            // A partition with no container is a model root; or it is not linked yet.
            return object == null || partition.id().equals(partition.modelId());
        }
        synchronized (lock) {
            for (int depth = 0; object != null && depth < 64; depth++) {
                InternalEObject container = ((InternalEObject) object).eInternalContainer();
                if (container == null) {
                    break;
                }
                Partition parent = residentHolding(container);
                if (parent == null) {
                    break; // the container's partition is not resident: nothing above it to spare
                }
                spared.add(parent);
                object = container.eIsProxy()
                        ? parent.resource().getEObject(container.eProxyURI().fragment())
                        : container;
            }
        }
        return true;
    }

    /** The resident partition holding {@code object}, or {@code null}; never loads anything. */
    private Partition residentHolding(InternalEObject object) {
        URI uri = object.eIsProxy() ? object.eProxyURI().trimFragment()
                : object.eResource() == null ? null : object.eResource().getURI();
        if (uri == null) {
            return null;
        }
        for (Partition partition : resident) {
            if (partition.isLoaded() && uri.equals(partition.resource().getURI())) {
                return partition;
            }
        }
        return null;
    }

    private void evictToTarget(Set<Partition> spared) {
        synchronized (lock) {
            if (residentLoad() <= residentBudget) {
                return; // below the high-water mark — nothing to do
            }
            long target = Math.min(lowWaterMark, residentBudget); // free down to low-water
            // Spared, or could not be saved this pass (§13.5).
            Set<Partition> unevictable = new LinkedHashSet<>(spared);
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
            if (exclude.contains(partition) || pinned.contains(partition)
                    || heldForOperation.contains(partition) || holds.containsKey(partition)) {
                continue;
            }
            if (dirtyPolicy == DirtyPolicy.REFUSE_DIRTY && partition.isDirty()) {
                continue;
            }
            if (protectRoots && isInUseModelRoot(partition)) {
                continue; // hold a model's root while the model is being navigated (§7.3)
            }
            if (isProtected(partition)) {
                continue; // fairness/policy hold (§7.3) — e.g. a per-model floor
            }
            return partition;
        }
        return null;
    }

    /**
     * Whether {@code partition} is a model root <em>and</em> its model is currently in use — i.e. at
     * least one other partition of the same model is resident. A partition is a model root when its
     * id is the model id it heads (§10.5). An idle model (only its root resident) returns {@code
     * false}, so its root remains evictable.
     */
    private boolean isInUseModelRoot(Partition partition) {
        String modelId = partition.modelId();
        if (modelId == null || !modelId.equals(partition.id())) {
            return false; // not a model root
        }
        for (Partition other : resident) {
            if (other != partition && modelId.equals(other.modelId())) {
                return true; // a sibling partition is resident — the model is in use
            }
        }
        return false;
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
        if (!partition.isLoaded()) {
            // Already unloaded (by a caller's own resource().unload(), or a refresh): nothing to free, and above
            // all nothing to save - its resource is empty now. Just stop counting it.
            resident.remove(partition);
            return true;
        }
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
