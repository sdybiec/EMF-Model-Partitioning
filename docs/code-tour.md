# A guided tour of the code

This is a **reading path** for a new contributor: the order to read the source in so the internals
make sense, following one full lifecycle rather than package by package. It complements the two
static references — the [package ↔ spec map](../CONTRIBUTING.md#package--spec-map) (what each
package is) and the [specification](emf-model-partitioning-spec.md) (the design) — by walking the
*runtime* path through them. Where a step rests on a non-obvious decision, it links the
[ADR](adr/) that explains why. For the same flows as **sequence diagrams** (who calls whom), read
the [architecture guide](architecture.md) alongside this.

Line numbers are approximate — treat them as "look near here," not exact anchors.

## The hub

Everything is coordinated by **`core/DefaultPartitionManager`**. It owns the `ResourceSet`, the
bookkeeping maps (`partitionsById`, `partitionsByRoot`, `partitionsByResource`), and the lifecycle.
Open it and keep it open; every step below is a method on it or something it calls. A structural
lock (`locked(...)`) guards every method that touches the maps or the shared `ResourceSet` — many
models can share one manager across many threads (§10.5), so this is not optional.

Read the rest in this order.

## 1. Designate boundaries — `strategy/`

Start at `PartitioningStrategy` (+ its `Builder`) and `PartitioningAnnotations`. A strategy answers
one question: *is this containment feature a partition boundary?* Boundaries come from an Ecore
`EAnnotation` (declarative) or the programmatic `fragmentOn(ref)` (both in §4). Nothing here loads
or moves anything — it is pure configuration the migration and maintenance phases consult.

## 2. Initial partitioning — `partition()`

`DefaultPartitionManager.partition(Resource)` (~L299) is the migration walk (§5). Trace it:

1. `materializePartition(root, …)` (~L323) creates the root partition, assigns the fragment-root id,
   and registers it.
2. `fragmentChildren(...)` recurses: a child under a **fragmenting** feature becomes its own
   partition (cross-document containment moves it to a new resource); everything else stays in the
   current one.
3. `saveAll()` writes the files, the empty monolith is dropped, and `enforceMemoryBudget()` bounds
   residency.
4. **Only then** `startMaintenance()` (~L377) attaches the change source — *after* the migration, so
   the migration's own moves are never mistaken for user edits.

Note the duplicate-id fail-fast in `materializePartition`: two fragment roots sharing an id would
map to the same file (see [ADR 0005](adr/0005-self-describing-proxy-uris.md)), so this throws.

## 3. Query cold — lazy loading & proxies — `uri/`, `resolve()`

This is the payoff and the most delicate property. Read `uri/DefaultPartitionUriResolver` /
`PartitionUriProvider` to see the self-describing proxy URI
(`<base>/partitions/<rootId>.xmi#<objectId>` — [ADR 0005](adr/0005-self-describing-proxy-uris.md)),
then `DefaultPartitionManager.resolve(URI)` (~L752) for how a followed proxy loads exactly one file.

Loading a partition through the manager's `ResourceSet` fires the load override (~L1118), which calls
`onPartitionLoaded` (~L1152) — **register-on-load** (§10.5): a partition reloaded by proxy
navigation, cold reload, or `attachModel` re-registers itself under management, recovering its model
from the persisted `core/PartitionCatalog` without walking the tree.

Two decisions govern this subsystem — read both now:
[ADR 0001](adr/0001-adapt-on-resolve-maintenance.md) (observing must not resolve) and
[ADR 0002](adr/0002-maintenance-ignores-framework-churn.md) (loading must not emit deltas).

## 4. Maintenance — `maintenance/`, then `reconcile()`

Now the incremental path (§6). Read in this order:

1. `NotificationDeltaSource` — the `EContentAdapter` that turns EMF `Notification`s into
   `PartitionDelta`s. Note `resolve()` returning `false`, the `suspend`/`resume` counter, and the
   `isLoaded()` guard in `normalize` — all three are [ADR 0002](adr/0002-maintenance-ignores-framework-churn.md).
2. `DefaultMaintenanceCore` — accumulates pending new-roots / removals / reference-updates from the
   delta stream. Strategy-neutral; it never sees `EContentAdapter`.
3. `DefaultPartitionManager.reconcile()` (~L390) — the enforcement phase, run at the commit boundary
   from `save()` (~L807). It drains the pending sets: materialize partitions for new fragment roots,
   delete orphaned ones, and `markInboundReferencesDirty` for reparented objects. Note the guards
   that skip proxies and existing roots — proxy resolution under observation must not look like a new
   root.

