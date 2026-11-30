# Tessera Tutorial — partition your first model

This walkthrough takes a plain EMF domain model — the canonical **extended-library** (libraries,
branches, writers, books, borrowers, loans) — and puts it on Tessera: partitioned into per-branch
files, queried cold with lazy loading, bounded in memory, and re-partitioned on edit. Everything
uses ordinary EMF calls (`library.getBranches()`, `book.getAuthor()`); the domain code never
mentions a partition.

Every code snippet below is taken from a real method in
[`LibraryTutorial`](../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/LibraryTutorial.java),
exercised by
[`LibraryTutorialTest`](../src/test/java/com/humanfactor/emf/partitioning/examples/tutorial/LibraryTutorialTest.java).
The snippets are generated from that code and the docs build checks them against it, so this page
cannot drift from what the framework actually does.

## 0. The model — generated, typed EMF

The tutorial uses **generated** EMF code: typed interfaces with real getters (`getBranches()`,
`getAuthor()`), an `*Impl` per class, and a factory — the way most EMF projects consume a metamodel.

The metamodel is [`extlibrary.ecore`](../src/main/resources/extlibrary.ecore); the code-generation
settings live next to it in [`extlibrary.genmodel`](../src/main/resources/extlibrary.genmodel). The
generated sources are **checked in** (standard EMF practice) under
[`examples/extlib`](../src/main/java/com/humanfactor/emf/partitioning/examples/extlib). To regenerate
after editing the metamodel:

```bash
mvn -q -Pcodegen generate-sources
```

