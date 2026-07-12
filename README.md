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

## Specification

The full design lives in
**[docs/emf-model-partitioning-spec.md](docs/emf-model-partitioning-spec.md)**.

- **§0 — Conceptual Overview** (for stakeholders): the problem, the approach, the hypothesis, and the benefits, in plain language.
- **§1 onward — Implementation Design** (for engineers): boundary designation, migration, notification-driven maintenance, lazy loading and LRU eviction, self-describing proxy URIs, concurrency, pluggable transaction support (plain EMF vs. EMF Transaction), remote/distributed store backends, optional adaptive granularity, and a benchmark plan.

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

## Benchmark

A harness (`benchmark` package, spec §12) compares monolithic XMI against Tessera on a
cold random-access read. The headline metric is resident heap: the monolith must load the
whole model to touch any part of it, so its footprint grows with size; the partitioned
model loads only touched partitions and evicts to a budget, so it stays bounded.

Indicative run (`-Xmx1g`, 4 shelves/branch, 10 books/shelf, 50 reads, eviction budget 4):

| mode | objects | peak heap | files |
|---|--:|--:|--:|
| monolith | 2,251 | 0.57 MB | 1 |
| partitioned | 2,251 | 0.62 MB | 51 |
| monolith | 9,001 | 1.43 MB | 1 |
| partitioned | 9,001 | 0.86 MB | 201 |
| monolith | 36,001 | **5.72 MB** | 1 |
| partitioned | 36,001 | **1.03 MB** | 801 |

Monolith heap grows ~linearly with model size; partitioned heap stays bounded — a ~5.5×
smaller footprint at 36k objects, widening with scale. Run it:

```bash
mvn -q compile dependency:build-classpath -Dmdep.outputFile=cp.txt
java -Xmx1g -cp "target/classes:$(cat cp.txt)" \
  com.humanfactor.emf.partitioning.benchmark.BenchmarkHarness
```

(Lightweight in-process harness — forced GC + used-heap sampling — so treat the numbers as
indicative, not JMH-grade.)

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
- **Every component package now has a working, tested implementation** (8 of 9 interfaces;
  29 tests). The only scaffold-only piece is the EMF Transaction `access` strategy, which
  needs the opt-in `emf-transaction` Maven profile (a p2 dependency not on Maven Central).
- **Verified end-to-end:** partition to files and resolve across a boundary after reload;
  edit a model and see a new partition materialize on save; bound resident partitions and
  transparently reload an evicted one; reject a stale save and run parallel writers;
  compare-and-set writes and an atomic manifest commit; split a hot partition and merge a
  small one at runtime.