## 5. Bound memory — `eviction/`

`DefaultPartitionManager.installEviction` (~L160) wires an `EvictionManager`; `enforceMemoryBudget()`
(~L257) calls it on every load. Read `eviction/DefaultEvictionManager`: `onMemoryPressure` is the LRU
loop, with two composable extension points — `isProtected(Partition)` (protection) and
`sizeOf`/`setSizeEstimator` (budget unit: count or bytes). `FairEvictionManager` and
`WeightedEvictionManager` override only `isProtected`. Eviction is opt-in; without it, residency is
unbounded.

## 6. Persist & commit — `store/`

`PartitionPersistence.saveAll()` persists only dirty, loaded partitions, one write each, then the sidecar shards it
changed, then the deletions, all recorded by `core/SaveJournal`, which commits them with one journal file and then
applies them ([ADR 0018](adr/0018-a-save-commits-through-a-journal.md)). Then read `store/PartitionStore`: with a
store installed, each partition is written conditionally on its token (`openConditionalOutput`).
`LocalFileSystemStore` and `S3PartitionStore` are the two backends; an `s3://` base URI plus `installStore` is the
only change to run over S3. `store/ManifestCommit` stages new versions and flips a single manifest with one CAS ([ADR
0007](adr/0007-manifest-single-cas-commit.md)), but the save does not use it ([what a save
guarantees](partitions.md#3-storage)).

Two invariants to internalize here (both in CONTRIBUTING): **never persist an unloaded partition**
(eviction marks it modified; `saveAll` must skip `!isLoaded()`), and the membership scans this path
runs (`interPartitionTargets`, `referencesAny`) must be **non-resolving**
([ADR 0003](adr/0003-non-resolving-membership-scans.md)).

## 7. Stay correct concurrently — `concurrency/`, `coordination/`

`concurrency/ConcurrencyController` does the optimistic CAS (`verifyAndBump`) and pessimistic locks;
`ConcurrencyPolicy` selects the model. The store-level ETag CAS ([ADR 0007]) and this version stamp
are the two layers of [ADR 0008](adr/0008-optimistic-cas-no-last-write-wins.md) (no silent
last-write-wins). For cross-host pessimism, `coordination/LeaseLockService` provides leases.

## 8. Re-shape at runtime — `granularity/`, and `promoteToPartition` / `inlinePartition`

`DefaultPartitionManager.promoteToPartitions` and `inlinePartitions` (and their one-object forms)
are the manual structural moves (§14), and each is a save before and after the move
([ADR 0012](adr/0012-split-and-merge-save.md)). Read one end to end and watch it **hold its operands resident** and
**suspend the change source** around the move (again [ADR 0002](adr/0002-maintenance-ignores-framework-churn.md)),
then use the persisted `ReverseReferenceIndex` to fix even *unloaded* referrers
([ADR 0004](adr/0004-no-global-crossreference-adapter.md)). `granularity/GranularityController` is
the advisory layer that decides *when* to split/merge.

## 9. Many models, clean teardown — `core` again

Finally, the multi-model story (§10.5): every partition carries its `modelId`, so `releaseModel`
(~L847, memory only) and `deleteModel` (~L883, memory + files) reclaim a model as a unit. When you
add per-partition or per-model state, prune it in `unregister`/`deletePartition` too, or it leaks —
`ModelLifecycleTest`'s churn loop is the guard.

## Where to set a breakpoint

To watch a flow live rather than read it, put a breakpoint at:

- **Migration:** `materializePartition` — see each partition born.
- **Lazy load:** the `load(...)` override (~L1118) → `onPartitionLoaded` — see register-on-load.
- **Maintenance:** `NotificationDeltaSource.normalize` (delta in) and `reconcile` (enforcement out).
- **Eviction:** `DefaultEvictionManager.onMemoryPressure` — watch the LRU loop pick victims.
- **Save:** `PartitionPersistence.saveAll` — the writes a save makes, in order.

Or run the narrated end-to-end walkthrough — `demo/TesseraDemo` — under the debugger; it exercises
the whole lifecycle in one `main`.

## When you change something

Re-read the relevant [ADR](adr/) first, keep the [§6.4 invariants](../CONTRIBUTING.md#design-invariants-to-preserve-64)
true, and follow the [reload-verified test pattern](../CONTRIBUTING.md#testing-conventions). `mvn test`
must stay green in every commit.
