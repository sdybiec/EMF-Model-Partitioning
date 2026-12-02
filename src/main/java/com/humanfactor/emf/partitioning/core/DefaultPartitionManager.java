// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.Notifier;
import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.InternalEList;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

import com.humanfactor.emf.partitioning.access.ModelAccessStrategy;
import com.humanfactor.emf.partitioning.access.PartitionHolds;
import com.humanfactor.emf.partitioning.access.PlainModelAccessStrategy;
import com.humanfactor.emf.partitioning.concurrency.ConcurrencyController;
import com.humanfactor.emf.partitioning.concurrency.ConflictException;
import com.humanfactor.emf.partitioning.concurrency.DefaultConcurrencyController;
import com.humanfactor.emf.partitioning.coordination.LeaseLockService;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.eviction.EvictionManager;
import com.humanfactor.emf.partitioning.maintenance.DefaultMaintenanceCore;
import com.humanfactor.emf.partitioning.observability.PartitionStat;
import com.humanfactor.emf.partitioning.observability.PartitioningStatistics;
import com.humanfactor.emf.partitioning.store.PartitionStore;
import com.humanfactor.emf.partitioning.store.PartitionStoreUriHandler;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriProvider;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriProvider;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Default {@link PartitionManager} (spec §3, §5). Owns a {@link ResourceSet}
 * whose XMI resources use UUIDs so cross-partition references and containment
 * proxies serialize as resolvable hrefs (§9.3), and performs the initial
 * partitioning walk (§5).
 *
 * <p>Partition boundaries are realized as EMF cross-document containment: a
 * fragmenting child is moved into its own resource while remaining referenced by
 * its parent (the containment reference is proxy-resolving, so the parent keeps
 * the child and serializes an href — spec §7.2).
 */
public final class DefaultPartitionManager implements PartitionManager {

    private final ResourceSet resourceSet;
    private final PartitionUriResolver resolver;

    /**
     * Write-side naming of partition resources (spec §9.1, second bullet). Every partition file
     * this manager creates gets its URI from here, and {@link #createPartitionResource} checks the
     * answer against {@link #resolver} — the two are a pair and must agree (ADR 0005), because the
     * read paths ({@link #attachModel}, {@link #resolve}, {@link #deleteUnregisteredPartition}) have
     * only an id and so can only go through the resolver.
     */
    private final PartitionUriProvider uriProvider;

    /**
     * The id this manager has just decided for a fragment root that is not yet in its partition
     * resource. {@link #idOf} reads the id back off the XMI resource, and a root being created has
     * not joined one yet, so the default provider's id function reads it from here instead. Written
     * and cleared inside {@link #materializePartition}, which runs under {@link #structuralLock}.
     */
    private final Map<EObject, String> decidedIds = new IdentityHashMap<>();

    private PartitioningStrategy strategy;

    private final PartitionRegistry registry = new PartitionRegistry();

    /**
     * Partition id to the id of the partition whose list holds its root as a proxy: recorded when that partition
     * is loaded from disk, or when the child is evicted and leaves a proxy there. A hint for the eviction pass of
     * the child's next load ({@link #containingPartitionOf}); an entry outlived by a restructure only spares a
     * partition needlessly. Written on unload, which takes no manager lock.
     */
    private final Map<String, String> containingPartition = new ConcurrentHashMap<>();

    private final DefaultMaintenanceCore maintenanceCore;
    private final ModelAccessStrategy access;
    private final DefaultConcurrencyController concurrency = new DefaultConcurrencyController();
    private boolean maintenanceStarted;
    /**
     * True while {@link #save()} reconciles and saves: reconcile loads referrers to rewrite their proxies,
     * and an eviction pass on each load could unload one before its rewrite is saved. The budget is
     * enforced once the save is done.
     */
    private boolean evictionDeferred;

    /** Optional (spec §7.3): when installed, the manager drives eviction on every load/access. */
    private EvictionManager eviction;

    /** Optional (spec §13): when installed, partitions persist through the store with ETag CAS. */
    private PartitionStore store;

    /** Optional (spec §13.5-2): cross-host pessimistic lease locks for high-contention sections. */
    private LeaseLockService lockService;

    private final ReverseReferenceIndex referenceIndex;
    private final PartitionCatalog catalog;
    private final CrossReferenceScanner crossReferences;

    /**
     * Serializes structural operations (partitioning, split/merge, save, proxy
     * resolution that may load) and snapshot reads. Both the bookkeeping maps and
     * EMF's {@link ResourceSet} are not thread-safe, so a server hosting many
     * models on many threads must not mutate this manager's structure concurrently
     * (spec §10.1). Per-partition <em>content</em> parallelism is unaffected — it is
     * governed by {@link #concurrency} on already-resident partitions. The lock is
     * reentrant so nested helper calls compose.
     */
    private final ReentrantLock structuralLock = new ReentrantLock();

    /** What a write to a dead copy does (item 5 of docs/research/design-review.md). */
    private volatile StaleWritePolicy staleWritePolicy = StaleWritePolicy.REJECT;
    private final StaleWriteGuard staleWriteGuard = new StaleWriteGuard();

    // Cheap, load-safe statistics counters (spec §12).
    private final LongAdder statResolves = new LongAdder();
    private final LongAdder statResolveMisses = new LongAdder();
    private final LongAdder statSaves = new LongAdder();
    private final LongAdder statCreated = new LongAdder();
    private final LongAdder statDeleted = new LongAdder();
    private final Map<String, LongAdder> statAccess = new ConcurrentHashMap<>();

    /** Uses the plain-EMF access strategy (spec §11) and the default partition layout (§9.1). */
    public DefaultPartitionManager(URI baseUri) {
        this(baseUri, resourceSet -> new PlainModelAccessStrategy());
    }

    /**
     * Uses the default partition layout — {@code {base}/partitions/{rootId}.xmi} (spec §9.1, first
     * bullet).
     *
     * @param accessStrategyFactory builds the transaction-support strategy over the
     *        manager's resource set (§11) — e.g. {@code rs -> new PlainModelAccessStrategy()}
     *        or {@code EmfTransactionModelAccessStrategy::over}
     */
    public DefaultPartitionManager(URI baseUri, Function<ResourceSet, ModelAccessStrategy> accessStrategyFactory) {
        this(baseUri, accessStrategyFactory,
                new DefaultPartitionUriResolver(Objects.requireNonNull(baseUri, "baseUri")),
                DefaultPartitionUriProvider::new);
    }

    /**
     * Installs a custom partition layout (spec §9.1, second bullet): a caller that wants its
     * partition files foldered, extensioned or addressed differently — a prefix-folded
     * {@code partitions/ab/cd/{id}.xmi} to keep directories small, or a remote store's
     * scheme/authority (§13) — supplies the pair that implements it.
     *
     * <p><b>The pair must agree.</b> A partition's file is <em>derived, not stored</em> (ADR 0005):
     * the catalog records {@code partitionId -> modelId} and nothing about where the bytes live, and
     * the read paths ({@link #attachModel}, {@link #resolve}, {@link #deleteModel}) hold only an id,
     * so they can only ask {@code resolver}. A provider that puts a partition anywhere other than
     * {@code resolver.partitionResourceUri(id)} writes a file nothing can load again. That is checked
     * on every partition this manager creates, and an inconsistent pair fails there rather than
     * silently producing an unreadable model — which is why this constructor takes both and not just
     * one.
     *
     * <p>Within that constraint the layout is free in exactly one dimension: the id-to-URI mapping,
     * which both halves must spell the same way. It cannot put two fragment roots in one resource —
     * the proxy URI form of §9.2 names the file after the <em>target</em> fragment root's id, so
     * co-location is not expressible and a provider attempting it is rejected by the same check.
     *
     * @param resolver builds and parses partition and proxy URIs (§9.2); must be a bijection between
     *        fragment-root ids and partition resource URIs
     * @param providerFactory given that resolver and this manager's stable-id function, returns the
     *        write-side naming — {@code DefaultPartitionUriProvider::new} for the resolver's own
     *        layout. The id function is the manager's, not the caller's: it answers with the id the
     *        manager has decided for a root, including one not yet in a resource.
     */
    public DefaultPartitionManager(URI baseUri,
                                   Function<ResourceSet, ModelAccessStrategy> accessStrategyFactory,
                                   PartitionUriResolver resolver,
                                   BiFunction<PartitionUriResolver, Function<EObject, String>,
                                           PartitionUriProvider> providerFactory) {
        this.resourceSet = new ResourceSetImpl();
        // Managed resources call back after load so a partition loaded on demand — by
        // plain EMF proxy resolution, a reload, or re-access after release — is
        // re-registered under management (§10.5), not left unmanaged.
        installUuidXmiFactory(this.resourceSet);
        Objects.requireNonNull(baseUri, "baseUri");
        Objects.requireNonNull(resolver, "resolver");
        // The default layout names files case-safely; keep finding partitions a model written by Tessera 1.1.1 or
        // earlier stores under their raw ids. Asked through the resource set's converter, so it sees any store.
        this.resolver = resolver instanceof DefaultPartitionUriResolver layout
                ? layout.withLegacyFileNames(uri -> this.resourceSet.getURIConverter().exists(uri, null))
                : resolver;
        this.uriProvider = Objects.requireNonNull(
                Objects.requireNonNull(providerFactory, "providerFactory")
                        .apply(this.resolver, this::stableIdOf),
                "providerFactory returned no PartitionUriProvider");
        // Sidecars persist through the ResourceSet's URIConverter, so they live on whatever
        // store backs the model (filesystem or an installed object store, §13.3); lazy loading
        // tolerates the store handler being registered after construction.
        this.referenceIndex = new ReverseReferenceIndex(resourceSet.getURIConverter(), baseUri);
        this.catalog = new PartitionCatalog(resourceSet.getURIConverter(), baseUri);
        this.crossReferences = new CrossReferenceScanner(resourceSet, registry, resolver, referenceIndex);
        this.maintenanceCore = new DefaultMaintenanceCore(() -> strategy);
        this.access = accessStrategyFactory.apply(this.resourceSet);
        this.access.attach(new StrategyHolds());
        this.access.onCommitBoundary(this::reconcile);
    }

