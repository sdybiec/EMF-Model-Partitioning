<!-- SPDX-License-Identifier: EPL-2.0 -->

# Proposal: Tessera Workbench, tools to analyse a model's partitioning

**Status:** draft, for decision. Phase 1 is built (section 6); its user guide is [Tessera Workbench](../workbench.md).

**The decision asked for:** whether to build a workbench of analysis tools for Tessera's users, in the shape and
order below, and the open questions in section 7.

**Recommendation:** an analysis engine with no user interface, inside Tessera's repository, driven first by a
command line that writes text and HTML reports; then a trace recorder and a replay bench built on the research
runner; then an advisor; an Eclipse view last, over the same engine. Tessera itself gains one read-only inspection
API and richer run-time metrics, which the engine and any other tool use.

## 1. Why

Granularity, where a model is cut into partitions, is the main performance lever Tessera offers, and the
[experiments](whitepaper.md) show it is an empirical choice: the best size depends on the model, the workload, the
store and the JVM. At 10⁶ objects, Tessera's p95 read latency was 13.7 ms with partitions of 89 objects, 16.3 ms
with 10 and 24.1 ms with 1,000, and its overhead against a hand-written split ran from 1.1× to 7.9× with partition
size. Today an adopter has three aids: `statistics()` and its
advisory `StatisticsReport`, an adaptive granularity controller that is off by default, and research harnesses that
run only on the study's library model. None answers the adopter's question, *how should I partition my model, for
my workload?*, and none shows what is in a store without opening it for editing.

## 2. Scope

**In scope:**

- **Inspecting a store**, read-only: its partitions and their sizes, its models, its sidecars and their shards, and
  whether they agree.
- **Profiling a model's structure:** for each containment reference that could be a partition boundary, how many
  partitions it would make, how large, and how many references would cross between them.
- **Observing a running application:** what Tessera's loads, lookups and evictions cost, as metrics.
- **Recording a workload and replaying it** against candidate partitionings, measured as the study measured them.
- **Advising:** a recommended partitioning and budget, the trade-offs between candidates, and what a change would
  cost to migrate to.
- **Checking a store's integrity:** Tessera's invariants and the sidecars' validity.

**Out of scope:** editing models; a modelling IDE; changing a store (migration is advised, not done, until a later
phase decides otherwise); monitoring dashboards, for which the metrics are exported to tools that exist.

## 3. Who uses it, and for what

| User | Question | Tool |
|---|---|---|
| Developer adopting Tessera | Which references should be partition boundaries? | Structure profiler |
| Developer tuning | Which candidate partitioning is fastest for my workload, and at what memory? | Recorder and replay bench |
| Operator | What is in this store, and is it healthy? | Store inspector, integrity check |
| Operator | Is the sidecar budget right? Why are reads slow? | Run-time metrics, advisor |
| Maintainer | Did a release change a store's layout or cost? | Inspector reports compared over time |

## 4. Architecture

```text
  command line      HTML / text reports      (later) Eclipse views, JMX console
        \                  |                      /
         +--------- analysis engine (workbench) -+
         |   inspector  profiler  bench  advisor  simulator
         |
  Tessera's inspection API (read-only)   Tessera's run-time metrics   research runner (forks, statistics)
```

- **The engine** is plain Java with no user-interface dependency. Each tool is a class that takes an input (a store,
  a model, a trace) and returns a result record; reports render results; front ends only parse arguments and call
  the engine. So the same analysis serves the command line, CI, a notebook and, later, an IDE.
- **Where it lives.** Phase 1 is a package, `com.humanfactor.emf.partitioning.workbench`, in Tessera's artifact, as
  `observability` and `granularity` are: it needs no dependency Tessera does not have. When a phase brings one (an
  Eclipse target platform, a charting library), the workbench moves to a module of its own.
- **Through an API, not internals.** The engine reads a store only through the inspection API (section 5), never
  through Tessera's package-private classes, so a change to Tessera's internals changes one API's implementation,
  not the tools.
- **Scale.** The engine analyses models larger than its own heap. The inspector reads sidecars and file sizes and
  loads no partition. The profiler works on a model that fits in memory in phase 1; a later version walks a stored
  model with Tessera's evicting walk.

