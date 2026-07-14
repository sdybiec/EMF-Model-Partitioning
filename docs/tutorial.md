# Tessera Tutorial — partition your first model

This walkthrough takes a plain EMF domain model — the canonical **extended-library** (libraries,
branches, writers, books, borrowers, loans) — and puts it on Tessera: partitioned into per-branch
files, queried cold with lazy loading, bounded in memory, and re-partitioned on edit. Everything
uses ordinary EMF calls (`library.getBranches()`, `book.getAuthor()`); the domain code never
mentions a partition.

Every code snippet below is a real method in
[`LibraryTutorial`](../src/main/java/com/humanfactor/emf/partitioning/examples/tutorial/LibraryTutorial.java),
exercised by
[`LibraryTutorialTest`](../src/test/java/com/humanfactor/emf/partitioning/examples/tutorial/LibraryTutorialTest.java),
so this page cannot drift from what the framework actually does.

## 0. The model — generated, typed EMF

The tutorial uses **generated** EMF code: typed interfaces with real getters (`getBranches()`,
`getAuthor()`), an `*Impl` per class, and a factory — the way most EMF projects consume a metamodel.

The metamodel is [`extlibrary.ecore`](../src/main/resources/extlibrary.ecore); the code-generation
settings live next to it in [`extlibrary.genmodel`](../src/main/resources/extlibrary.genmodel). The
generated sources are **checked in** (standard EMF practice) under
[`examples/extlib`](../src/main/java/com/humanfactor/emf/partitioning/examples/extlib). To regenerate
after editing the metamodel:

```bash
mvn -q -Pcodegen compile exec:java
```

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
the manager a monolithic resource. It fragments the model into one file per branch plus a root:

```java
DefaultPartitionManager manager = new DefaultPartitionManager(base);
manager.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
manager.setStrategy(PartitioningStrategy.newBuilder()
        .fragmentOn(ExtlibPackage.eINSTANCE.getLibrary_Branches())
        .build());

Library system = SampleLibrary.build(6, 5);
Resource monolith = manager.resourceSet().createResource(base.appendSegment("library.monolith.xmi"));
monolith.getContents().add(system);

Partition root = manager.partition(monolith);   // 6 branches → root + 6 partition files
```

Each branch is now its own `.xmi` under `partitions/`, and the root file references them by `href`.

## 2. Query cold — partitions load on access

Start cold (only the pinned root resident) and navigate with plain getters. Each boundary crossing
loads exactly one partition — never the whole model:

```java
Library system = (Library) root.root();
Library branch1 = system.getBranches().get(1);          // resolves → loads branch 1's partition
Book book = branch1.getBooks().get(last);               // the featured-author book
Writer author = book.getAuthor();                        // cross-partition → loads branch 0
```

Residency goes **1 → 2 → 3**: the root, then branch 1 on the first touch, then branch 0 when the
cross-partition `author` reference is followed. The navigation is ordinary EMF; the lazy loading is
transparent.

## 3. Bound memory with eviction

Install an LRU budget and pin the root. Visiting every branch keeps the resident set bounded to the
budget instead of growing to the whole model:

```java
DefaultEvictionManager eviction = new DefaultEvictionManager();
eviction.setResidentBudget(2);
eviction.pin(root);                 // the root holds the branch proxies — never evict it
manager.installEviction(eviction);

for (Library branch : system.getBranches()) {
    branch.getName();               // resolve → load; the manager evicts past the budget as it goes
}
// resident stays ~3 (budget + pinned root), not 7
```

Budget can be a partition count (shown) or a byte budget — see the
[configuration guide §1](configuration-guide.md).

## 4. Edit and re-partition incrementally

Edit through the normal EMF API. On `save()`, a new branch materializes as its own partition — only
the changed partitions are written, not the whole model:

```java
Library popup = /* a new branch */;
system.getBranches().add(popup);
manager.hasPendingMaintenance();    // true
manager.save();                     // partitions: 7 → 8, one new file
```

## Where to go next

You now have the core loop: **designate → partition → query lazily → bound memory → edit/maintain.**
The framework goes further; each of these is a short next step from here:

- **Concurrency & multi-host** — many hosts over one store, coordinated by compare-and-set;
  see the [configuration guide §4](configuration-guide.md) and the
  [`workload` harness](../src/main/java/com/humanfactor/emf/partitioning/workload) for a concurrent,
  multi-host driver over this same metamodel.
- **Remote / S3 backend** — the same code over an `s3://` base URI
  ([configuration guide §7](configuration-guide.md)).
- **Adaptive granularity** — split hot partitions / merge cold ones at runtime
  ([configuration guide §2.1](configuration-guide.md)).
- **Observability** — `manager.statistics()` and the tuning report
  ([configuration guide §6](configuration-guide.md)).

Run the whole walkthrough end to end:

```bash
mvn -q compile dependency:build-classpath -Dmdep.outputFile=cp.txt
java -cp "target/classes:$(cat cp.txt)" \
    com.humanfactor.emf.partitioning.examples.tutorial.LibraryTutorial
```