    /**
     * What a write to a dead copy does: an object of a partition unloaded (evicted, refreshed or released) while the
     * application kept a reference to it. By default ({@link StaleWritePolicy#REJECT}) it throws {@link
     * StaleObjectException}, where EMF would let it change the dead copy and be lost. Applies to partitions unloaded
     * from now on.
     */
    public void setStaleWritePolicy(StaleWritePolicy policy) {
        this.staleWritePolicy = Objects.requireNonNull(policy, "policy");
    }

    /** The transaction-support strategy in use (spec §11); plain-EMF by default. */
    public ModelAccessStrategy accessStrategy() {
        return access;
    }

    /** The concurrency controller (spec §10) — per-partition locks + version stamps. */
    public ConcurrencyController concurrencyController() {
        return concurrency;
    }

    /**
     * Install an {@link EvictionManager} so the manager <b>bounds resident memory
     * automatically</b> (spec §7.3): every partition that is materialized, loaded, or
     * accessed is touched into the eviction manager and, at each admission, eviction
     * runs to bring resident load back within budget. Configure the eviction manager's
     * budget, {@code sizeEstimator} (byte-budget), dirty policy, and any low-water mark
     * or per-model quotas before or after installing. Pass {@code null} to disable.
     *
     * <p>Once installed the manager drives eviction under its structural lock; callers may
     * still {@link EvictionManager#pin}/{@link EvictionManager#unpin} partitions safely.
     * The budget governs the steady-state resident set; the one-time migration of a
     * monolith in {@link #partition} is not itself bounded (the monolith is already in
     * memory), and eviction is reactive, so peak resident load is the budget plus at most
     * the partitions admitted since the last eviction pass.
     */
    public void installEviction(EvictionManager evictionManager) {
        locked(() -> {
            this.eviction = evictionManager;
            if (evictionManager instanceof DefaultEvictionManager dem) {
                // Persist dirty partitions through the same conditional path as save() so
                // SAVE_THEN_EVICT honours the store's ETag CAS (§13.5); a conflict keeps the
                // partition resident rather than clobbering a concurrent write.
                dem.setDirtySaver(this::saveDirtyForEviction);
                // An unload inside an open write transaction of a recording access strategy would be recorded with
                // the application's command, and undone with it: put the pass off until the transaction closes.
                dem.setEvictionGate(() -> !access.hasUndeliveredChanges());
            }
            if (evictionManager != null) {
                for (DefaultPartition partition : registry.all()) {
                    if (partition.isLoaded()) {
                        evictionManager.touch(partition); // account for what is already resident
                    }
                }
                evictionManager.onMemoryPressure();
            }
        });
    }

    /**
     * Persist a dirty partition before eviction, honouring the store CAS (§7.3, §13.5). A partition
     * holding an object whose maintenance is pending until the next {@link #save()} is kept resident
     * instead ({@link #hasPendingMaintenance}): a new fragment root not yet materialized, or an object
     * moved in whose referrers may still name its old partition. Unloaded, the object would be a proxy
     * when {@code save()} reconciles, and its partition, or its referrers' hrefs, would never be fixed.
     */
    private boolean saveDirtyForEviction(Partition partition) {
        DefaultPartition dp = (DefaultPartition) partition;
        if (access.hasUndeliveredChanges()) {
            return false; // an open transaction's changes are not pending maintenance yet: keep it until the commit
        }
        if (hasPendingMaintenance(dp.resource())) {
            return false; // keep resident until save() reconciles it
        }
        if (!membership().of(dp).inModel()) {
            // Removed from the model since the last save, alone or with an ancestor: save() deletes it.
            // Saving it could write references to objects removed after it; unloading it would lose its
            // content if it were added back before the save. Keep it resident until then.
            return false;
        }
        // A move is re-homed at the save, and a referrer whose reference was made since the last save, and
        // became a proxy when its target's partition was evicted, is found then only if it is still loaded.
        // Eviction must not write such a stale href, nor drop the moved object it names from memory first.
        crossReferences.rewriteLoadedProxies(maintenanceCore.pendingMovesIn(dp.resource()));
        crossReferences.rewriteProxiesIn(dp.resource(), maintenanceCore.pendingMoves());
        try {
            if (store != null) {
                saveToStore(dp.resource(), dp);       // conditional If-Match write
            } else {
                dp.resource().save(Collections.emptyMap());
            }
            dp.moveTo(PartitionState.LOADED); // stored now, if it was new
            // As saveAll does: the reverse-reference index must name this partition as a referrer of
            // what it now references, or a later move of a target cannot find it to rewrite (§9.4).
            referenceIndex.setPartitionTargets(dp.id(), crossReferences.interPartitionTargets(dp.resource()));
            referenceIndex.save();
            catalog.put(dp.id(), dp.modelId()); // a partition first written by eviction is in the model too
            catalog.save();
            return true;
        } catch (ConflictException conflict) {
            return false; // lost-update conflict — keep resident, do not evict/discard
        } catch (IOException e) {
            throw new UncheckedIOException("failed to save partition before eviction", e);
        }
    }

    /** Judges what is in the model against the removals and moves pending until the next save. */
    private ModelMembership membership() {
        return new ModelMembership(registry, maintenanceCore.pendingRemovals(),
                maintenanceCore.pendingMovesIncludingEvicted());
    }