The `codegen` profile runs [ModelForge](https://github.com/sdybiec/ModelForge), the EMF code
generator packaged as a Maven plugin: no Eclipse, and no codegen dependencies in this project. It
merges with JMerge, so `@generated NOT` edits survive regeneration. ModelForge is published to
GitHub Packages, which needs a token even to read; set one up once as described in
[CONTRIBUTING.md](../CONTRIBUTING.md#regenerating-the-tutorial-model). Nothing else in the build
needs it.

> **⚠️ One setting makes a model fragmentable: `containmentProxies`.**
> A generated model is only splittable across resources if its genmodel sets
> `containmentProxies="true"`. Without it, EMF emits *non-resolving* containment lists
> (`EObjectContainmentEList`) that cannot hold a child living in another file — so fragmenting a
> containment would silently detach every child from its parent. With it, EMF emits the
> `.Resolving` variant that supports **cross-document containment**, which is what lets a partition
> live in its own file while its parent keeps a resolvable `href` to it. Tessera **fails fast** if
> you fragment a containment whose list can't do this, naming the feature and pointing at this
> setting. (Dynamic EMF models — loaded from `.ecore` with no codegen — support cross-document
> containment already; this caveat is specific to generated code.)

The sample data is built with the generated factory in
[`SampleLibrary`](../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/SampleLibrary.java):
a system library owning several branch sub-libraries, each with its own catalog, and one book per
branch written by branch 0's "featured author" — a genuine **cross-partition reference** to
navigate later.

## 1. Partition a monolithic model

Register the generated package, designate `Library.branches` as the partition boundary, and hand
the manager a monolithic resource. It fragments the model into one file per branch plus a root.

`base` is the **storage root** — the URI under which the manager reads and writes every file it
manages (the monolith you hand in, and the fragmented partitions beneath it). Here it's a local
directory; Section 5 swaps in an S3 URI without changing anything else:

<!-- snippet: ../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/LibraryTutorial.java#setup,partition -->
```java
URI base = URI.createFileURI(workdir.toString());   // storage root for this model's files
DefaultPartitionManager manager = new DefaultPartitionManager(base);
// Register the generated metamodel so partitions deserialize into typed objects…
manager.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
// …and designate Library.branches as the partition boundary (each branch → its own file).
manager.setStrategy(PartitioningStrategy.newBuilder()
        .fragmentOn(ExtlibPackage.eINSTANCE.getLibrary_Branches())
        .build());

Library system = SampleLibrary.build(branches, booksPerBranch);
Resource monolith = manager.resourceSet().createResource(base.appendSegment("library.monolith.xmi"));
monolith.getContents().add(system);

Partition root = manager.partition(monolith);   // the root file + one partition file per branch
```

Each branch is now its own `.xmi` under `partitions/`, and the root file references them by `href`.

## 2. Query cold — partitions load on access

Start cold (only the root resident) and navigate with plain getters. Each boundary crossing
loads exactly one partition — never the whole model:

<!-- snippet: ../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/LibraryTutorial.java#cold-query -->
```java
Library system = (Library) root.root();
Library branch1 = system.getBranches().get(1);        // resolves → loads branch 1's partition

List<Book> catalog = branch1.getBooks();
Book crossRefBook = catalog.get(catalog.size() - 1);  // the "featured author" book
Writer author = crossRefBook.getAuthor();             // cross-partition → loads branch 0
```

Residency goes **1 → 2 → 3**: the root, then branch 1 on the first touch, then branch 0 when the
cross-partition `author` reference is followed. The navigation is ordinary EMF; the lazy loading is
transparent.

## 3. Bound memory with eviction

Eviction is **opt-in**: the manager installs none by default. Lazy loading (Sections 1–2) and
eviction are independent — without an eviction manager you still load one partition per boundary
crossing, but nothing sheds them again, so resident memory grows monotonically toward the whole
model as you navigate. Installing an eviction manager is what turns "loads on demand" into "loads on
demand *and* sheds the cold ones to stay within a budget."

You create and install it yourself; the tutorial runs it with a budget of 2. Visiting every branch then
keeps the resident set bounded to the budget instead of growing to the whole model. You don't pin the root: a model's root is
**auto-protected while the model is in use** (it's the navigation hub and holds the branch proxies),
so it stays resident on its own:

<!-- snippet: ../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/LibraryTutorial.java#bound-memory -->
```java
DefaultEvictionManager eviction = new DefaultEvictionManager();
eviction.setResidentBudget(budget);
manager.installEviction(eviction);  // the in-use model root is auto-protected — no manual pin

Library system = (Library) root.root();
for (Library branch : system.getBranches()) {
    branch.getName();               // resolve → load; the manager evicts past the budget as it goes
}
// resident stays within the budget (root + a rotating branch), not the whole model
```

Budget can be a partition count (shown) or a byte budget — see the
[configuration guide §1](configuration-guide.md).

## 4. Edit and re-partition incrementally

Edit through the normal EMF API. On `save()`, a new branch materializes as its own partition — only
the changed partitions are written, not the whole model:

<!-- snippet: ../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/LibraryTutorial.java#edit-and-save -->
```java
Library system = (Library) root.root();

Library popup = SampleLibrary.build(1, 2).getBranches().get(0);   // a new branch
popup.setName("Pop-up Branch");
system.getBranches().add(popup);
boolean pendingBeforeSave = manager.hasPendingMaintenance();     // true: the branch awaits a partition

manager.save();   // writes the new branch's partition file; untouched partitions are not rewritten
```

You now have the core loop: **designate → partition → query lazily → bound memory → edit/maintain.**
Run it end to end:

```bash
mvn -q compile dependency:build-classpath -Dmdep.outputFile=cp.txt
java -cp "target/classes:$(cat cp.txt)" \
    com.humanfactor.emf.partitioning.examples.tutorial.LibraryTutorial
```

---

# Part 2 — Advanced

The core loop runs on your laptop's disk. Part 2 takes it the rest of the way: onto a remote object
store, correct under concurrent writers, traversable within a memory budget, observable, re-shapeable
at runtime, and measurable. Each chapter is a tested method in
[`AdvancedLibraryTutorial`](../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/AdvancedLibraryTutorial.java)
(run them all with its `main`), exercised by
[`AdvancedLibraryTutorialTest`](../src/test/java/com/humanfactor/emf/partitioning/examples/tutorial/AdvancedLibraryTutorialTest.java).

## 5. Run over a remote object store (S3)

Partitioning is **backend-agnostic** — the proxy URIs are self-describing, so only the base URI and
one `installStore(...)` change. The domain code is identical to Part 1. An in-memory S3 stands in for
AWS (no credentials); a counting decorator meters the requests.

<!-- snippet: ../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/AdvancedLibraryTutorial.java#s3 -->
```java
CountingS3Api s3 = new CountingS3Api(new InMemoryS3Api("library"));
URI base = URI.createURI("s3://library/catalog");
DefaultPartitionManager manager = new DefaultPartitionManager(base);
manager.installStore(new S3PartitionStore(s3));                 // <-- the only backend wiring
register(manager);   // the package and the strategy, exactly as in Part 1
```

A cold read of one book over S3 costs a handful of requests (one GET per partition loaded, plus a
HEAD to capture the ETag for compare-and-set). Point at real AWS, MinIO, or a test server by changing
the `S3Api` implementation — nothing else moves. See the [configuration guide §7](configuration-guide.md).

## 6. Stay correct under concurrent writers

Two managers sharing one store are two "hosts." Both edit the same partition; saves are guarded by an
**optimistic compare-and-set** on the partition's ETag, so the second save loses and gets a
`ConflictException` instead of silently clobbering the first. Re-read fresh and re-apply:

<!-- snippet: ../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/AdvancedLibraryTutorial.java#concurrency -->
```java
// Two managers over one store = two hosts. Host B attaches the same model by id and gets its
// own object graph — that independent view (systemB) is what races against host A.
Partition rootB = hostB.attachModel(root.id());
Library systemB = (Library) rootB.root();
// Host B reads branch 1 now — this is the version its later save is checked against.
Library branchB = systemB.getBranches().get(1);
branchB.getBooks().get(0).getTitle();

// Host A edits the same book and saves — wins, advancing that partition's ETag.
Library systemA = (Library) root.root();
systemA.getBranches().get(1).getBooks().get(0).setTitle("A-edit");
hostA.save();

// Host B edits its now-stale copy and saves — loses the CAS.
branchB.getBooks().get(0).setTitle("B-edit");
try {
    hostB.save();
} catch (ConflictException conflict) {
    // Refresh just the contended partition from the store, re-apply on the fresh state, save.
    hostB.refresh(hostB.partitionOf(branchB));
    systemB.getBranches().get(1).getBooks().get(0).setTitle("B-edit");
    hostB.save();                                    // now succeeds — no lost update
}
```

> **Note.** `refresh(Partition)` reloads one partition from the store, discarding the failed local
> edit and refreshing its compare-and-set token — so the retry commits without re-attaching the
> whole model. After it returns, re-navigate from a live root to reach the reloaded objects. For
> heavy contention where retries thrash, take a **pessimistic lease** instead
> (`manager.lockPartition(id, ttl, wait)`, [configuration guide §4](configuration-guide.md)).
>
> There is **no silent last-write-wins**: the compare-and-set is always applied, so a stale save
> raises `ConflictException` rather than clobbering the winner. To make *your* write win, either
> retry on conflict (above — you re-apply on fresh state, so nothing is lost) or take a lease up
> front so writers serialize and the race never happens. The `ConcurrencyPolicy` choices are
> `OPTIMISTIC` (shown), `PESSIMISTIC` (locks), and `HYBRID` — none disables conflict detection.

## 7. Traverse the whole model within a memory budget

Whole-model work — reporting, validation, migration — must not load everything at once. Install a
small eviction budget and traverse with ordinary getters; partitions load on access and evict past
the budget, so the resident set stays bounded no matter how large the model:

<!-- snippet: ../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/AdvancedLibraryTutorial.java#traversal -->
```java
int budget = 2;
DefaultEvictionManager eviction = new DefaultEvictionManager();
eviction.setResidentBudget(budget);
manager.installEviction(eviction);  // the in-use model root is auto-protected — no manual pin

Library system = (Library) root.root();
for (Library branch : system.getBranches()) {
    for (Book book : branch.getBooks()) {
        Writer author = book.getAuthor();      // cross-partition, resolves on demand
    }
}
// visits all 40 books (and resolves all 40 cross-partition authors) with peak resident = 2
```

The root stays resident throughout without a pin (it's auto-protected while you're traversing);
`pin`/`unpin` remain for holding a *non-root* hot aggregate, or for keeping an idle model's root warm.

## 8. Observe and tune

`manager.statistics()` returns a **load-safe** snapshot (it forces no loads) — cache-hit ratio,
on-disk bytes, and per-partition rows — and `StatisticsReport` renders it with advisory tuning hints.
This is how you locate the granularity sweet spot in practice:

<!-- snippet: ../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/AdvancedLibraryTutorial.java#observe -->
```java
PartitioningStatistics stats = manager.statistics();              // load-safe: forces no loads
double hitRatio = stats.cacheHitRatio();     // fraction of boundary crossings served without a reload
List<PartitionStat> splitCandidates = stats.largestPartitions(3);  // the largest partitions
String report = StatisticsReport.text(stats);                      // summary + rankings + advice
```

## 9. Split and merge partitions live

Adjust the partitioning at runtime on a live, request-serving model — promote a hot object into its
own partition, or inline a cold one back. Identity and cross-partition references survive both moves
(stable ids + the reverse-reference index):

<!-- snippet: ../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/AdvancedLibraryTutorial.java#split-merge -->
```java
Book hotBook = system.getBranches().get(0).getBooks().get(0);
Writer authorBefore = hotBook.getAuthor();

Partition promoted = manager.promoteToPartition(hotBook);   // SPLIT: +1 partition
manager.save();

manager.inlinePartition(promoted);                          // MERGE: −1 partition
manager.save();

// The book's cross-partition author still resolves to the same live writer after both moves.
boolean consistent = hotBook.getAuthor() == authorBefore && !hotBook.getAuthor().eIsProxy();
```

This is *incremental* repartitioning; changing the global boundary set is a rebuild — next chapter.
See [configuration guide §2.1](configuration-guide.md) for the full runtime-repartitioning story
(including the cross-host caveat).

## 10. Re-partition at a different granularity, and benchmark it

Granularity is the main performance lever, and it's an empirical choice — so measure it. Changing the
boundary set is an offline rebuild (load whole, re-`partition()` with a new strategy). Cutting the
same model two ways and reading `statistics()` shows the trade-off directly:

| granularity | strategy | partitions | avg partition | loads to reach one book |
|---|---|--:|--:|--:|
| **coarse** | `fragmentOn(branches)` | 6 | ~1,280 B | 1 |
| **fine** | `fragmentOn(branches, books)` | 26 | ~550 B | 2 |

Finer partitioning means many more, smaller files and more loads (and, on a request-priced store,
more requests) to reach the same object — the economics behind "prefer larger aggregates." Pick the
granularity your access pattern and backend justify, then confirm it with the numbers.

Run all of Part 2:

```bash
java -cp "target/classes:$(cat cp.txt)" \
    com.humanfactor.emf.partitioning.examples.tutorial.AdvancedLibraryTutorial
```

For a standalone, consumer's-eye version of the core loop in its own project, see
[`samples/project-tracker`](../samples/project-tracker).
