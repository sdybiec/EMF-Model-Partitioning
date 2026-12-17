// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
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
    /**
     * The pins; the open {@link Hold}s per partition, a held partition never evicted; the operands held resident for
     * the duration of a structural move (§14.5, {@link #holdResident}); and the open {@link Operation}s and
     * {@link Suspension}s, no eviction pass running while there is a suspension. Guarded by {@code lock}.
     */
    private EvictionMarks marks = EvictionMarks.inMemory();
    private final Object lock = new Object();
    /** Whether the {@link #setSaver saver} is running: the passes its own operation ends run do not call it again. */
    private boolean saving;

    private volatile long residentBudget = Long.MAX_VALUE;
    private volatile long lowWaterMark = Long.MAX_VALUE; // unset → free only down to the budget
    private volatile DirtyPolicy dirtyPolicy = DirtyPolicy.SAVE_THEN_EVICT;
    private volatile java.util.function.BooleanSupplier evictionGate = () -> true;
    private volatile ToLongFunction<Partition> sizeEstimator = partition -> 1L; // count budget by default
    private volatile java.util.function.BooleanSupplier saver = this::saveResidentDirty;
    private volatile boolean protectRoots = true; // hold an in-use model's root resident (§7.3)
    /** What the application says it is using: evicted last (ADR 0019). */
    private volatile EvictionAdvisor advisor;
    /** Told of what each pass evicted, after the pass (ADR 0019). */
    private final List<Consumer<List<Partition>>> evictionListeners = new CopyOnWriteArrayList<>();
    /** What the pass running now has evicted, for its listeners. */
    private final List<Partition> evictedThisPass = new ArrayList<>();
    /** The last partition admitted: the next admission's pass spares it, with its ancestors. */
    private volatile Partition lastAdmitted;
    /** Whether the last admission's pass was put off until its partition was linked to its container. */
    private volatile boolean admissionPassDeferred;
    /**
     * Per nesting depth (the model root 0, a partition in it 1, ...), the last partition admitted at that
     * depth: what a walk's iterator at that level may have resolved ahead and not yet returned. Guarded by
     * {@code lock}.
     */
    private final TreeMap<Integer, Partition> lookAhead = new TreeMap<>();
    /** Open {@link #walkLoad} scopes: a walk's own load is under way. */
    private int walkLoads;
    /** {@link #addWithAncestors}'s answer for a partition not yet linked to its container. */
    private static final int UNLINKED = -1;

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
     * Consult {@code advisor} on which partitions are in use, or none ({@code null}): a pass evicts those it reports
     * in use only when the others cannot bring the load down (ADR 0019).
     *
     * @since 2.5.0
     */
    public void setAdvisor(EvictionAdvisor advisor) {
        this.advisor = advisor;
    }

    /**
     * Tell {@code listener} of the partitions each pass evicts, once a pass, after it (ADR 0019). Eviction is
     * suspended while listeners run. {@link com.humanfactor.emf.partitioning.core.DefaultPartitionManager} registers
     * one to tell its {@link com.humanfactor.emf.partitioning.core.PartitionLifecycleListener}s.
     *
     * @since 2.5.0
     */
    public void addEvictionListener(Consumer<List<Partition>> listener) {
        evictionListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    /**
     * Stop telling {@code listener}.
     *
     * @since 2.5.0
     */
    public void removeEvictionListener(Consumer<List<Partition>> listener) {
        evictionListeners.remove(listener);
    }

    /**
     * When eviction may run at all, asked before every pass. The partition manager sets it: under an access
     * strategy whose transactions record changes, as EMF Transaction's do for undo, an unload inside an open write
     * transaction would be recorded with the application's command, and undoing the command would replay it. The
     * pass is put off, not lost: the next one, once the gate opens, brings residency back within budget. Always open
     * by default.
     */
    public void setEvictionGate(java.util.function.BooleanSupplier gate) {
        this.evictionGate = Objects.requireNonNull(gate, "gate");
    }

    /**
     * How changed partitions are saved when the pass at the end of an operation needs to evict them under {@link
     * DirtyPolicy#SAVE_THEN_EVICT} (spec §7.3). It saves them all and returns {@code true}, or returns {@code false}
     * to keep them resident this pass (a store's compare-and-set conflict, §13.5). The partition manager installs its
     * own {@code save()}, so eviction never writes a partition any other way. Without a partition manager, the
     * default saves each changed resident partition's resource.
     *
     * @since 2.0, replacing {@code setDirtySaver}
     */
    public void setSaver(java.util.function.BooleanSupplier saver) {
        this.saver = Objects.requireNonNull(saver, "saver");
    }

    /**
     * Keep the pins, holds and open scopes in {@code next} from now on, with every mark made so far: the partition
     * manager this is installed in sets it, to keep them in its own bookkeeping (ADR 0015). Not for applications.
     *
     * @since 2.1
     */
    public void setMarks(EvictionMarks next) {
        Objects.requireNonNull(next, "next");
        synchronized (lock) {
            if (next != marks) {
                next.copyFrom(marks);
                marks = next;
            }
        }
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
            marks.pin(partition);
        }
    }

    @Override
    public void unpin(Partition partition) {
        synchronized (lock) {
            marks.unpin(partition);
        }
    }

    @Override
    public void forget(Partition partition) {
        synchronized (lock) {
            resident.remove(partition);
            marks.forget(partition);
            if (lastAdmitted == partition) {
                lastAdmitted = null;
            }
            lookAhead.values().removeIf(ahead -> ahead == partition);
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
                marks.hold(partition);
            }
        }
        return new Hold(() -> {
            synchronized (lock) {
                for (Partition partition : held) {
                    marks.release(partition);
                }
            }
        });
    }

    /** Whether an open {@link Hold} holds {@code partition}. */
    public boolean isHeld(Partition partition) {
        synchronized (lock) {
            return marks.isHeld(partition);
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
            marks.holdForOperation(partition);
        }
    }

    /** Release every partition held by {@link #holdResident} once the structural move completes. */
    public void releaseHeld() {
        synchronized (lock) {
            marks.releaseForOperation();
        }
    }

    /**
     * Suspend eviction until the returned scope is closed, for a pass that needs the whole model resident at
     * once (§7.3). Closing it runs an eviction pass, which brings resident load back within budget.
     *
     * <p>Some passes hold more of the model than any budget short of the whole model can keep: EMF's
     * {@code Diagnostician} resolves every cross-reference and then checks the target, so under a budget
     * the next resolution can evict the previous target first, and validation reports an unresolved proxy
     * that is not. Exporting or copying the model ({@code EcoreUtil.copyAll}) and {@code
     * EcoreUtil.resolveAll} are others. Run them inside this scope:
     * <pre>{@code
     * try (DefaultEvictionManager.Suspension whole = eviction.suspend()) {
     *     EcoreUtil.resolveAll(root);
     *     diagnostic = Diagnostician.INSTANCE.validate(root);
     * }
     * }</pre>
     * While the scope is open, every partition the pass loads stays resident: memory grows to the whole
     * model, so the model must fit in the heap. The scope applies to this manager, so to every thread using
     * it, and scopes nest: eviction resumes when the last one closes. Pins, the dirty policy and
     * {@link #onMemoryPressure()} are unchanged by it, except that no pass evicts while it is open.
     *
     * @return the open scope; close it, best with try-with-resources
     */
    public Suspension suspend() {
        synchronized (lock) {
            marks.setSuspensions(marks.suspensions() + 1);
        }
        return new Suspension();
    }

    /** Whether a {@link Suspension} is open. */
    public boolean isSuspended() {
        synchronized (lock) {
            return marks.suspensions() > 0;
        }
    }

    /** A scope with eviction suspended ({@link DefaultEvictionManager#suspend()}). Closing it twice does nothing. */
    public final class Suspension implements AutoCloseable {

        private boolean closed;

        private Suspension() {
        }

        /** Resume eviction, if this was the last open scope, and run an eviction pass. */
        @Override
        public void close() {
            boolean resumed;
            synchronized (lock) {
                if (closed) {
                    return;
                }
                closed = true;
                marks.setSuspensions(marks.suspensions() - 1);
                resumed = marks.suspensions() == 0;
            }
            if (resumed) {
                onMemoryPressure(); // back within budget
            }
        }
    }

    /**
     * Run an operation: until the returned scope is closed, eviction passes evict only partitions with no unsaved
     * changes, and the outermost close runs a pass, which may save and evict the changed ones (§7.3;
     * docs/research/design-review.md, item 3). That pass is the only one that evicts a changed partition.
     *
     * <p>An operation's changes stay loaded until it ends: none is saved half way, with changes the operation, the
     * save's maintenance or an undo still needs, and none is lost to a pass that could not save it. Partitions it
     * only reads can still be evicted under it, so a walk stays bounded. Resident load can then exceed the budget by
     * the partitions the operation has changed, which is the most an operation that changes them must hold anyway.
     * The partition manager runs its own operations (save, split, merge) as operations; {@code
     * PlainModelAccessStrategy.write} runs the application's as operations, and EMF Transaction's {@code
     * HistoryCommandStack} runs each command, undo and redo as one. A pass outside any operation, such as the one a
     * load runs, evicts only partitions with no unsaved changes: edits made outside an operation stay loaded until
     * the next save, or the end of the next operation (since 2.0; before, such a pass saved and evicted them).
     *
     * <p>Scopes nest, and apply to this manager, so to every thread using it, as {@link #suspend()} does.
     *
     * @return the open scope; close it, best with try-with-resources
     */
    public Operation operation() {
        synchronized (lock) {
            marks.setOperations(marks.operations() + 1);
        }
        return new Operation(this::endOperation);
    }

    private void endOperation() {
        boolean ended;
        synchronized (lock) {
            marks.setOperations(marks.operations() - 1);
            ended = marks.operations() == 0;
        }
        if (ended) {
            admissionPassDeferred = false;
            evictToTarget(Set.of(), true); // between operations: changed partitions may go now
        }
    }

    /** Whether an {@link Operation} is open. */
    public boolean isInOperation() {
        synchronized (lock) {
            return marks.operations() > 0;
        }
    }

    /**
     * An operation ({@link DefaultEvictionManager#operation()}): closing it ends the operation, and the outermost
     * close runs an eviction pass. Closing it twice does nothing.
     */
    public static final class Operation implements AutoCloseable {
        private final Runnable end;
        private boolean closed;

        /** A scope that runs {@code end} once, on its first close. */
        public Operation(Runnable end) {
            this.end = end;
        }

        @Override
        public synchronized void close() {
            if (!closed) {
                closed = true;
                end.run();
            }
        }
    }

    @Override
    public void onMemoryPressure() {
        admissionPassDeferred = false;
        evictToTarget(Set.of(), false);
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
     * once the load returns. Its loader can say which partition holds the proxy
     * ({@link #onAdmission(Partition, Partition)}); when it cannot, the parents are unknown, and the pass is put
     * off to the next admission, which spares this one with its ancestors, linked by then. One pass is put off at a time, so a walk
     * that loads a run of such partitions still evicts on every other load.
     *
     * <p>Nor does it evict what a walk has resolved ahead and not yet received. EMF's content iterators
     * ({@code eContents()}, {@code eAllContents()}, {@code EcoreUtil.getAllContents} when resolving)
     * resolve one element ahead: about to return a child, the iterator resolves the next one, and that
     * load's pass would evict the child the reader has not yet received, which the reader would then walk
     * as an evicted tree, every object a proxy with its last-loaded values. A walk holds one such element
     * per level of the tree, so the pass spares, with their ancestors:
     * <ul>
     *   <li>the partition admitted before {@code admitted}: usually the child about to be returned, or,
     *       after a deferred pass, the partition the reader went into;</li>
     *   <li>per nesting depth, the last partition admitted at that depth: with partitions nested in
     *       partitions, the iterator one level up resolved its next branch before the walk went into the
     *       previous one, and the loads inside it must not evict that branch. A load at depth d drops the
     *       entries deeper than d: in a depth-first walk, their subtrees are done.</li>
     * </ul>
     * Resident load can then exceed the budget until the next pass by the partition admitted, the one
     * before it, and one partition per level of nesting.
     */
    public void onAdmission(Partition admitted) {
        onAdmission(admitted, null);
    }

    /**
     * As {@link #onAdmission(Partition)}, told the partition {@code admitted} was reached from, when its loader
     * knows it: the partition whose list holds {@code admitted}'s root as a containment proxy. An admitted
     * partition not yet linked to its container is then placed by its parent rather than left unknown, and its
     * pass is not put off: the parent and its ancestors are spared. A walk that went into an already resident
     * partition needs that, since no admission recorded it: without the parent, the pass of a load inside it
     * evicted it, and the walk carried on in its dead tree.
     *
     * @param parent the partition {@code admitted} was reached from, or {@code null} if unknown
     */
    public void onAdmission(Partition admitted, Partition parent) {
        if (walkLoads > 0) {
            // A walk that knows where it is loads this (PartitionWalk): what it is inside, it holds, and it resolves
            // nothing ahead. Nothing but the partition being loaded needs sparing, and the pass need not wait.
            lastAdmitted = admitted;
            admissionPassDeferred = false;
            evictToTarget(new LinkedHashSet<>(Set.of(admitted)), false);
            return;
        }
        Set<Partition> spared = new LinkedHashSet<>();
        synchronized (lock) {
            for (Partition ahead : List.copyOf(lookAhead.values())) {
                if (ahead != admitted && resident.contains(ahead)) {
                    addWithAncestors(ahead, spared);
                }
            }
        }
        int depth = addWithAncestors(admitted, spared);
        if (depth == UNLINKED && parent != null && parent != admitted && parent.isLoaded() && resident.contains(parent)) {
            int parentDepth = addWithAncestors(parent, spared);
            depth = parentDepth == UNLINKED ? UNLINKED : parentDepth + 1;
        }
        Partition previous = lastAdmitted;
        lastAdmitted = admitted;
        if (previous != null && previous != admitted && resident.contains(previous)) {
            int previousDepth = addWithAncestors(previous, spared); // linked by now, if it was not
            if (previousDepth != UNLINKED) {
                readAhead(previous, previousDepth);
            }
        }
        if (depth != UNLINKED) {
            readAhead(admitted, depth);
        } else if (!admissionPassDeferred) {
            admissionPassDeferred = true; // the next admission spares this one and its ancestors
            return;
        }
        admissionPassDeferred = false;
        evictToTarget(spared, false);
    }

    /**
     * Until the returned scope is closed, the partitions loaded are loaded by a walk that holds what it is inside and
     * resolves nothing ahead ({@code com.humanfactor.emf.partitioning.core.PartitionWalk}): their passes spare only
     * the partition loaded, and none is put off. For the walk's own loads only; an application's loads keep the
     * heuristics {@link #onAdmission(Partition)} describes.
     */
    public Hold walkLoad() {
        synchronized (lock) {
            walkLoads++;
        }
        return new Hold(() -> {
            synchronized (lock) {
                walkLoads--;
            }
        });
    }

    /** Record {@code partition} as the last admitted at {@code depth}, dropping the deeper entries. */
    private void readAhead(Partition partition, int depth) {
        synchronized (lock) {
            lookAhead.tailMap(depth, false).clear();
            lookAhead.put(depth, partition);
        }
    }

    /**
     * Add {@code partition} and the resident partitions that contain it to {@code spared}.
     *
     * <p>A load is how code navigating from a parent reaches a child, so the parents are in use. EMF's
     * unload proxifies a partition's objects in place, and a traversal still iterating an evicted
     * parent's lists would carry on in a dead tree, reading proxies that cannot resolve from their
     * proxied owner.
     *
     * <p>Returns the partition's nesting depth, the partitions above it (0 for a model root), when its
     * place in the model is known: it is linked to its container, or names it by a proxy, or it is a model
     * root. {@link #UNLINKED} for a partition not yet linked. Above a container whose partition is not
     * resident the depth is not known; the partitions counted up to there stand for it.
     *
     * <p>Reads containers without resolving: a container that is a proxy (a partition loaded from disk
     * names its parent by {@code href} when the containment has a container reference as its opposite) is
     * matched to a resident partition by its URI.
     */
    private int addWithAncestors(Partition partition, Set<Partition> spared) {
        spared.add(partition);
        if (!partition.isLoaded()) {
            return 0;
        }
        EObject object = partition.root();
        if (object == null || ((InternalEObject) object).eInternalContainer() == null) {
            // A partition with no container is a model root; or it is not linked yet.
            return object == null || partition.id().equals(partition.modelId()) ? 0 : UNLINKED;
        }
        int partitionsAbove = 0;
        synchronized (lock) {
            Partition below = partition;
            for (int steps = 0; object != null && steps < 10_000; steps++) {
                InternalEObject container = ((InternalEObject) object).eInternalContainer();
                if (container == null) {
                    break;
                }
                Partition parent = residentHolding(container);
                if (parent == null) {
                    break; // the container's partition is not resident: nothing above it to spare
                }
                if (parent != below) {
                    partitionsAbove++; // crossed into the partition above
                    below = parent;
                }
                spared.add(parent);
                object = container.eIsProxy()
                        ? parent.resource().getEObject(container.eProxyURI().fragment())
                        : container;
            }
        }
        return partitionsAbove;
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

    /**
     * Bring resident load down to the low-water mark. Only the pass at the end of an outermost operation, {@code
     * betweenOperations}, evicts changed partitions: under {@link DirtyPolicy#FORCE} by discarding their changes, and
     * under {@link DirtyPolicy#SAVE_THEN_EVICT} by running the {@link #setSaver saver} once, when unchanged
     * partitions alone cannot bring the load down, and then evicting what it saved.
     */
    private void evictToTarget(Set<Partition> spared, boolean betweenOperations) {
        try {
            passToTarget(spared, betweenOperations);
        } finally {
            tellEvicted();
        }
    }

    private void passToTarget(Set<Partition> spared, boolean betweenOperations) {
        synchronized (lock) {
            if (marks.suspensions() > 0 || !evictionGate.getAsBoolean()) {
                return; // a whole-model pass is running (suspend()), or not now (setEvictionGate)
            }
            if (!evictDownToTarget(spared, betweenOperations) || !betweenOperations
                    || dirtyPolicy != DirtyPolicy.SAVE_THEN_EVICT || saving || !anyEvictableDirty(spared)) {
                return; // within budget, or nothing a save would let go
            }
            saving = true;
        }
        boolean saved;
        try {
            saved = saver.getAsBoolean(); // outside the lock: the partition manager's save takes its own
        } finally {
            synchronized (lock) {
                saving = false;
            }
        }
        if (saved) {
            synchronized (lock) {
                evictDownToTarget(spared, true); // what the save left unchanged
            }
        }
    }

    /**
     * Tell the eviction listeners what the pass evicted, if anything, outside the lock and with eviction suspended, so
     * that a listener that reads, and so loads, starts no pass of its own.
     */
    private void tellEvicted() {
        List<Partition> evicted;
        synchronized (lock) {
            if (evictedThisPass.isEmpty()) {
                return;
            }
            evicted = List.copyOf(evictedThisPass);
            evictedThisPass.clear();
        }
        if (evictionListeners.isEmpty()) {
            return;
        }
        runWithoutPasses(() -> {
            for (Consumer<List<Partition>> listener : evictionListeners) {
                listener.accept(evicted);
            }
        });
    }

    /**
     * Run {@code action} with eviction suspended, and run no pass when it ends, as {@link Suspension#close} would: a
     * listener that reads back what a pass evicted would otherwise have the closing pass evict it again, and be told
     * again, without end. A load it makes leaves the load above the budget until the next pass.
     *
     * @since 2.5.0
     */
    public void runWithoutPasses(Runnable action) {
        synchronized (lock) {
            marks.setSuspensions(marks.suspensions() + 1);
        }
        try {
            action.run();
        } finally {
            synchronized (lock) {
                marks.setSuspensions(marks.suspensions() - 1);
            }
        }
    }

    /** Evict down to the target; whether the load is still above it. Callers hold {@code lock}. */
    private boolean evictDownToTarget(Set<Partition> spared, boolean betweenOperations) {
        if (residentLoad() <= residentBudget) {
            return false; // below the high-water mark — nothing to do
        }
        long target = Math.min(lowWaterMark, residentBudget); // free down to low-water
        Set<Partition> unevictable = new LinkedHashSet<>(spared);
        while (residentLoad() > target) {
            Partition victim = firstEvictable(unevictable, betweenOperations && dirtyPolicy == DirtyPolicy.FORCE);
            if (victim == null) {
                return true; // nothing evictable: pinned, held, spared, or changed
            }
            evict(victim);
        }
        return false;
    }

    /** Whether a save would let a pass evict a partition it now cannot: a changed one, otherwise evictable. */
    private boolean anyEvictableDirty(Set<Partition> spared) {
        for (Partition partition : resident) {
            if (partition.isDirty() && !spared.contains(partition) && isEvictable(partition)) {
                return true;
            }
        }
        return false;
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

    /**
     * The least recently used partition a pass may evict now, other than {@code exclude}. A changed partition only
     * when {@code discardChanges}: the pass between operations under {@link DirtyPolicy#FORCE}.
     */
    private Partition firstEvictable(Set<Partition> exclude, boolean discardChanges) {
        EvictionAdvisor advice = advisor;
        if (advice != null) {
            Partition notInUse = firstEvictable(exclude, discardChanges, advice);
            if (notInUse != null) {
                return notInUse;
            }
        }
        return firstEvictable(exclude, discardChanges, null);
    }

    /** {@link #firstEvictable(Set, boolean)}, passing over what {@code advice} reports in use, if any. */
    private Partition firstEvictable(Set<Partition> exclude, boolean discardChanges, EvictionAdvisor advice) {
        for (Partition partition : resident) {
            if (exclude.contains(partition) || !isEvictable(partition)) {
                continue;
            }
            if (advice != null && advice.inUse(partition)) {
                continue; // in use: evicted only if nothing else can go
            }
            if (partition.isDirty() && (!discardChanges || !partition.isStored())) {
                // Changes leave memory only through a save, or under FORCE between operations, and never for a
                // partition not yet saved: discarding its changes would lose the partition itself (isStored).
                continue;
            }
            return partition;
        }
        return null;
    }

    /** Whether {@code partition} may be evicted at all, its changes aside. */
    private boolean isEvictable(Partition partition) {
        if (marks.isPinned(partition) || marks.isHeldForOperation(partition) || marks.isHeld(partition)) {
            return false;
        }
        if (protectRoots && isInUseModelRoot(partition)) {
            return false; // hold a model's root while the model is being navigated (§7.3)
        }
        return !isProtected(partition); // fairness/policy hold (§7.3) — e.g. a per-model floor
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

    /**
     * The partitions this manager counts as resident, least recently used first: a snapshot, for consistency
     * checks. Each should be loaded, and every loaded partition of the manager it serves should be here.
     */
    public List<Partition> residentPartitions() {
        return residentInLruOrder();
    }

    /**
     * Whether a structural move holds partitions resident ({@link #holdResident}). It releases them when it
     * completes, so between operations nothing is held this way.
     */
    public boolean holdsOperands() {
        synchronized (lock) {
            return marks.anyHeldForOperation();
        }
    }

    private void evict(Partition partition) {
        if (partition.isLoaded()) {
            // Not if already unloaded (by a caller's own resource().unload(), or a refresh): nothing to free.
            partition.resource().unload(); // objects become proxies; re-access re-resolves (§7.3)
            evictedThisPass.add(partition); // for the listeners, after the pass
        }
        resident.remove(partition);
    }

    /** The default {@link #setSaver saver}: save each changed resident partition's resource. */
    private boolean saveResidentDirty() {
        List<Partition> changed;
        synchronized (lock) {
            changed = resident.stream().filter(p -> p.isLoaded() && p.isDirty()).toList();
        }
        for (Partition partition : changed) {
            try {
                partition.resource().save(Collections.emptyMap());
            } catch (IOException e) {
                throw new UncheckedIOException("failed to save a changed partition before eviction", e);
            }
        }
        return true;
    }
}