    /**
     * Whether {@code resource} holds a new fragment root not yet materialized, or an object moved in
     * that something may reference by a stale href: one the reverse-reference index names referrers
     * for, in it or in its subtree. Adding new objects alone does not hold a partition resident.
     */
    private boolean hasPendingMaintenance(Resource resource) {
        if (maintenanceCore.hasPendingNewRootIn(resource)) {
            return true;
        }
        for (EObject moved : maintenanceCore.pendingMovesIn(resource)) {
            if (crossReferences.hasIndexedReferrers(moved)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Back this manager's persistence with a {@link PartitionStore}
     * — e.g. an S3 object store (spec §13.3, §13.7). Registers a store-backed {@code URIHandler}
     * for the base URI's scheme on the {@code ResourceSet}'s {@code URIConverter}, so the
     * unchanged XMI save/load pipeline provisions partition bytes from the store. Call before
     * {@link #partition}. With no store installed, partitions persist to the base URI's scheme
     * directly (the local filesystem for {@code file:} URIs).
     *
     * <p>Partition objects are stored under the base URI, and the reverse-reference index and
     * partition catalog sidecars next to them: they are read and written through the same
     * {@code URIConverter}, so through the store.
     */
    public void installStore(PartitionStore store) {
        Objects.requireNonNull(store, "store");
        locked(() -> {
            this.store = store;
            String scheme = resolver.partitionResourceUri("probe").scheme();
            resourceSet.getURIConverter().getURIHandlers()
                    .add(0, new PartitionStoreUriHandler(scheme, store));
        });
    }

    /**
     * Install a cross-host {@link LeaseLockService}
     * for <b>pessimistic</b> locking (spec §13.5-2), for high-contention partitions where
     * optimistic ETag retries (§13.5) waste work. Bracket an edit with {@link #lockPartition}.
     */
    public void installLockService(LeaseLockService lockService) {
        locked(() -> this.lockService = lockService);
    }

    /**
     * Acquire a cross-host lease lock on a partition before editing it (spec §13.5-2), so no other
     * host may write it while the lease is held. Requires a lock service (see
     * {@link #installLockService}); close the returned lease to release.
     *
     * <pre>
     *   try (var lease = manager.lockPartition(id, Duration.ofSeconds(30), Duration.ofSeconds(5))) {
     *       // edit and save the partition — exclusively across the fleet
     *   }
     * </pre>
     */
    public LeaseLockService.Lease lockPartition(
            String partitionId, Duration ttl, Duration wait) {
        LeaseLockService service = this.lockService;
        if (service == null) {
            throw new IllegalStateException("no lock service installed (call installLockService)");
        }
        return service.acquire(partitionId, ttl, wait);
    }

    /** Track {@code partition} as resident/most-recently-used, if eviction is installed. */
    private void trackResident(DefaultPartition partition) {
        if (eviction != null && partition != null) {
            eviction.touch(partition);
        }
    }

    /**
     * The partition whose list holds {@code partition}'s root as a proxy, if it is resident: the partition a load of
     * {@code partition} was reached from. EMF links a partition loaded through a containment proxy to its container
     * only once the load returns, so the eviction pass of the load cannot see the parent; {@link #containingPartition}
     * remembers it. {@code null} if unknown or not resident.
     */
    private DefaultPartition containingPartitionOf(DefaultPartition partition) {
        String parentId = containingPartition.get(partition.id());
        DefaultPartition parent = parentId == null ? null : registry.byId(parentId);
        return parent != null && parent != partition && parent.isLoaded() ? parent : null;
    }

    /**
     * Record {@code partition} as the containing partition of every partition whose root its newly loaded contents
     * hold as a proxy. Reads the contents without resolving anything.
     */
    private void recordNestedPartitions(Resource resource, DefaultPartition partition) {
        for (var it = EcoreUtil.getAllProperContents(resource, false); it.hasNext(); ) {
            InternalEObject object = (InternalEObject) it.next();
            if (object.eIsProxy()) {
                it.prune();
                String childId = object.eProxyURI() == null ? null : partitionIdFromUri(object.eProxyURI());
                if (childId != null) {
                    containingPartition.put(childId, partition.id());
                }
            }
        }
    }

    /** Bound resident memory after {@code loaded} was loaded, without evicting it inside its own load. */
    private void admit(DefaultPartition loaded) {
        admit(loaded, null);
    }

    /** As {@link #admit(DefaultPartition)}, knowing the partition {@code loaded} was reached from, if any. */
    private void admit(DefaultPartition loaded, DefaultPartition parent) {
        if (eviction instanceof DefaultEvictionManager dem && loaded != null) {
            if (!evictionDeferred) {
                dem.onAdmission(loaded, parent);
            }
        } else {
            enforceMemoryBudget();
        }
    }

    /** Run eviction to bring resident load back within budget, if eviction is installed. */
    private void enforceMemoryBudget() {
        if (eviction != null && !evictionDeferred) {
            eviction.onMemoryPressure();
        }
    }

    /** Whether edits since the last save await reconciliation (spec §6). */
    public boolean hasPendingMaintenance() {
        return locked(() -> maintenanceCore.hasPendingReconciliation());
    }

    @Override
    public void setStrategy(PartitioningStrategy strategy) {
        this.strategy = strategy;
    }

    @Override
    public ResourceSet resourceSet() {
        return resourceSet;
    }

    /** Run {@code body} while holding the structural lock (spec §10.1). */
    private void locked(Runnable body) {
        structuralLock.lock();
        try {
            body.run();
        } finally {
            structuralLock.unlock();
        }
    }

    /** Evaluate {@code body} while holding the structural lock (spec §10.1). */
    private <T> T locked(Supplier<T> body) {
        structuralLock.lock();
        try {
            return body.get();
        } finally {
            structuralLock.unlock();
        }
    }

    @Override
    public Partition partition(Resource monolithic) {
        Objects.requireNonNull(strategy, "strategy not set (call setStrategy first)");
        return locked(() -> {
            DefaultPartition[] holder = new DefaultPartition[1];
            access.write(() -> {
                if (monolithic.getContents().isEmpty()) {
                    throw new IllegalArgumentException("monolithic resource has no root object");
                }
                EObject root = monolithic.getContents().get(0);
                holder[0] = materializePartition(root, captureIds(root), null); // new model
                saveAll();
                resourceSet.getResources().remove(monolithic); // drop the now-empty monolith
                enforceMemoryBudget(); // the model is built and saved — bound it (§7.3)
            });
            startMaintenance();
            return holder[0];
        });
    }

    /**
     * Create a partition rooted at {@code root} and recurse into its containment
     * children (spec §5). Object ids are preserved from {@code capturedIds} where
     * present (so re-homing keeps ids stable, §9.3) and generated otherwise.
     */
    private DefaultPartition materializePartition(EObject root, Map<EObject, String> capturedIds, String modelId) {
        String id = idFor(root, capturedIds);
        if (registry.containsId(id)) {
            // Two fragment roots sharing an id would map to the same partition file
            // (§9.2) and silently overwrite each other — fatal for many models in one
            // store. Fail fast instead (§9.3 requires globally unique ids).
            throw new IllegalStateException("duplicate fragment-root id '" + id
                    + "': partition files would collide — fragment-root ids must be globally unique");
        }
        // A null modelId means this root starts its own model (§10.5): it becomes the
        // model id its whole partition subtree shares.
        String effectiveModel = modelId != null ? modelId : id;
        // The root is not in a resource yet, so idOf cannot read its id back; park the decided id
        // where the default provider's id function will find it (§9.1).
        decidedIds.put(root, id);
        Resource resource;
        try {
            resource = createPartitionResource(root, id);
        } finally {
            decidedIds.remove(root);
        }
        resource.getContents().add(root); // cross-document containment (§7.2)
        setId(resource, root, id);
        DefaultPartition partition = register(id, effectiveModel, resource, root);
        fragmentChildren(root, resource, capturedIds, effectiveModel);
        return partition;
    }

    /** The model a currently-managed {@code object} belongs to, or {@code null} if unmanaged. */
    private String modelIdOf(EObject object) {
        Resource resource = object.eResource();
        DefaultPartition partition = registry.byResource(resource);
        return partition == null ? null : partition.modelId();
    }

    /** Snapshot the stable ids of {@code root}'s subtree before it is moved (§9.3). */
    private Map<EObject, String> captureIds(EObject root) {
        Map<EObject, String> ids = new IdentityHashMap<>();
        captureId(ids, root);
        for (var it = root.eAllContents(); it.hasNext(); ) {
            captureId(ids, it.next());
        }
        return ids;
    }

    private static void captureId(Map<EObject, String> ids, EObject object) {
        String id = idOf(object);
        if (id != null) {
            ids.put(object, id);
        }
    }

    private static String idFor(EObject object, Map<EObject, String> capturedIds) {
        String id = capturedIds.get(object);
        return id != null ? id : newId();
    }

    /**
     * Begin observing edits so partitioning is maintained incrementally (spec §6).
     * Attached after the initial migration so the migration's own moves are not
     * mistaken for user edits.
     */
    private void startMaintenance() {
        if (!maintenanceStarted) {
            access.startObserving(resourceSet);
            access.changeSource().subscribe(maintenanceCore); // observe edits, not the migration
            maintenanceStarted = true;
        }
    }

    /**
     * Enforcement phase (spec §6.3): materialize partitions for objects that
     * became fragment roots since the last save, and delete partitions whose root
     * was removed from containment.
     */
    private void reconcile() {
        Repartition plan = new Repartition();
        for (EObject newRoot : maintenanceCore.drainNewFragmentRoots()) {
            if (newRoot.eIsProxy()) {
                continue; // a proxy resolved under observation (e.g. re-attach navigation), not a new root
            }
            if (newRoot.eResource() == null) {
                // Added and removed again since the last save (an undo, say): not in the model. Making it a
                // partition would give it a new id, which a redo putting it back would then keep.
                continue;
            }
            if (registry.containsRoot(newRoot)) {
                continue; // already its own partition
            }
            DefaultPartition owner = registry.byResource(newRoot.eResource());
            if (owner != null && owner.root() == newRoot) {
                continue; // already the root of a managed partition
            }
            plan.newRoots.add(newRoot);
        }
        ModelMembership membership = membership(); // before the removals are drained
        List<EObject> removals = maintenanceCore.drainRemovals();
        for (EObject removed : removals) {
            // EMF signals a move as a removal and an add. A moved object is still in the model: it may
            // root a partition now (promoted after the move), which must not be taken for an orphan.
            if (membership.of(removed).inModel()) {
                continue;
            }
            DefaultPartition orphan = partitionRootedAt(removed);
            if (orphan != null && stillContained(orphan, removed)) {
                continue; // a partition root moved, then evicted: the eviction detached the object recorded here
            }
            if (orphan != null) {
                plan.deletions.putIfAbsent(orphan.id(), orphan);
            }
            for (DefaultPartition nested : nestedPartitions(removed)) { // its subtree left the model with it
                plan.deletions.putIfAbsent(nested.id(), nested);
            }
        }
        // A reparent may have changed an object's partition (§9.4). Referrers hold it either resolved
        // (re-serialized with the new location once marked dirty) or as a proxy to its old location,
        // loaded or not. Those proxies are rewritten, found through the reverse-reference index, or a
        // stale href would be persisted and fail to resolve after a reopen. Only a moved object (removed
        // from one container and added to another, as EMF signals a move) can have such proxies: a new
        // one has no referrers on disk, and consulting the index for it would build the index's whole
        // reverse map on a save that only added objects.
        Set<EObject> removedSet = Collections.newSetFromMap(new IdentityHashMap<>());
        removedSet.addAll(removals);
        for (EObject reparented : maintenanceCore.drainReferenceUpdates()) {
            if (removedSet.contains(reparented)) {
                plan.rehome.add(reparented);
            }
            plan.reparented.add(reparented);
        }
        apply(plan);
    }

    /**
     * A change to how the model is cut into partitions (spec §5, §6.3, §14), which {@link #apply} makes to every
     * record of where objects are, in one order (docs/research/design-review.md, item 2). A split, a merge and the
     * save's reconcile each build one.
     */
    private static final class Repartition {
        /** Objects to become partitions of their own, in their parent's model. */
        final List<EObject> newRoots = new ArrayList<>();
        /** Partitions whose roots go back into the partition that holds them; then they are deleted. */
        final List<DefaultPartition> merges = new ArrayList<>();
        /** Objects that moved: their referrers' proxies must follow them. New roots and merged roots join them. */
        final Set<EObject> rehome = Collections.newSetFromMap(new IdentityHashMap<>());
        /** Objects added to a container since the last save: what references them is marked for saving. */
        final List<EObject> reparented = new ArrayList<>();
        /** Partitions to delete: removed from the model, or merged. */
        final Map<String, DefaultPartition> deletions = new LinkedHashMap<>();
        /** Whether to hold the partitions made resident until the caller releases its operands. */
        boolean holdOperands;
        /** The partitions made, in the order of {@link #newRoots}. */
        final List<DefaultPartition> created = new ArrayList<>();
    }

    /**
     * Make {@code plan}'s change, in this order, whatever asked for it:
     * <ol>
     *   <li>make the new partitions: resources, ids, registry;</li>
     *   <li>merge: roots back into their parents' resources, ids reapplied, index entries merged;</li>
     *   <li>mark the referrers of reparented objects for saving;</li>
     *   <li>re-home: rewrite every proxy, loaded or found through the index, to a moved object, and, when
     *       partitions are deleted, to every object moved since the last save, whose referrers may still name a
     *       file about to go;</li>
     *   <li>delete: files, registry, index and catalog entries.</li>
     * </ol>
     * Re-homing comes before deleting, so no href is ever left naming a deleted file (finding 18).
     */
    private void apply(Repartition plan) {
        for (EObject root : plan.newRoots) {
            DefaultPartition created = materializePartition(root, captureIds(root), modelIdOf(root)); // same model
            plan.created.add(created);
            if (plan.holdOperands) {
                holdOperand(created);
            }
            EObject container = root.eContainer();
            if (container != null && container.eResource() != null) {
                container.eResource().setModified(true); // the parent now references it by href
            }
            plan.rehome.add(root);
        }
        for (DefaultPartition merged : plan.merges) {
            EObject root = merged.root();
            Resource parentResource = root.eContainer().eResource();
            DefaultPartition parent = registry.byResource(parentResource);
            Map<EObject, String> capturedIds = captureIds(root); // preserve ids across the move (§9.3)
            merged.resource().getContents().remove(root); // reverts to the parent's resource
            reapplyIds(root, capturedIds);
            parentResource.setModified(true);
            // The parent now holds the merged objects' references. Its index entry is recorded at its next save;
            // until then, keep them indexed, or a target of theirs that moves before that save is not found for
            // re-homing and its referrer keeps a stale proxy.
            referenceIndex.mergeInto(merged.id(), parent.id());
            plan.rehome.add(root);
            plan.deletions.putIfAbsent(merged.id(), merged);
        }
        for (EObject reparented : plan.reparented) {
            crossReferences.markInboundReferencesDirty(reparented);
        }
        List<EObject> rehome = new ArrayList<>(plan.rehome);
        if (!plan.deletions.isEmpty()) {
            // An object moved out of a partition being deleted is re-homed at the save, and until then its
            // referrers' hrefs name that partition's file. Re-home the pending moves now.
            for (EObject moved : maintenanceCore.pendingMoves()) {
                if (plan.rehome.add(moved)) {
                    rehome.add(moved);
                }
            }
        }
        crossReferences.updateReferrers(rehome); // one pass over the loaded partitions for all of them
        plan.deletions.values().forEach(this::deletePartition);
    }

    /**
     * Recursively walk containment children, moving fragmenting children into new
     * partitions and keeping the rest in the current partition (spec §5).
     */
    private void fragmentChildren(EObject object, Resource currentResource, Map<EObject, String> capturedIds,
                                  String modelId) {
        for (EReference containment : object.eClass().getEAllContainments()) {
            for (EObject child : childrenOf(object, containment)) {
                if (strategy.isFragmenting(containment)) {
                    materializePartition(child, capturedIds, modelId); // same model, new partition
                    verifyCrossDocumentLink(object, containment, child);
                } else if (registry.containsRoot(child)) {
                    // Already a partition of its own, promoted before this one was made (§14.1): its objects
                    // and their ids stay in its resource, so this partition's ID map must not name them.
                    continue;
                } else {
                    setId(currentResource, child, idFor(child, capturedIds));
                    fragmentChildren(child, currentResource, capturedIds, modelId);
                }
            }
        }
    }

    /**
     * Fragmenting a child moves it into its own resource while keeping its parent link via EMF
     * <b>cross-document containment</b> (the parent re-serializes it as an {@code href}, §9.2). That
     * only works if the containment feature's list resolves proxies; a <em>non-resolving</em>
     * generated list ({@code EObjectContainmentEList} rather than its {@code .Resolving} variant)
     * detaches the child instead, silently dropping the parent → child link. Detect that here and
     * fail fast with an actionable message rather than producing an unnavigable model.
     *
     * <p>Dynamic models always support cross-document containment; generated models need
     * {@code containmentProxies="true"} in the genmodel (see {@code docs/tutorial.md}).
     */
    private void verifyCrossDocumentLink(EObject parent, EReference containment, EObject child) {
        if (child.eContainer() == parent) {
            return; // link preserved as cross-document containment — good
        }
        throw new IllegalStateException(
                "fragmenting containment '" + parent.eClass().getName() + "." + containment.getName()
                + "' dropped its parent link: the feature's list does not support cross-document "
                + "containment, so the partition would be unreachable from its parent. If this is a "
                + "generated EMF model, regenerate with containmentProxies=\"true\" in the genmodel "
                + "so the feature uses a resolving list; dynamic models support this already.");
    }

    @Override
    public Partition partitionOf(EObject object) {
        return locked(() -> registry.byResource(object.eResource()));
    }

    /**
     * Keep the partitions holding {@code objects} resident until the returned scope is closed, so that the
     * references to them stay live objects: not stale proxies, still {@code ==} to what navigation returns,
     * with their adapters (§7.3; see {@link DefaultEvictionManager#hold}):
     * <pre>{@code
     * try (DefaultEvictionManager.Hold held = manager.hold(book)) {
     *     ... // book stays loaded, whatever else is loaded meanwhile
     * }
     * }</pre>
     * With no eviction manager installed nothing is evicted, and the scope does nothing. With an eviction
     * manager other than a {@link DefaultEvictionManager}, it pins the partitions and unpins them on close.
     *
     * @throws IllegalArgumentException if an object is a proxy (re-navigate to it first), or is not in a
     *         partition of this manager
     */
    public DefaultEvictionManager.Hold hold(EObject... objects) {
        List<Partition> partitions = new ArrayList<>();
        for (EObject object : objects) {
            if (object.eIsProxy()) {
                throw new IllegalArgumentException("a proxy holds nothing; re-navigate to the object first: "
                        + ((InternalEObject) object).eProxyURI());
            }
            Partition partition = partitionOf(object);
            if (partition == null) {
                throw new IllegalArgumentException("not in a partition of this manager: " + object);
            }
            partitions.add(partition);
        }
        EvictionManager installed = locked(() -> eviction);
        if (installed instanceof DefaultEvictionManager dem) {
            return dem.hold(partitions.toArray(Partition[]::new));
        }
        if (installed == null) {
            return new DefaultEvictionManager.Hold(() -> { });
        }
        partitions.forEach(installed::pin);
        return new DefaultEvictionManager.Hold(() -> partitions.forEach(installed::unpin));
    }

    /**
     * Run an operation of the application's (§7.3; docs/research/design-review.md, item 3): until the returned scope
     * is closed, eviction keeps the partitions it changes loaded and evicts only unchanged ones, and closing it runs
     * a pass, which may then save and evict them. An operation's changes are never saved half way, and a walk inside
     * one stays bounded:
     * <pre>{@code
     * try (DefaultEvictionManager.Operation op = manager.operation()) {
     *     ... // edits: their partitions stay loaded until here
     * }
     * }</pre>
     * {@code PlainModelAccessStrategy.write} runs its action as one, and this manager runs its own (save, split,
     * merge) as ones. Under EMF Transaction, no eviction runs at all while a write transaction is open. With no
     * {@link DefaultEvictionManager} installed, the scope does nothing.
     */
    public DefaultEvictionManager.Operation operation() {
        EvictionManager installed = locked(() -> eviction);
        if (!(installed instanceof DefaultEvictionManager dem)) {
            return new DefaultEvictionManager.Operation(() -> { });
        }
        DefaultEvictionManager.Operation inner = dem.operation();
        return new DefaultEvictionManager.Operation(() -> locked(inner::close)); // its pass under the structural lock
    }

    /**
     * Reload one partition fresh from the store, discarding any unsaved local edits and refreshing
     * its compare-and-set token to the store's current version (spec §13.5). This is the clean way
     * to recover from a {@link ConflictException}: the
     * losing writer refreshes the single contended partition, re-applies its change on the fresh
     * state, and saves again — without re-attaching the whole model.
     *
     * <pre>
     *   try {
     *       manager.save();
     *   } catch (ConflictException conflict) {
     *       manager.refresh(manager.partitionOf(edited));  // re-read fresh from the store
     *       // re-navigate to the reloaded objects, re-apply the edit, then:
     *       manager.save();
     *   }
     * </pre>
     *
     * <p>After reload the objects the caller held are stale proxies; re-navigate from a live root to
     * reach the fresh instances. With no store installed this is a plain reload from disk.
     *
     * @return the partition's fresh root object, or {@code null} if it has no contents
     */
    public EObject refresh(Partition partition) {
        if (!partition.isStored()) {
            throw new IllegalStateException("partition " + partition.id()
                    + " has never been saved: there is no stored copy to refresh it from");
        }
        return locked(() -> {
            Resource resource = ((DefaultPartition) partition).resource();
            if (resource.isLoaded()) {
                resource.unload(); // drop stale content + unsaved edits
            }
            ensureLoaded(resource); // reload; onPartitionLoaded refreshes the CAS token (§13.5)
            return resource.getContents().isEmpty() ? null : resource.getContents().get(0);
        });
    }

    /**
     * Promote a contained object to its own partition — an instance-level dynamic
     * root (spec §14.1). Reuses the migration mechanics: the object is moved into a
     * new resource via cross-document containment, so its parent keeps the link and
     * re-serializes it as an href. Call {@link #save()} to persist.
     */
    public Partition promoteToPartition(EObject object) {
        try (DefaultEvictionManager.Operation op = operation()) {
            return promote(object);
        }
    }

    private Partition promote(EObject object) {
        return locked(() -> {
            // Resolve a proxy operand (e.g. its partition was evicted between the caller reading it
            // and this call) so we never move a proxy shell into a new partition (§14.5).
            EObject target = object.eIsProxy() ? resolveOperand(object) : object;
            DefaultPartition existing = registry.byRoot(target);
            if (existing != null) {
                return existing; // already its own partition
            }
            EObject container = target.eContainer();
            Resource parentResource = container != null ? container.eResource() : target.eResource();
            DefaultPartition source = registry.byResource(parentResource);

            // Hold the aggregate being re-cut resident: creating the new partition (and loading any
            // referrers) drives eviction, which must not unload our own operands mid-move (§14.5).
            holdOperand(source);
            // This move IS partitioning, not a user edit — don't feed it back into maintenance (§6.1).
            access.changeSource().suspend();
            try {
                Repartition plan = new Repartition();
                plan.newRoots.add(target);
                plan.holdOperands = true;
                access.write(() -> apply(plan));
                enforceMemoryBudget(); // a new partition became resident (§7.3)
                return plan.created.get(0);
            } finally {
                access.changeSource().resume();
                releaseHeldOperands();
                access.onRepartitioned(); // what holds partitions for objects may need to follow them
            }
        });
    }

    /** Resolve a proxy operand to its live object, failing fast if it cannot be resolved (§14.5). */
    /**
     * Resolves a partition root's in-place proxy where its parent holds it, so the reloaded root takes the proxy's
     * place in the parent's containment list and has that parent as its container. ({@link EcoreUtil#resolve}
     * loads the object but leaves the list holding the proxy.) Falls back to {@link #resolveOperand} for a proxy
     * with no container, the root of a model.
     */
    private EObject resolveInContainer(EObject proxy) {
        InternalEObject container = ((InternalEObject) proxy).eInternalContainer();
        if (container == null) {
            return resolveOperand(proxy);
        }
        EReference containment = proxy.eContainmentFeature(); // reads the container's class; never resolves
        EObject parent = container.eIsProxy() ? resolveInContainer(container) : container;
        if (containment.isMany()) {
            @SuppressWarnings("unchecked")
            InternalEList<EObject> children = (InternalEList<EObject>) parent.eGet(containment, false);
            int index = children.basicIndexOf(proxy);
            if (index >= 0) {
                return children.get(index); // the resolving get: loads, and replaces the proxy in the list
            }
        } else if (parent.eGet(containment, false) == proxy) {
            return (EObject) parent.eGet(containment, true);
        }
        return resolveOperand(proxy);
    }

    private EObject resolveOperand(EObject object) {
        EObject resolved = EcoreUtil.resolve(object, resourceSet);
        if (resolved.eIsProxy()) {
            throw new IllegalStateException("cannot repartition an unresolvable proxy: "
                    + ((InternalEObject) object).eProxyURI());
        }
        return resolved;
    }

    /** Hold a partition resident for the current structural move, if an eviction manager is installed. */
    private void holdOperand(DefaultPartition partition) {
        if (partition != null
                && eviction instanceof DefaultEvictionManager dem) {
            dem.holdResident(partition);
        }
    }

    /** Release the operands held for the just-completed structural move. */
    private void releaseHeldOperands() {
        if (eviction instanceof DefaultEvictionManager dem) {
            dem.releaseHeld();
        }
    }

    /**
     * Inline a partition back into its parent (spec §14.3 merge): the root reverts
     * to its container's resource and the partition file is deleted. Call
     * {@link #save()} to persist the parent's now-inline content.
     */
    public void inlinePartition(Partition partition) {
        try (DefaultEvictionManager.Operation op = operation()) {
            inline(partition);
        }
    }

    private void inline(Partition partition) {
        // An evicted partition is loaded first, through its parent: its root is moved out of its contents, which
        // an unloaded resource does not have, and only resolving it in its container's list reconnects the
        // reloaded root to that container.
        EObject root = locked(() -> {
            EObject current = partition.root();
            return current.eIsProxy() ? resolveInContainer(current) : current;
        });
        EObject container = root.eContainer();
        if (container == null) {
            throw new IllegalStateException("cannot inline the top-level root partition");
        }
        DefaultPartition parent = registry.byResource(container.eResource());
        locked(() -> {
            // Hold the parent (the inline target) and the partition being merged resident so a
            // mid-operation eviction cannot unload our operands (§14.5).
            holdOperand(parent);
            holdOperand((DefaultPartition) partition);
            // This move IS partitioning, not a user edit — don't feed it back into maintenance (§6.1).
            access.changeSource().suspend();
            try {
                Repartition plan = new Repartition();
                plan.merges.add((DefaultPartition) partition);
                access.write(() -> apply(plan));
            } finally {
                access.changeSource().resume();
                releaseHeldOperands();
                access.onRepartitioned(); // what holds partitions for objects may need to follow them
            }
        });
    }

    /** Re-set preserved ids on {@code root}'s subtree in whatever resource it now lives (§9.3). */
    private void reapplyIds(EObject root, Map<EObject, String> capturedIds) {
        reapplyId(root, capturedIds);
        for (var it = root.eAllContents(); it.hasNext(); ) {
            reapplyId(it.next(), capturedIds);
        }
    }

    private static void reapplyId(EObject object, Map<EObject, String> capturedIds) {
        String id = capturedIds.get(object);
        if (id != null && object.eResource() instanceof XMLResource xml) {
            xml.setID(object, id);
        }
    }

    private static String idOf(EObject object) {
        return object.eResource() instanceof XMLResource xml ? xml.getID(object) : null;
    }

    private void ensureLoaded(Resource resource) {
        if (!resource.isLoaded()) {
            try {
                resource.load(Collections.emptyMap());
            } catch (IOException e) {
                throw new UncheckedIOException("failed to load referrer partition", e);
            }
        }
    }

    @Override
    public EObject resolve(URI proxyUri) {
        String targetId = resolver.fragmentRootIdOf(proxyUri);
        // Load into the shared ResourceSet under the structural lock — a lazy load
        // mutates EMF state, so concurrent resolves would otherwise race (§10.1).
        return locked(() -> {
            DefaultPartition target = registry.byId(targetId);
            statResolves.increment();
            if (target == null || !target.resource().isLoaded()) {
                statResolveMisses.increment(); // will trigger a load
            }
            statAccess.computeIfAbsent(targetId, k -> new LongAdder()).increment();
            EObject resolved = resourceSet.getEObject(proxyUri, true);
            trackResident(registry.byId(targetId)); // update LRU for an already-resident hit
            enforceMemoryBudget();
            return resolved;
        });
    }

    /** A cheap, load-safe snapshot of operational statistics for tuning (spec §12). */
    public PartitioningStatistics statistics() {
        return locked(this::snapshot);
    }

    private PartitioningStatistics snapshot() {
        List<PartitionStat> rows = new ArrayList<>();
        int resident = 0;
        long totalBytes = 0;
        for (DefaultPartition partition : registry.all()) {
            long bytes = fileBytesOf(partition);
            boolean loaded = partition.isLoaded();
            if (loaded) {
                resident++;
            }
            if (bytes > 0) {
                totalBytes += bytes;
            }
            LongAdder access = statAccess.get(partition.id());
            rows.add(new PartitionStat(partition.id(), bytes, loaded, partition.isDirty(),
                    partition.version(), access == null ? 0 : access.sum()));
        }
        return new PartitioningStatistics(rows.size(), resident, totalBytes,
                statResolves.sum(), statResolveMisses.sum(), statSaves.sum(),
                statCreated.sum(), statDeleted.sum(), rows);
    }

    private static long fileBytesOf(DefaultPartition partition) {
        String fileString = partition.resource().getURI().toFileString();
        if (fileString == null) {
            return -1;
        }
        File file = new File(fileString);
        return file.exists() ? file.length() : -1;
    }

    @Override
    public void save() {
        try (DefaultEvictionManager.Operation op = operation()) {
            saveAsOperation();
        }
    }

    private void saveAsOperation() {
        locked(() -> {
            evictionDeferred = true; // until the partitions reconcile loads and rewrites are saved
            try {
                if (maintenanceStarted) {
                    access.fireCommitBoundary(); // enforcement phase (§6.3)
                }
                access.write(this::saveAll);
                access.onRepartitioned(); // before the pass below: reconcile may have made or deleted partitions
            } finally {
                evictionDeferred = false;
            }
            enforceMemoryBudget(); // reconcile may have materialized or loaded partitions (§7.3)
        });
    }

    /** The partition with the given fragment-root id, if known to this manager. */
    public Partition partitionById(String id) {
        return locked(() -> registry.byId(id));
    }

    /** All partitions currently known to this manager (a snapshot). */
    public Collection<Partition> partitions() {
        return locked(() -> List.copyOf(registry.all()));
    }

    /**
     * All partitions belonging to the same model as {@code member} (spec §10.5) — a
     * snapshot. Any partition of the model may be passed; grouping is by model id
     * and needs no loading.
     */
    public Collection<Partition> modelPartitions(Partition member) {
        String modelId = ((DefaultPartition) member).modelId();
        return locked(() -> registry.all().stream()
                .filter(p -> p.modelId().equals(modelId))
                .map(Partition.class::cast)
                .toList());
    }

    /**
     * Release a whole model from memory while leaving it persisted (spec §10.5):
     * unload every partition of {@code member}'s model and drop all of its in-memory
     * bookkeeping (registry maps, per-partition access counters, resource-set
     * entries), so a server can shed an idle model without leaking. On-disk files and
     * the reverse-reference index are kept, so the model still exists on the store.
     */
    public void releaseModel(Partition member) {
        String modelId = ((DefaultPartition) member).modelId();
        locked(() -> {
            for (DefaultPartition partition : membersOf(modelId)) {
                partition.moveTo(PartitionState.RELEASED); // first: the unload below is not an eviction
                Resource resource = partition.resource();
                if (resource.isLoaded()) {
                    resource.unload();
                }
                resourceSet.getResources().remove(resource); // keep the file, drop the handle
                unregister(partition);
            }
        });
    }

    /**
     * Re-attach a persisted model into this live manager (spec §10.5), the inverse of
     * {@link #releaseModel}: load its root partition (which registers it via the
     * load-callback) and start observing edits, returning the root partition. The
     * model's other partitions re-attach lazily as they are navigated. Works both to
     * revive a released model and to adopt a model persisted by another manager.
     */
    public Partition attachModel(String rootId) {
        return locked(() -> {
            Resource rootResource = resourceSet.getResource(resolver.partitionResourceUri(rootId), true);
            startMaintenance(); // observe edits to the re-attached model
            return registry.byResource(rootResource);
        });
    }

    /**
     * Permanently delete a whole model (spec §10.5): {@link #releaseModel} plus
     * deletion of every partition file and its reverse-reference-index entries.
     * After this the model leaves no trace in memory or on the store — the primitive
     * a long-lived server needs to churn models without unbounded growth. Covers
     * partitions that are only known from the catalog (never loaded this session).
     */
    public void deleteModel(Partition member) {
        String modelId = ((DefaultPartition) member).modelId();
        locked(() -> {
            for (DefaultPartition partition : membersOf(modelId)) {
                deletePartition(partition); // deletes file + prunes maps, counters, index, catalog
            }
            for (String id : catalog.partitionsOf(modelId)) {
                deleteUnregisteredPartition(id); // unloaded partitions, from the persisted catalog
            }
            referenceIndex.save();
            catalog.save();
        });
    }

    private void deleteUnregisteredPartition(String id) {
        Resource resource = resourceSet.getResource(resolver.partitionResourceUri(id), false);
        if (resource == null) {
            resource = resourceSet.createResource(resolver.partitionResourceUri(id));
        }
        try {
            resource.delete(Collections.emptyMap());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to delete partition " + id, e);
        }
        referenceIndex.removePartition(id);
        catalog.remove(id);
        statAccess.remove(id);
    }

    /**
     * Diagnostic (spec §10.5): the number of per-partition access counters retained
     * in memory. Grows as partitions are resolved and returns to zero once every
     * model is released or deleted — a direct leak check for a long-lived server.
     */
    public int retainedAccessCounters() {
        return locked(statAccess::size);
    }

    private List<DefaultPartition> membersOf(String modelId) {
        return registry.all().stream()
                .filter(p -> p.modelId().equals(modelId))
                .toList();
    }

    private void unregister(DefaultPartition partition) {
        registry.remove(partition);
        statAccess.remove(partition.id());
        concurrency.forget(partition); // release starts a fresh optimistic epoch on re-attach (§10.5)
        if (eviction != null) {
            eviction.forget(partition); // no longer resident
        }
    }

    // --- helpers ------------------------------------------------------------

    /**
     * The resource that will hold {@code fragmentRoot}'s partition, named by the installed
     * {@link PartitionUriProvider} (spec §9.1).
     *
     * <p>The naming pair is checked here, on every partition created, because here is where both
     * halves are in hand. A provider that answers anything other than the resolver's URI for the
     * same id has written a file that no read path can find again — {@link #attachModel},
     * {@link #resolve} and {@link #deleteModel} all hold an id and nothing else, and ADR 0005 is
     * explicit that a partition's location is derived from that id rather than recorded anywhere.
     * One URI construction per partition created is a cheap price for turning that prose contract
     * into something that fails at the write rather than at a load months later.
     */
    private Resource createPartitionResource(EObject fragmentRoot, String fragmentRootId) {
        URI expected = resolver.partitionResourceUri(fragmentRootId);
        URI named = uriProvider.resourceUriFor(fragmentRoot);
        if (!expected.equals(named)) {
            throw new IllegalStateException(
                    "partition naming pair disagrees for fragment root '" + fragmentRootId
                            + "': the PartitionUriProvider names <" + named
                            + "> but the PartitionUriResolver reads the id back from <" + expected
                            + ">. A partition's location is derived from its fragment-root id, not"
                            + " stored (ADR 0005), so the read paths can only look where the resolver"
                            + " says: install a resolver whose partitionResourceUri agrees with the"
                            + " provider, or drop the custom provider.");
        }
        Resource resource = resourceSet.createResource(named);
        resource.setTrackingModification(true); // so isModified reflects edits (§6.3, §10.2)
        return resource;
    }

    /**
     * The stable id of {@code object} as this manager knows it (spec §9.3). This is the id function
     * the installed {@link PartitionUriProvider} is built over, so a custom provider names partitions
     * from the manager's ids and never invents its own.
     *
     * <p>A decided id wins over the one the object's resource currently reports, and the order
     * matters. {@link #idOf} reads the id back off an XMI resource, and for a fragment root
     * mid-creation that is either nothing — the root has not joined its partition yet, or came from a
     * monolith that is not an XMI resource at all — or, worse, a UUID EMF assigned when the object
     * attached, which {@link #setId} is about to overwrite with the id chosen here. Reading the
     * resource first would name the partition file after that transient UUID while every later lookup
     * used the decided id.
     */
    private String stableIdOf(EObject object) {
        String decided = decidedIds.get(object);
        return decided != null ? decided : idOf(object);
    }

    private DefaultPartition register(String id, String modelId, Resource resource, EObject root) {
        DefaultPartition partition = new DefaultPartition(id, modelId, resource, root, PartitionState.NEW);
        registry.add(partition);
        linkResource(partition);
        statCreated.increment();
        trackResident(partition); // account against the eviction budget (§7.3)
        return partition;
    }

    /**
     * Register a partition discovered by loading it from the store (re-attach), as
     * opposed to {@link #register} which materializes a brand-new one. Not counted as
     * a creation; tracks modification so later edits are detected (§6.3).
     */
    private DefaultPartition registerLoaded(String id, String modelId, Resource resource, EObject root) {
        resource.setTrackingModification(true);
        DefaultPartition partition = new DefaultPartition(id, modelId, resource, root, PartitionState.LOADED);
        partition.setVersion(concurrency.currentVersion(partition)); // align with any retained stamp
        if (store != null) {
            partition.setStoreToken(store.versionToken(resource.getURI())); // ETag we are editing against (§13.5)
        }
        registry.add(partition);
        linkResource(partition);
        trackResident(partition); // account against the eviction budget (§7.3)
        return partition;
    }

    /**
     * The partition whose root {@code object} is, or null. An unloaded partition's root is a proxy the root index
     * does not hold (§7.3), so a proxy is looked up by its URI, and accepted only if it is that partition's root.
     */
    private DefaultPartition partitionRootedAt(EObject object) {
        DefaultPartition partition = registry.byRoot(object);
        if (partition == null && object.eIsProxy()) {
            String id = resolver.fragmentRootIdIfPartition(((InternalEObject) object).eProxyURI().trimFragment());
            DefaultPartition candidate = id != null ? registry.byId(id) : null;
            if (candidate != null && candidate.root() == object) {
                partition = candidate;
            }
        }
        return partition;
    }

    /**
     * Whether {@code partition}, whose root was {@code recorded} when a removal was recorded, is still in the
     * model under another object. Evicting a partition swaps a fresh proxy into its parent's list in place of
     * its old root ({@link ManagedResource#doUnload}), which detaches the old root: a partition root moved and
     * then evicted before the save leaves a removal whose object has no container, while the partition's current
     * root, the proxy, has one.
     */
    private static boolean stillContained(DefaultPartition partition, EObject recorded) {
        EObject current = partition.root();
        return current != null && current != recorded && ((InternalEObject) current).eInternalContainer() != null;
    }

    /**
     * Every partition rooted inside {@code removed}'s subtree, which left the model with it, for the save to
     * delete. Walks containment without resolving. A nested partition not loaded in this session is a proxy in
     * the walk: it is loaded, which registers it (register-on-load, §10.5) so that it can be deleted with its
     * catalog and index entries, and its own subtree walked. Runs inside {@code save()}, where eviction is
     * deferred, so nothing the walk has reached is unloaded under it.
     */
    private Collection<DefaultPartition> nestedPartitions(EObject removed) {
        Deque<EObject> subtrees = new ArrayDeque<>();
        subtrees.push(removed);
        Map<String, DefaultPartition> nested = new LinkedHashMap<>();
        while (!subtrees.isEmpty()) {
            EObject top = subtrees.pop();
            for (var it = EcoreUtil.getAllContents(Collections.singleton(top), false); it.hasNext(); ) {
                EObject object = (EObject) it.next();
                if (object == top) {
                    continue;
                }
                DefaultPartition partition = partitionRootedAt(object);
                if (partition == null && object.eIsProxy()) {
                    URI uri = ((InternalEObject) object).eProxyURI().trimFragment();
                    String id = resolver.fragmentRootIdIfPartition(uri);
                    if (id == null || nested.containsKey(id)) {
                        continue;
                    }
                    // A partition this session knows may hold another root object than this proxy: its parent was
                    // evicted and reloaded while it stayed loaded, unsaved perhaps, with no file to load yet.
                    partition = registry.byId(id);
                    if (partition == null) {
                        if (!resourceSet.getURIConverter().exists(uri, null)) {
                            continue;
                        }
                        resourceSet.getResource(uri, true);
                        partition = registry.byId(id);
                    }
                    if (partition != null && partition.isLoaded()) {
                        subtrees.push(partition.root()); // a proxy's contents are not in this walk
                    }
                }
                if (partition != null && !partition.id().equals(partition.modelId())) {
                    nested.putIfAbsent(partition.id(), partition);
                }
            }
        }
        return nested.values();
    }

    /**
     * The access strategy's way to keep partitions resident ({@link PartitionHolds}): through the eviction manager
     * installed when a hold is taken, as {@link #hold} does.
     */
    private final class StrategyHolds implements PartitionHolds {

        @Override
        public AutoCloseable operation() {
            return DefaultPartitionManager.this.operation();
        }

        @Override
        public URI relocated(URI proxyUri) {
            String objectId = proxyUri.fragment();
            String named = resolver.fragmentRootIdIfPartition(proxyUri.trimFragment());
            if (objectId == null || named == null) {
                return proxyUri;
            }
            return locked(() -> {
                for (DefaultPartition partition : registry.all()) {
                    if (partition.isLoaded() && partition.resource() instanceof XMLResource xml) {
                        EObject target = xml.getIDToEObjectMap().get(objectId);
                        if (target != null && target.eResource() == xml) {
                            return partition.id().equals(named) ? proxyUri : resolver.proxyUri(partition.id(), objectId);
                        }
                    }
                }
                return proxyUri;
            });
        }

        @Override
        public Set<String> partitionIdsOf(Collection<?> notifiers) {
            return locked(() -> {
                Set<String> ids = new LinkedHashSet<>();
                for (Object notifier : notifiers) {
                    Resource resource = notifier instanceof Resource r ? r
                            : notifier instanceof EObject object && !object.eIsProxy() ? object.eResource() : null;
                    DefaultPartition partition = registry.byResource(resource);
                    if (partition != null) {
                        ids.add(partition.id());
                    }
                }
                return ids;
            });
        }

        @Override
        public Runnable hold(Set<String> partitionIds) {
            List<Partition> partitions = locked(() -> partitionIds.stream().map(registry::byId)
                    .filter(Objects::nonNull).map(Partition.class::cast).toList());
            EvictionManager installed = locked(() -> eviction);
            if (partitions.isEmpty() || installed == null) {
                return () -> { };
            }
            if (installed instanceof DefaultEvictionManager dem) {
                return dem.hold(partitions.toArray(Partition[]::new))::close;
            }
            partitions.forEach(installed::pin);
            boolean[] released = {false};
            return () -> {
                if (!released[0]) {
                    released[0] = true;
                    partitions.forEach(installed::unpin);
                }
            };
        }
    }

    /** Lets the partition's resource tell it, on unload, which proxy now stands for its root. */
    private static void linkResource(DefaultPartition partition) {
        if (partition.resource() instanceof ManagedResource managed) {
            managed.partition = partition;
        }
    }

    private void deletePartition(DefaultPartition partition) {
        partition.moveTo(PartitionState.DELETED); // first: the delete below unloads it, which is not an eviction
        try {
            // Detach a removed partition's content rather than let delete() unload it: unloading would turn the
            // objects into proxies in place, and an undo of the removal (EMF Transaction) puts these very objects
            // back. Detached, they stay whole, and the save after the undo makes them a partition again.
            Resource resource = partition.resource();
            if (resource.isLoaded() && !resource.getContents().isEmpty()) {
                resource.getContents().clear();
            }
            partition.resource().delete(Collections.emptyMap());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to delete orphaned partition", e);
        }
        registry.remove(partition);
        referenceIndex.removePartition(partition.id());
        catalog.remove(partition.id());
        statAccess.remove(partition.id());
        concurrency.forget(partition); // drop version stamp + lock (no leak)
        if (eviction != null) {
            eviction.forget(partition); // stop counting it against the budget
        }
        statDeleted.increment();
    }

    /** Persist only dirty partitions and bump their version stamps (§6.3, §10.2). */
    private void saveAll() {
        try {
            // Snapshot the entries: persisting a partition can lazily load another (registering it),
            // which would structurally modify the registry mid-iteration.
            for (DefaultPartition partition : registry.snapshot()) {
                Resource resource = partition.resource();
                if (!resource.isLoaded()) {
                    continue; // evicted: unloading a tracking resource marks it modified; never
                              // persist an unloaded partition or we would overwrite it with an empty file
                }
                if (!resource.isModified()) {
                    continue; // not dirty — nothing to persist (§6.3)
                }
                if (store != null) {
                    saveToStore(resource, partition); // conditional write: store ETag CAS (§13.5)
                } else {
                    resource.save(Collections.emptyMap()); // tracking resets isModified to false
                    partition.setVersion(concurrency.verifyAndBump(partition, partition.version()));
                }
                partition.moveTo(PartitionState.LOADED); // stored now, if it was new
                referenceIndex.setPartitionTargets(partition.id(), crossReferences.interPartitionTargets(resource));
                catalog.put(partition.id(), partition.modelId()); // so it can be re-attached on load
                statSaves.increment();
            }
            referenceIndex.save();
            catalog.save();
        } catch (IOException e) {
            throw new UncheckedIOException("failed to persist partitions", e);
        }
    }

    /**
     * Persist one partition through the store with a compare-and-set on its ETag (spec §13.5,
     * §13.2), giving <b>cross-host</b> optimistic concurrency: the write succeeds only if the
     * object is unchanged since this manager loaded it. A concurrent write from another process
     * fails the CAS with a {@link ConflictException},
     * and the resource stays dirty so the caller can reload and retry.
     */
    private void saveToStore(Resource resource, DefaultPartition partition) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        resource.save(bytes, Collections.emptyMap()); // XMI serialize + reset isModified
        URI uri = resource.getURI();
        try (var out = store.openConditionalOutput(uri, partition.storeToken())) {
            out.write(bytes.toByteArray());
        } catch (ConflictException conflict) {
            resource.setModified(true); // not persisted — allow a retry after reload
            throw conflict;
        }
        partition.setStoreToken(store.versionToken(uri));   // the new ETag is the next expected token
        partition.setVersion(partition.version() + 1);      // observability; the store token is authoritative
    }

    private static void setId(Resource resource, EObject object, String id) {
        ((XMLResource) resource).setID(object, id);
    }

    @SuppressWarnings("unchecked")
    private static List<EObject> childrenOf(EObject object, EReference containment) {
        Object value = object.eGet(containment);
        if (containment.isMany()) {
            return new ArrayList<>((Collection<EObject>) value);
        }
        return value == null ? List.of() : List.of((EObject) value);
    }

    private static String newId() {
        return "p-" + UUID.randomUUID();
    }

    private void installUuidXmiFactory(ResourceSet resourceSet) {
        Resource.Factory uuidFactory = new XMIResourceFactoryImpl() {
            @Override
            public Resource createResource(URI uri) {
                return new ManagedResource(uri);
            }
        };
        Map<String, Object> extensionToFactory =
                resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap();
        extensionToFactory.put("xmi", uuidFactory);
        extensionToFactory.put(Resource.Factory.Registry.DEFAULT_EXTENSION, uuidFactory);
    }

    /** The object with ID {@code id} in a loaded partition other than {@code from}, or {@code null}. */
    private EObject relocated(Resource from, String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (Resource resource : List.copyOf(resourceSet.getResources())) {
            if (resource != from && resource.isLoaded() && resource instanceof XMLResource xml) {
                EObject object = xml.getIDToEObjectMap().get(id);
                if (object != null) {
                    return object;
                }
            }
        }
        return null;
    }

    /**
     * A partition's resource: UUID XMI, registered on load (§10.5), and released on unload (§7.3).
     */
    private final class ManagedResource extends XMIResourceImpl {

        /** The partition this resource backs, once registered; read without the structural lock. */
        private volatile DefaultPartition partition;

        ManagedResource(URI uri) {
            super(uri);
        }

        @Override
        protected boolean useUUIDs() {
            return true;
        }

        /**
         * An object this partition no longer holds may have moved to another partition since the last
         * save (a reparent, §9.4). Referrers keep proxies to its old location until the save rewrites
         * them, and EMF matches a proxy to its object only by resolving it: an opposite update (clearing
         * a moved book's author, say) would miss it and leave a dangling entry. IDs are unique across
         * the model, so look the ID up in the other loaded partitions before giving up.
         */
        @Override
        public EObject getEObject(String uriFragment) {
            EObject found = super.getEObject(uriFragment);
            return found != null ? found : relocated(this, uriFragment);
        }

        @Override
        public void load(Map<?, ?> options) throws IOException {
            // Deserializing the graph (and any eviction the register-on-load triggers)
            // fires ADD/SET/REMOVE notifications that are framework churn, not user edits.
            // Keep them out of the maintenance delta stream (§6.1) — otherwise every lazy
            // load floods maintenance, and under eviction reconciliation never converges.
            var changeSource = access != null ? access.changeSource() : null;
            if (changeSource != null) {
                changeSource.suspend();
            }
            try {
                super.load(options);
                onPartitionLoaded(this); // register-on-load (§10.5)
            } finally {
                if (changeSource != null) {
                    changeSource.resume();
                }
            }
        }

        /**
         * EMF's unload turns this partition's objects into proxies <em>in place</em>, contents and all, so the
         * two things that still point at its root - the parent's containment list, and this partition's record -
         * would keep the whole unloaded tree in memory, however many partitions were evicted. Point both at a
         * fresh, empty proxy with the same URI instead (§7.3). The old tree itself is left as EMF leaves it, so
         * code still walking it (a traversal that triggered the eviction) carries on, and it becomes garbage
         * when that code lets go. Runs on whichever thread unloads, so it takes no manager lock.
         *
         * <p>The parent is found before EMF's unload, which can clear a root's container, and found as the
         * <em>live</em> object whose list holds the root: where the containment has a container reference as its
         * opposite, a partition loaded from disk names its parent by {@code href}, so its root's container is a
         * proxy for the parent rather than the parent itself.
         */
        /**
         * Unloading this partition (an eviction, a refresh, or an application's own call) begins here, before
         * anything is unloaded. One made in this session and never saved cannot be unloaded: it has no stored copy,
         * so it would be lost, and its parent's reference to it saved dangling.
         */
        @Override
        protected Notification setLoaded(boolean loaded) {
            DefaultPartition owner = partition;
            if (!loaded && isLoaded() && owner != null) {
                switch (owner.state()) {
                    case NEW -> throw new IllegalStateException("partition " + owner.id()
                            + " has never been saved: unloading it would lose it; save first");
                    case LOADED -> owner.moveTo(PartitionState.EVICTED);
                    default -> { } // deleted or released: the manager is already letting go of it
                }
            }
            return super.setLoaded(loaded);
        }

        @Override
        protected void doUnload() {
            List<EObject> dead = new ArrayList<>(); // this partition's own objects, to guard once they are dead copies
            if (staleWritePolicy == StaleWritePolicy.REJECT) {
                getAllProperContents(getContents()).forEachRemaining(dead::add);
            }
            List<EObject> roots = new ArrayList<>(getContents());
            List<InternalEObject> parents = new ArrayList<>(roots.size());
            List<EReference> features = new ArrayList<>(roots.size());
            for (EObject root : roots) {
                parents.add(liveContainer(root));
                features.add(root.eContainmentFeature()); // reads the container's class; never resolves
            }
            super.doUnload();
            for (int i = 0; i < roots.size(); i++) {
                EObject root = roots.get(i);
                EObject stub = EcoreUtil.create(root.eClass());
                ((InternalEObject) stub).eSetProxyURI(((InternalEObject) root).eProxyURI());
                replaceInContainer(parents.get(i), features.get(i), root, stub);
                DefaultPartition owner = partition;
                if (owner != null) {
                    owner.unloaded(stub);
                    if (parents.get(i) != null && parents.get(i).eResource() instanceof ManagedResource holder
                            && holder.partition != null) {
                        containingPartition.put(owner.id(), holder.partition.id()); // for its reload's pass
                    }
                }
            }
            for (EObject object : dead) {
                object.eAdapters().add(staleWriteGuard); // EMF's unload cleared their adapters
            }
        }
    }

    /**
     * Rejects a write to a dead copy ({@link StaleWritePolicy#REJECT}): a change to an attribute or a containment of
     * an object unloaded with its partition. Two changes EMF makes to a dead copy itself pass: to a non-containment
     * reference, when a live object changes the other end of a two-way reference that holds it; and removing a live
     * child from its containment, when {@code eContainer()} resolves the dead copy a child of another partition still
     * names as its container, and moves the child to the live one.
     */
    private static final class StaleWriteGuard extends AdapterImpl {

        @Override
        public void notifyChanged(Notification notification) {
            if (notification.isTouch() || notification.getEventType() == Notification.RESOLVE
                    || notification.getEventType() == Notification.REMOVING_ADAPTER) {
                return;
            }
            Object feature = notification.getFeature();
            boolean ownState = feature instanceof EAttribute
                    || feature instanceof EReference reference && reference.isContainment();
            if (!ownState || !(notification.getNotifier() instanceof InternalEObject dead)) {
                return;
            }
            if (notification.getEventType() == Notification.REMOVE
                    && notification.getOldValue() instanceof InternalEObject child
                    && child.eInternalContainer() != null && child.eInternalContainer() != dead
                    && !child.eInternalContainer().eIsProxy()) {
                return; // EMF moving a live child to its live container, resolving the dead copy it named (eContainer)
            }
            throw new StaleObjectException(dead.eClass().getName() + "." + ((EStructuralFeature) feature).getName()
                    + " was changed on a dead copy of " + dead.eProxyURI() + ": its partition was unloaded while this"
                    + " reference was kept, so the change would be lost. Re-navigate to the live object, or hold its"
                    + " partition while you keep the object (DefaultPartitionManager.hold).");
        }

        @Override
        public boolean isAdapterForType(Object type) {
            return type == StaleWriteGuard.class;
        }

        @Override
        public void setTarget(Notifier newTarget) {
            // one guard for every dead copy: no single target
        }
    }

    /**
     * The object whose containment list or reference holds {@code root}: its container, or, when that is a proxy
     * (a partition loaded from disk whose containment has a container reference as its opposite), the live object
     * the proxy stands for, if its partition is loaded. Never loads anything; {@code null} if there is no live
     * parent, which then holds no tree to release.
     */
    private static InternalEObject liveContainer(EObject root) {
        InternalEObject container = ((InternalEObject) root).eInternalContainer();
        if (container == null || !container.eIsProxy()) {
            return container;
        }
        Resource rootResource = root.eResource();
        ResourceSet set = rootResource == null ? null : rootResource.getResourceSet();
        URI uri = container.eProxyURI();
        if (set == null || uri == null) {
            return null;
        }
        Resource parentResource = set.getResource(uri.trimFragment(), false);
        if (parentResource == null || !parentResource.isLoaded()) {
            return null;
        }
        EObject live = parentResource.getEObject(uri.fragment());
        return live == null || live.eIsProxy() ? null : (InternalEObject) live;
    }

    /**
     * Puts {@code replacement} where {@code object} sits in {@code container}'s {@code containment}. A set, not a
     * remove and add, so an iterator over that list stays valid; and with the container's delivery off, so neither
     * maintenance (§6.1) nor modification tracking sees it: the container's serialized form, an {@code href} to the
     * same URI, does not change.
     */
    private static void replaceInContainer(InternalEObject container, EReference containment, EObject object,
                                           EObject replacement) {
        if (container == null || containment == null) {
            return;
        }
        boolean deliver = container.eDeliver();
        boolean replacementDelivers = replacement.eDeliver();
        container.eSetDeliver(false);
        // Linking the replacement attaches it to the container's resource, modification-tracking adapter and
        // all, and its own notification of its new container would then mark that resource modified.
        replacement.eSetDeliver(false);
        try {
            if (containment.isMany()) {
                @SuppressWarnings("unchecked")
                InternalEList<EObject> children = (InternalEList<EObject>) container.eGet(containment, false);
                int index = children.basicIndexOf(object);
                if (index >= 0) {
                    children.setUnique(index, replacement);
                }
            } else if (container.eGet(containment, false) == object) {
                container.eSet(containment, replacement);
            }
        } finally {
            container.eSetDeliver(deliver);
            replacement.eSetDeliver(replacementDelivers);
        }
    }

    /**
     * Called after any resource finishes loading (spec §10.5). If it is a partition
     * file that this manager is not already managing — a lazily-resolved proxy target,
     * a cold reload, or a re-access after {@link #releaseModel} — register it so the
     * partition is managed rather than floating unmanaged in the resource set. The
     * model it belongs to is recovered from the persisted {@link PartitionCatalog}.
     */
    private void onPartitionLoaded(Resource resource) {
        String id = partitionIdFromUri(resource.getURI());
        if (id == null || resource.getContents().isEmpty()) {
            return; // not a partition file, or nothing loaded
        }
        structuralLock.lock();
        try {
            DefaultPartition partition = registry.byResource(resource);
            if (partition != null) {
                partition.moveTo(PartitionState.LOADED);
                registry.rekeyRoot(partition); // the reload brought back a new root object
                trackResident(partition); // reloaded after eviction — resident again
                if (store != null) {
                    // We just read the store's current version, so that ETag is now our CAS
                    // baseline (§13.5). Refreshing it on every reload lets a losing writer recover
                    // from a ConflictException by reloading the one contended partition (see
                    // refresh(Partition)), and prevents a spurious conflict when a partition is
                    // evicted and reloaded after another host wrote it.
                    partition.setStoreToken(store.versionToken(resource.getURI()));
                }
            } else {
                String modelId = catalog.modelIdOf(id);
                registerLoaded(id, modelId != null ? modelId : id, resource, resource.getContents().get(0));
            }
            DefaultPartition loaded = registry.byResource(resource);
            if (loaded != null) {
                recordNestedPartitions(resource, loaded);
                admit(loaded, containingPartitionOf(loaded)); // bound resident memory on every load (§7.3)
            }
        } finally {
            structuralLock.unlock();
        }
    }

    /**
     * Evaluate {@code inspection} over this manager's bookkeeping, under the structural lock, for
     * {@link PartitionInvariants}. It must only read: it resolves, loads and changes nothing.
     */
    <T> T inspect(Function<PartitionInvariants.State, T> inspection) {
        return locked(() -> inspection.apply(new PartitionInvariants.State(resourceSet, resolver, registry, catalog,
                referenceIndex, maintenanceCore, eviction, Map.copyOf(containingPartition),
                decidedIds.isEmpty() && !evictionDeferred)));
    }

    /** The fragment-root id if {@code uri} addresses a partition file, else {@code null}. */
    private String partitionIdFromUri(URI uri) {
        return resolver.fragmentRootIdIfPartition(uri);
    }
}
