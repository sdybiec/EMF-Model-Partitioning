<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/brand/tessera-logo-dark.svg">
  <img alt="Tessera — Large EMF models, one tile at a time." src="docs/brand/tessera-logo-light.svg" width="440">
</picture>

# Tessera — EMF Model Partitioning

> *Large EMF models, one tile at a time.*

**Tessera** is an EMF/Java framework that makes EMF's XMI file-based persistence
scale by **partitioning** a large monolithic model into many smaller,
independently loaded resources — along the model's containment hierarchy,
transparently to applications. Like tiles in a mosaic, each partition is a
disjoint piece of one complete whole, loaded only when it's touched.

Partitioning breaks a single large EMF resource into disjoint, complete
partitions so that:

- **Big models become usable** — you no longer need the entire model in memory to use any part of it.
- **Edits stay cheap** — a small change re-saves only the affected partition.
- **Memory is bounded** — unused partitions are evicted under a configurable budget.
- **Applications don't change** — partition layout is transparent to ordinary EMF code.

**Documentation:** browse the docs site at
**[sdybiec.github.io/EMF-Model-Partitioning](https://sdybiec.github.io/EMF-Model-Partitioning/)**:
the tutorial, the configuration guide, the architecture and specification, and the
[API reference](https://sdybiec.github.io/EMF-Model-Partitioning/api/) (Javadoc). Every code example
on it is generated from tested code.

## Specification

The full design lives in
**[docs/emf-model-partitioning-spec.md](docs/emf-model-partitioning-spec.md)**.

- **§0 — Conceptual Overview** (for stakeholders): the problem, the approach, the hypothesis, and the benefits, in plain language.
- **§1 onward — Implementation Design** (for engineers): boundary designation, migration, notification-driven maintenance, lazy loading and LRU eviction, self-describing proxy URIs, concurrency, pluggable transaction support (plain EMF vs. EMF Transaction), remote/distributed store backends, optional adaptive granularity, and a benchmark plan.

For **configuring and operating** a deployment — bounding memory, choosing granularity, eviction
policies, running a multi-model server, and what to monitor — see the
**[Configuration & Operations Guide](docs/configuration-guide.md)**.

## Build

Tessera builds with **Maven** (Java 17+):

```bash
mvn compile        # resolve EMF dependencies and compile
mvn test           # run the test suite
mvn package        # build the jar
```

**Module coordinates**

| | |
|---|---|
| Group ID | `com.humanfactor.emf` |
| Artifact ID | `partitioning` |
| Base package | `com.humanfactor.emf.partitioning` |

Core dependencies are Eclipse EMF (`org.eclipse.emf.common`, `.ecore`, `.ecore.xmi`)
from Maven Central. The optional **EMF Transaction** strategy (spec §11) lives behind
the `emf-transaction` Maven profile — EMF Transaction is an Eclipse p2 bundle not
published on Maven Central, so the default build uses the plain-EMF strategy only.

### Releases

Releases from 1.1.0 on are published to **Maven Central**, so a published version
needs only the dependency, with no repository entry and no token:

```xml
<dependency>
  <groupId>com.humanfactor.emf</groupId>
  <artifactId>partitioning</artifactId>
  <version>2.0.0</version>
</dependency>
```

From 2.0.0 the jar is also an **OSGi bundle**, `com.humanfactor.emf.partitioning`, for Eclipse
and Equinox applications. It imports only EMF packages (common, ecore and ecore.xmi, as in
Eclipse 2025-09 or later) and needs Java 17. It exports the framework packages; `internal`,
`examples`, `demo`, `benchmark` and `workload` stay inside the bundle.

**Upgrading to 2.0**: what an application may notice or need to change.

- **Eviction no longer saves changed partitions in the middle of edits made outside an operation.**
  They stay loaded, above budget if need be, until a save or the end of the next operation
  (`write`, `operation()`). Bracket edits that touch many partitions, or save at your own
  transaction boundaries. See
  [ADR 0011](docs/adr/0011-changed-partitions-leave-memory-between-operations.md).
- **Under EMF Transaction, each command, undo and redo is an operation,** when the command stack is
  Tessera's `HistoryCommandStack`. With another command stack, wrap commands in
  `manager.operation()`, or changed partitions stay loaded until a save.
- **One thread at a time per manager, in operations.** Under plain access, `manager.operation()`
  is exclusive: it waits for another thread's operation, and the manager's calls on other threads
  wait for it. To share a manager between threads, run each unit of work in an operation, and
  re-navigate (or hold) objects in each one. Edits from several threads at once, outside
  operations, were promised safe for distinct partitions; they are not, and are no longer
  supported. Under EMF Transaction nothing changes: the editing domain serializes access. See
  [ADR 0013](docs/adr/0013-one-thread-at-a-time.md).
- **A write to an object of an evicted partition throws `StaleObjectException`.** Eviction unloads
  a partition by turning its objects into proxies in place, and a reference your code kept across
  the eviction is a dead copy. In 1.x a write to an attribute or a containment through it changed
  the dead copy and was silently lost; now it throws. Re-navigate from a live object to get the
  reloaded one, or keep the partition loaded with `manager.hold(...)`.
  `manager.setStaleWritePolicy(StaleWritePolicy.IGNORE)` restores the 1.x behaviour. See the
  [configuration guide](docs/configuration-guide.md) on holds.
- **Under EMF Transaction, `refresh()` and `releaseModel()` trim the undo history.** A refreshed
  partition's objects are new ones, and a released one's are gone: the history drops the commands
  that changed them, and every older one, rather than undo them on dead copies.
- **Removed API:** `DirtySaver` and `DefaultEvictionManager.setDirtySaver` (use
  `DefaultEvictionManager.setSaver(BooleanSupplier)`, which the manager sets to its `save()`), and
  `DefaultMaintenanceCore.hasPendingNewRootIn` and `pendingMovesIn`, and `PartitionHolds.relocated` (a proxy
  keeps the URI it was made with: a save writes each `href` where its target is now, and resolution finds it
  there).
- **A split or a merge is a save.** `promoteToPartition` and `inlinePartition` save what is
  unsaved, change the cut, and save again: they return with the model saved, the new partition
  stored or the merged partition's file deleted, and they throw what `save()` throws
  (`ConflictException`, `UncheckedIOException`). A `save()` straight after one, as 1.x needed,
  writes nothing. If the second save fails, the cut is changed in memory and the next `save()`
  completes it; within a save the merged file is deleted last, after everything else is written.
  `promoteToPartitions` and `inlinePartitions` do several at once and write each parent once: use
  them in loops. Both are refused inside an open EMF Transaction write transaction: call them
  after it commits. See [ADR 0012](docs/adr/0012-split-and-merge-save.md).
- **A save can throw `ConflictException` for a partition this session merged.** On a store, if
  another session changed the merged partition's stored copy after this session read it, the save
  (the merge's own, or a later one) reports the conflict and writes nothing, as it does when another session changed a partition
  this session is writing. A partition this session deleted cannot be refreshed: release the model
  (`releaseModel`), attach it again (`attachModel`) and redo the change.
- **`refresh()` and `releaseModel()` undo an unsaved merge,** one whose own save failed. Both drop
  unsaved changes, and such a merge is one of them: `refresh()` of the partition the merge went into brings the
  merged partition back, loaded from its stored copy, and `releaseModel()` keeps that copy and its
  catalog and index entries. Before, the merged content could be lost.
- **`refresh()` undoes an unsaved split too, and may leave the partition changed.** After a split
  whose save failed, `refresh()` of the partition it came out of takes the split's partition out of
  the model again: a
  `Partition` you hold for it is no longer valid. A split or a merge elsewhere in the model is kept,
  and the refreshed partition's references to the objects it moved are pointed at where they are
  now, so the partition can be unsaved (`isDirty()`) right after a refresh. Before, such references
  were saved naming the old partition, and a refreshed split was stored twice.
- **The sidecars are stored as XMI, and a 1.x store migrates one way.** The catalog and the two indexes
  are written as XMI shards of Tessera's stored sidecar model (`<name>-<hh>.sxmi`), with a marker,
  `sidecar-format.properties`, naming the format and the model's version. A store written by 1.x is
  read as it is, and each of its `.properties` shards is rewritten as XMI the first time a save writes
  it, its old file then deleted. Tessera 1.x does not read the XMI shards: once 2.0 has saved to a
  store, open it with 2.0 or later only. Back up a 1.x store before 2.0 first saves to it. See
  [ADR 0017](docs/adr/0017-sidecars-as-sharded-emf-resources.md).
- **The sidecars' memory is bounded, at 16 MiB by default.** As an operation closes, if the sidecars
  hold more, Tessera drops what it can read again: the indexes' whole maps, then the least recently
  used shards with none of the session's unsaved changes. A session no longer keeps every sidecar
  shard it has read; one read again sees other sessions' writes since. Set
  `manager.setSidecarMemoryBudget(Long.MAX_VALUE)` to keep everything, as 1.x did
  ([configuration guide, §1.9](docs/configuration-guide.md)).

Every release is also on GitHub Packages, which needs a token with `read:packages`
even to read. [RELEASING.md](RELEASING.md) covers cutting a release: the
[release workflow](.github/workflows/release.yml) publishes a tag to GitHub Packages
and creates the GitHub Release, and the
[Central workflow](.github/workflows/central.yml) publishes it to Maven Central.

## Tutorial

New here? The [**developer tutorial**](docs/tutorial.md) partitions your first model step by
step — against a **generated**, typed extended-library model (real getters like
`library.getBranches()`, `book.getAuthor()`) — covering the core loop: designate boundaries →
partition → query cold with lazy loading → bound memory → edit and re-partition. Each snippet is a
real, tested method in the `examples.tutorial` package, and the metamodel is generated from
`extlibrary.ecore` (regenerate with `mvn -Pcodegen generate-sources`, which runs the
[ModelForge](https://github.com/sdybiec/ModelForge) EMF code generator). It also documents the one
genmodel setting (`containmentProxies="true"`) that makes a generated model fragmentable. **Part 2**
goes advanced: running over an S3 object store, optimistic concurrency with conflict/retry,
bounded whole-model traversal, observability/tuning, live partition split & merge, and re-partitioning
at a different granularity with a measured trade-off.

For the **consumer's-eye view** — a separate project with its own metamodel that pulls Tessera in as
an ordinary Maven dependency — see [`samples/project-tracker`](samples/project-tracker) (install the
framework with `mvn install` first, then `mvn -q package` in the sample). It's a minimal, copyable
starting point for your own project.

## Demo

A runnable, narrated end-to-end demo (`demo` package) partitions a sample Library, queries
it cold (loading partitions lazily and following a cross-partition reference), bounds
memory with LRU eviction, and re-partitions after an edit:

```bash
mvn -q compile dependency:build-classpath -Dmdep.outputFile=cp.txt
java -cp "target/classes:$(cat cp.txt)" com.humanfactor.emf.partitioning.demo.TesseraDemo
```

```
=== 2. Query cold - partitions load on access ===
  Resident partitions after cold start: 1 (only the root).
  Touched 'Branch-0' -> resident now: 2.
  Followed a cross-partition reference: 'Book-0.0.0' -> 'Book-4.0.0' (resident: 3).
=== 3. Bound memory with LRU eviction ===
  Visited all 5 branches with budget 2 -> resident: 2 (bounded, not 6).
```

## Benchmark

A harness (`benchmark` package, spec §12) compares monolithic XMI against Tessera on a
cold random-access read. The headline metric is resident heap: the monolith must load the
whole model to touch any part of it, so its footprint grows with size; the partitioned
model loads only touched partitions and evicts to a budget, so it stays bounded.

Monolith heap grows ~linearly with model size; partitioned heap stays bounded by the
eviction budget — a ~5.5× smaller footprint at 36k objects, widening with scale:

| mode | objects | peak heap |
|---|--:|--:|
| monolith | 2,251 → 9,001 → 36,001 | 0.57 → 1.43 → **5.72 MB** |
| partitioned (coarse) | 2,251 → 9,001 → 36,001 | 0.62 → 0.87 → **1.03 MB** |

**Granularity sweep** (§12.4) — the harness also fragments at three levels (coarse = branch
per partition, medium = shelf, fine = book). At 36,001 objects:

| granularity | peak heap | persist ms | read ms | files |
|---|--:|--:|--:|--:|
| monolith | 5.71 MB | 15 | 49 | 1 |
| coarse | 1.03 MB | 536 | 35 | 801 |
| medium | 1.00 MB | 1,616 | 105 | 4,001 |
| fine | 1.13 MB | 5,768 | 241 | 36,001 |

All granularities bound heap to ~1 MB, but persist and read cost climb sharply as fragments
shrink — per-file overhead dominates. **Coarse (larger aggregates) is the sweet spot:**
bounded memory *and* lowest overhead, confirming the spec's core hypothesis that operations
scale better when resources map to larger domain aggregates.

**Plain vs. EMF Transaction** (§12.4) — the same manager run under both access strategies
(`mvn -Pemf-transaction`, `TransactionComparisonHarness`), 9,001 objects, 25 edits:

| strategy | migrate ms | edit+save ms |
|---|--:|--:|
| plain | 72 | 40 |
| transaction | 84 | 45 |

The EMF Transaction path costs ~10–20% more — the tax for wrapping each edit in an atomic,
rollback-able, batched transaction — confirming that the plain path carries no transaction
overhead (§11.4). Run it:

```bash
mvn -q compile dependency:build-classpath -Dmdep.outputFile=cp.txt
java -Xmx1g -cp "target/classes:$(cat cp.txt)" \
  com.humanfactor.emf.partitioning.benchmark.BenchmarkHarness

# plain vs. EMF Transaction (needs the profile)
mvn -q -Pemf-transaction compile dependency:build-classpath -Dmdep.outputFile=cp-tx.txt
java -cp "target/classes:$(cat cp-tx.txt)" \
  com.humanfactor.emf.partitioning.benchmark.TransactionComparisonHarness
```

(Lightweight in-process harness — forced GC + used-heap sampling — so treat the numbers as
indicative, not JMH-grade.)

## Experiments

A series of focused experiments (in the `benchmark` package, each a runnable `*Harness`
main with a smoke test) answers specific questions.

> **Being replaced by the experiment runner.** `BenchmarkHarness`, `ColdStartHarness`,
> `EvictionBudgetHarness`, `SmallUpdateHarness` and `ReferenceCostHarness` are deprecated. Their
> experiments now run through the [experiment runner](docs/research/README.md), which measures the
> monolith, a hand-split plain-EMF baseline and Tessera in forked JVMs, several forks per cell, at
> 10⁴–10⁶ objects ([experiment plan](docs/research/experiment-plan.md), workstream 3). The numbers
> on this page still come from the old harnesses; they will be replaced from the runner's full
> results once those exist.

**#4 — Small-update save cost** (edit one object + save; µs). A monolith re-serializes the
whole document; a partitioned model re-saves only the one dirty partition:

| objects | monolith | partitioned |
|--:|--:|--:|
| 2,251 | 2,875 | 822 |
| 9,001 | 10,994 | 1,101 |
| 36,001 | 12,662 | **1,080** |

Partitioned small-update stays **flat (~1 ms)** while the monolith grows with model size
(~12× faster at 36k) — the transactional-update win (§1.1).

**#5 — Cold-start to first access** (open a saved model, touch one object). A monolith loads
the whole document; a partitioned model loads only the root + one partition:

| objects | monolith heap | partitioned heap |
|--:|--:|--:|
| 2,251 | 0.56 MB | 0.04 MB |
| 9,001 | 1.43 MB | 0.09 MB |
| 36,001 | 5.72 MB | **0.30 MB** |

~19× less resident heap at 36k, and faster to first access — the partial-load win (§1.1).

**#3 — Soak / leak** (2000 add-branch → save → remove-branch → save cycles). Partition count
returns to baseline (6 → 6) and resident heap stays flat (5.36 → 5.57 MB across 2000 cycles):
no leak in the partition maps, change adapter, or reverse-reference index.

**#6 — Eviction budget vs. I/O** (64 partitions, 400 random reads). More resident budget buys
faster reads (fewer reloads); the steepest gains are at low budgets, then diminishing returns:

| budget (resident) | read ms |
|--:|--:|
| 1 | 593 |
| 2 | 297 |
| 4 | 213 |
| 16 | 137 |
| 64 (all) | 26 |

**#7 — Concurrency** (parallel writers on distinct partitions, 4 cores). Per-partition locks
let writers proceed without contention; throughput scales with threads up to the core count:
~12M ops/s (1 thread) → ~29M (2) → ~37M (4), then plateaus at 8 (oversubscription). Confirms
§10.1's parallel-writer property.

**#8 — Cross-partition reference cost.** An intra-partition navigation is ~**48 ns/hop**;
following a reference across a **cold** partition boundary is ~**2,700 µs/resolve** — the cost
is the target-partition load. Boundary crossings are ~10⁴–10⁵× a pointer hop, so keeping
co-accessed objects in the same partition (larger aggregates) matters.

**#9 — Fleet-scale capacity** (many models in one store, §10.5). A server persists a large
fleet of partitioned models but touches only a working set. Resident partitions track the
**working set, not the fleet** (each touched model loads its root + the one branch touched):

| fleet | total files | working set | resident | footprint |
|--:|--:|--:|--:|--:|
| 200 | 1,800 | 20 | 40 | 0.35 MB |
| 800 | 7,200 | 80 | 160 | 0.57 MB |
| 2,000 | 18,000 | 200 | 400 | 1.43 MB |

Resident stays `2 × working set` as the fleet grows 10× — memory is bounded by what's actively
in use (~140k active models/GiB here), so one server backs a large fleet.

**#10 — Object-store request cost** (§13.5-5). On a request-priced store, finer partitions cost
more to build and traverse. The same model, metered over an in-memory S3:

| granularity | partitions | build PUTs | traverse GETs | $ / 1k cold traversals |
|--|--:|--:|--:|--:|
| branch | 21 | 23 | 22 | 0.018 |
| branch + shelf | 121 | 123 | 122 | 0.098 |

~6× the partitions ⇒ ~5.5× the requests and cost — the economics behind "coarser aggregates"
(§13.5-1). (Each cold load is one GET plus one HEAD — the ETag-token capture for cross-host CAS.)

```bash
java -cp "target/classes:$(cat cp.txt)" com.humanfactor.emf.partitioning.benchmark.SmallUpdateHarness
java -Xmx1g   -cp "target/classes:$(cat cp.txt)" com.humanfactor.emf.partitioning.benchmark.ColdStartHarness
java -Xmx256m -cp "target/classes:$(cat cp.txt)" com.humanfactor.emf.partitioning.benchmark.SoakHarness
java -Xmx1g   -cp "target/classes:$(cat cp.txt)" com.humanfactor.emf.partitioning.benchmark.EvictionBudgetHarness
java -cp "target/classes:$(cat cp.txt)" com.humanfactor.emf.partitioning.benchmark.ConcurrencyHarness
java -cp "target/classes:$(cat cp.txt)" com.humanfactor.emf.partitioning.benchmark.ReferenceCostHarness
java -Xmx1g   -cp "target/classes:$(cat cp.txt)" com.humanfactor.emf.partitioning.benchmark.FleetScaleHarness
java -cp "target/classes:$(cat cp.txt)" com.humanfactor.emf.partitioning.benchmark.RequestCostHarness
```

## Statistics & tuning

Developers and administrators tuning the partitioning scheme need to see where the cost is.
`DefaultPartitionManager.statistics()` returns a **load-safe** snapshot (`observability`
package, §12): it reads on-disk file sizes, current residency, and in-memory counters —
it never forces a partition to load, so it is safe to call on a cold model or in a hot loop.

The snapshot (`PartitioningStatistics`) carries global counters — partition/resident counts,
total on-disk bytes, resolve **cache-hit ratio** (the key tuning number: fraction of boundary
crossings served without a reload), saves, and partition lifecycle — plus per-partition rows
(`PartitionStat`: size, resident/dirty/version, access count). `StatisticsReport` renders it
as text or HTML and derives **advisory tuning hints** (recommendations only — the administrator
or the `granularity` controller decides whether to act): a low hit ratio suggests a larger
eviction budget or coarser partitions; an over-large *hot* partition is a split candidate (§14);
a cluster of tiny, un-accessed partitions are merge candidates.

<!-- snippet: src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/AdvancedLibraryTutorial.java#observe -->
```java
PartitioningStatistics stats = manager.statistics();              // load-safe: forces no loads
double hitRatio = stats.cacheHitRatio();     // fraction of boundary crossings served without a reload
List<PartitionStat> splitCandidates = stats.largestPartitions(3);  // the largest partitions
String report = StatisticsReport.text(stats);                      // summary + rankings + advice
```

## Status

Early implementation against the [specification](docs/emf-model-partitioning-spec.md)
(see the [§16 plan](docs/emf-model-partitioning-spec.md#16-implementation-steps-plan)):

- **All 9 component packages scaffolded** as interfaces with pseudo-code contracts.
- **Implemented + tested:** `strategy` (boundary designation, §4), `uri` (self-describing
  proxy URIs, §9), `core` (the migration walk + file-backed partitioning, §5), and the
  plain-EMF `maintenance`/`access` path (§6, §11) — an `EContentAdapter` change source
  feeding a `MaintenanceCore` so edits re-partition incrementally at save — `eviction`
  (§7.3): LRU unloading to a resident budget with a configurable dirty policy — and
  `concurrency` (§10): per-partition read/write locks and optimistic version stamps, so
  `save()` persists only dirty partitions and bumps their version — `store` (§13): a
  local-filesystem backend with content-hash CAS tokens plus an all-or-nothing manifest
  commit for atomic multi-partition writes — and `granularity` (§14): an off-by-default,
  cohesion-gated controller that splits a hot partition or merges a small one at runtime.
  Runtime repartitioning is **incremental and live** (one partition at a time, on a
  request-serving model, identity- and reference-preserving via stable ids + the reverse
  index) — *not* a live wholesale re-fragmentation, which stays an offline rebuild. See the
  [configuration guide §2.1](docs/configuration-guide.md) and [spec §14.8](docs/emf-model-partitioning-spec.md#148-implementation-status--live-model-semantics).
- **All 9 component interfaces now have implementations** (225 tests default; 233 with the
  transaction profile), plus a load-safe `observability` statistics/advisory-report slice (§12).
- **Developer tutorial + generated-model support** (`examples` package, [tutorial](docs/tutorial.md)):
  a doc-tested, step-by-step walkthrough of the core loop against a **generated** typed
  extended-library model (generated from `extlibrary.ecore` via a checked-in genmodel; regenerate
  with the `codegen` profile). Fragmenting a *generated* model requires cross-document containment
  (`containmentProxies="true"` in the genmodel); the manager now **fails fast**, naming the feature
  and the fix, if a fragmenting containment can't hold a cross-partition child — instead of silently
  dropping the parent→child link. Dynamic models were already fine.
- **Cross-host coordination** (§13.5-2): a `coordination` package adds TTL-bounded **lease locks**
  for pessimistic locking when optimistic retries aren't enough — an in-memory service and an
  `ObjectStoreLeaseLockService` that builds the lock on S3 itself via conditional PUT (no separate
  etcd/ZooKeeper). `manager.lockPartition(id, ttl, wait)` brackets an exclusive edit. Eviction's
  `SAVE_THEN_EVICT` is now also conditional, so it can't clobber a concurrent write.
- **S3 object-store backend** (§13.7): `S3PartitionStore` + `S3ManifestCommit` give one object
  per partition, ETag-as-version-stamp CAS, and an atomic `If-Match` manifest commit. The S3
  client is **dependency-free** — JDK HTTP + SigV4 (`HttpS3Api`, validated against AWS's test
  vector) — so it talks to AWS S3, MinIO, or a test server like ladon-s3-server with no AWS SDK.
  `PartitionStoreUriHandler` + `manager.installStore(store)` wire it into the manager, so with an
  `s3://` base URI **the manager partitions to and lazily loads from S3** — partitions *and* the
  reverse-reference/catalog sidecars — so a fresh manager re-attaches models and resolves across
  partitions entirely from S3. Saves use an **`If-Match` ETag CAS**, so two managers on different
  hosts editing the same partition can't lose an update (the loser gets a `ConflictException`).
  The loser recovers with `manager.refresh(partition)` — reload just the contended partition,
  re-apply, and save again, no whole-model re-attach (a reload also refreshes the CAS token, so an
  evicted-then-reloaded partition won't spuriously conflict). Verified with an in-memory S3, an
  embedded S3 server over real sockets, end-to-end manager round-trips, a cross-host conflict test,
  a refresh-and-retry recovery test, and an env-gated integration test.
- **Automatic memory bounding** (§7.3): `installEviction` wires the eviction manager into the
  manager's load path, so resident memory is capped on every load with no manual calls — with a
  byte-budget (`EvictionEstimators.heapBytes`), a low-water mark for hysteresis, and any fair or
  weighted policy. An **in-use model's root is protected automatically** (the navigation hub, so
  evicting it under a live traversal thrashes) — no manual pin needed; scoped to in-use models, so
  idle roots stay evictable and resident memory still tracks the working set, not the fleet
  (`setProtectRoots(false)` opts out). See the [configuration guide](docs/configuration-guide.md).
- **Robust as a multi-model server** (many domain models in one `ResourceSet`, §10.5): a
  `multitenant` suite proves blast-radius isolation (one model's save/edit/on-disk fault never
  touches another), namespace separation (distinct files; a colliding fragment-root id is
  rejected fail-fast, not silently overwritten), manager thread-safety — many request threads
  share one manager by running each unit of work in `manager.operation()`, which is exclusive:
  one thread's operation at a time ([ADR 0013](docs/adr/0013-one-thread-at-a-time.md)) — **eviction
  fairness** (`FairEvictionManager` gives each model a resident floor; `WeightedEvictionManager`
  divides the budget by a per-model weight; both compose with a partition-count or byte budget,
  §7.3), **leak-free lifecycle**
  (`releaseModel` sheds an idle model from memory keeping its files, `deleteModel` removes one
  permanently, both reclaiming every per-model structure so 200 add/use/remove cycles return to
  a flat baseline), **metamodel heterogeneity** (different domain metamodels partitioned side by
  side, each fragmenting on its own boundary), and **fleet-scale capacity** (resident memory
  tracks the working set, not the fleet — experiment #9).
- **Re-attach & concurrent edits.** A released or cold-reloaded model comes back under full
  management the moment it is touched: a persisted `partitionId → modelId` catalog re-registers
  each partition as it loads (register-on-load), `attachModel` revives a model lazily, and
  `deleteModel` cleans even never-loaded partitions via the catalog. **Observing is lazy**: the
  plain maintenance change source adapts *on resolve*, so `attachModel` loads only the root and each
  partition is adapted as it is navigated — re-attaching to observe edits never force-loads the whole
  model. Edits from many threads, each in an operation, are all reconciled at save without loss. The manager is **strategy-agnostic**: the same `DefaultPartitionManager`
  runs under the plain strategy (default) or the EMF Transaction strategy — `mvn -Pemf-transaction
  test` partitions, edits through a write transaction, and re-partitions from batched commit
  deltas, against EMF Transaction 1.10 vendored in `lib/repo`. The default build uses the plain
  strategy and never touches the profile.
- **Realistic data + workload harness** (`workload` package, §12): the canonical EMF
  **extended-library** metamodel — libraries, branches, writers, books, borrowers, loans — is
  shipped as `extlibrary.ecore` and loaded dynamically (no codegen). A **seeded** generator
  synthesizes a model at any scale with power-law access skew and tunable cross-partition
  reference locality (`LibraryDataGenerator`, deterministic for a given seed). A concurrent,
  multi-host `WorkloadDriver` drives a weighted realistic op-mix (point-read, browse, cross-partition
  traverse, query, checkout, return, re-catalog) and reports per-operation **latency percentiles**,
  throughput, and cross-host conflicts; a single manager is a single-threaded-access resource
  (like a DB connection), so threads serialize per host and **parallelism comes from adding hosts**,
  each coordinating through the store's CAS. A `LibraryVerifier` oracle then walks every branch to
  prove no dangling cross-partition references and consistent `author ↔ books` opposites survived
  the run. `WorkloadHarness` ties it together end-to-end on both the local filesystem (single host)
  and an S3 store (multi-host), and is a runnable `main` for larger scales.
- **Stable ids + a persisted reverse-reference index** keep cross-partition references valid
  when an object is re-homed by a split/merge — even fixing referrers in *unloaded*
  partitions, without loading the rest of the model.
- **Verified end-to-end:** partition to files and resolve across a boundary after reload;
  edit a model and see a new partition materialize on save; bound resident partitions and
  transparently reload an evicted one; reject a stale save and run parallel writers;
  compare-and-set writes and an atomic manifest commit; split a hot partition and merge a
  small one at runtime; re-homing or reparenting a referenced object across partitions keeps
  cross-partition references resolvable after reload, and removing a fragment root deletes
  its partition.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) — it maps each package to its spec section, documents
the build/test/demo/benchmark commands, and lists the design invariants to preserve. To understand
the internals, start with the [guided code tour](docs/code-tour.md) and the
[architecture guide](docs/architecture.md) (sequence diagrams of the core runtime flows), with
[how Tessera manages partitions](docs/partitions.md) (its records, lifecycle, files and rules), and read
the [Architecture Decision Records](docs/adr/) for *why* the design is the way it is.

Cutting a release: [RELEASING.md](RELEASING.md). It is two commands —
`mvn -Pbump -Dnewversion=X.Y.Z validate` then `java tools/VersionGate.java --tag vX.Y.Z` — and
they are the same two that release this project's sibling libraries.

## License

Tessera is licensed under the **[Eclipse Public License 2.0](LICENSE)** (EPL-2.0) — the same
license as Eclipse EMF, which it builds on. See [`LICENSE`](LICENSE) for the full text; the
SPDX identifier is `EPL-2.0`.