## 5. What it needs from Tessera

### 5.1 A read-only inspection API

`com.humanfactor.emf.partitioning.core.StoreInspection` (new, public):

```java
StoreInspection.Report report = StoreInspection.inspect(URI base);           // a store on the file system
StoreInspection.Report report = StoreInspection.inspect(URIConverter c, URI base);  // any store EMF can read
```

`Report` is a snapshot of records:

- `format`: the sidecars' format, from the store's marker (`xmi`, `properties`, or none);
- `partitions`: for each partition file, its ID, file size, model (from the catalog), the number of objects it holds
  (from the location index) and the number of objects in other partitions it refers to (from the reverse-reference
  index);
- `models`: for each model, its partitions and their total size;
- `sidecars`: for each sidecar, its shard files, their total size and its entries;
- `findings`: disagreements, each a line: a partition file with no catalog entry, a catalog entry with no file, a
  location entry for a partition that is not stored.

**It never writes.** It opens no manager, takes no lock, writes no marker and migrates no shard, so it is safe on a
store a running application is using; what it reports is that moment's files, which a concurrent save may change.
It loads no partition.

### 5.2 Richer run-time metrics

`PartitioningStatistics` gains the quantities the study found decide granularity, all counters or timers kept
without loading anything:

- loads, and the time they take, split into reading the partition and the sidecar lookups a load makes;
- boundary crossings (proxy resolutions), and how many found their partition already loaded (the hit ratio it
  already reports);
- objects loaded, against objects a load's caller then touched, where cheap to know;
- sidecar shard reads, hits and the memory held (`sidecarMemoryHeld()` today).

They are exported as Java Management Extensions (JMX) beans, so an operator's monitoring reads them without a
dependency in Tessera. Phase 1 does not include them; phase 2 needs them.

### 5.3 Later

A trace hook (phase 2): a listener on the access strategy that records which objects an operation touched, by ID,
without holding them. A read-only walk over a stored model (phase 3), for profiling models larger than the heap.

## 6. Phases

**Phase 1: inspect and profile** (built; see [Tessera Workbench](../workbench.md)).

- The inspection API (5.1), with tests on stores of each format and on a store with disagreements.
- `StructureProfiler`: given a model in memory and candidate fragmenting references, for each candidate set the
  number of partitions, the distribution of their sizes (objects), and the share of cross-references that would
  cross a partition boundary; flags partitions that are too fine or too coarse against the study's guidance.
- Reports: text and a self-contained HTML page.
- A command line: `inspect <store>` and `profile <model> <metamodel> --fragment Class.reference ...`.
- Done when: both commands run on the library sample and on a store written by each format, with tests, and a docs
  page tells a user how to run them.

**Phase 2: measure.** The run-time metrics (5.2) and their JMX beans; a trace recorder; a replay bench that
partitions a model each candidate way into its own store and replays a trace in forked JVMs with warm-up, built on
the research runner, reporting p50 and p95 latency, heap, save time and bytes, with confidence intervals. Done when
the bench reproduces the study's partition-size result on the library model.

**Phase 3: advise.** An advisor that turns profile, metrics and bench results into a recommendation, with the
trade-offs between candidates and the migration's cost; a what-if simulator calibrated by the bench; integrity
checks (invariants and sidecar validation) as a command.

**Phase 4: in the IDE.** Eclipse views over the engine: a store explorer, the profile beside the `.ecore`, and the
bench's results as charts.

## 7. Open questions

1. **Where the workbench lives after phase 1:** a module of this repository, or a repository of its own.
2. **Versioning:** released with Tessera, or on its own schedule against the inspection API.
3. **Whether it may change a store** in a later phase (repartitioning, migration), and under what safeguards.
4. **Which Eclipse release** phase 4 targets.

## 8. Risks

- **Scope.** A workbench invites becoming an IDE. The scope above is the guard: analyse and advise on partitioning.
- **Misleading measurements.** A bench run on a laptop advises poorly for production on an object store. Reports say
  where they were measured, and the bench is meant to run where production runs.
- **Drift from Tessera's internals.** The inspection API is the boundary; its tests run with Tessera's.
- **Reading a store in use.** The inspector's report is a moment's view and may show a save half done; it says so,
  and re-reading is the remedy.
