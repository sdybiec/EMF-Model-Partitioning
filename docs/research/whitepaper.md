<!-- SPDX-License-Identifier: EPL-2.0 -->

# Tessera: working-set-bounded EMF models by partitioning (whitepaper draft)

**Status:** a draft. Sections 3 and 4 were drafted first, from the [experiment plan](experiment-plan.md), which stays
the authoritative, pre-registered record; where this text and the plan differ, the plan holds and the difference is a
mistake here. Section 5 interprets the results and states theories that the runs suggest but did not test; each comes
with the test that would confirm or break it. Related work (section 6) has its references; how each system compares
on memory and adoption cost is stated from its publications, not measured here. The hand-split
comparisons are provisional until the baseline's external review ([open question
4](experiment-plan.md#open-questions)).

## Abstract

An EMF model loaded from one XMI resource costs memory, load time and save time in proportion to its whole size,
whatever an application touches. Tessera splits a model into many resources along its containment hierarchy, loads
them as they are navigated, evicts them under a budget, and keeps references between them valid as objects move. We
tested, in a pre-registered study, whether its costs then track the working set rather than the model's size, against
two baselines: the whole model in one resource, and the same split written by hand in plain EMF. At 10⁶ objects,
partitioning cut retained heap from 320 MiB to 8.5 MiB (hand-split) and 11.1 MiB (Tessera), the minimum heap from
490 MiB to at most 32 MiB, and the time to save one change from 1.6 s to 1.3 ms and 9.2 ms. Memory did not grow with
the model's objects, but did grow with its partitions, so the strict hypothesis fails as predicted; save time tracked
the partitions changed, while bytes written did not; partitions of 100 to 1,000 objects beat finer ones (Tessera
read fastest at 89 objects a partition and persisted fastest at 1,000). Against the hand-split, Tessera cost 1.1× to
7.9× as much, most at fine partitions and in saves. These pre-registered results are release 2.0.1's. Exploratory
follow-ups on later code traced Tessera's overhead to lookups in its sidecar indexes, whose cost grows with the model,
and found three ways memory escaped the budget, each fixed in release 2.2.0. From these we derive a cost model and six
testable theories about where a partitioning layer's costs come from.

## 1. Introduction

The Eclipse Modeling Framework (EMF) is the common runtime for models in model-driven engineering. Its default
persistence holds a model in one resource, usually one XMI file, loaded and saved whole. For the models of large
systems (millions of objects) that is the limit: the whole model must fit in the heap, opening it costs seconds, and
saving one change rewrites everything.

EMF itself allows a model to span many resources, through *cross-document containment* and proxies resolved on
demand. Using that by hand is possible for a fixed model shape, and is what many projects do. It stops being enough
when the model changes shape: objects move between files, new parts need files of their own, references into files
that are not loaded must stay correct, several sessions edit the same store, and a crash must not leave a store
half-written.

Tessera is a library that does this partitioning for an application. This paper asks two questions of it:

1. **Does partitioning make an EMF model's costs track the working set**, the part of the model an application
   touches, rather than the model's total size?
2. **What does Tessera add on top of partitioning by hand**, and where does that cost come from?

The contributions are:

- a pre-registered study design that separates the effect of partitioning from the effect of the library, with a
  hand-written plain-EMF split as a baseline that writes byte-identical files (section 3);
- results at up to 3·10⁶ objects for memory, saving and partition size, with the raw data, runner and analysis
  published (section 4);
- the sources of the library's overhead, from follow-up profiling, and three memory defects that escaped an eviction
  budget, each found by the study and fixed (section 4.9 and section 5);
- a cost model and six theories about a partitioning layer's runtime costs, each with the test that would decide it
  (section 5).

## 2. Tessera

This section summarizes the design as far as the results need it. The full description is in the
[specification](../emf-model-partitioning-spec.md), [How Tessera manages partitions](../partitions.md) and the
[decision records](../adr/README.md).

- **Partitions.** A partitioning strategy names *fragmenting* containment references. Each object reached through one
  roots a partition: an EMF resource of its own, at a URI derived from the root's ID. A model is a tree of partitions;
  a parent holds a proxy for each child's root until something navigates to it. References between partitions are
  proxies whose URIs name both the partition and the object ([ADR 0005](../adr/0005-self-describing-proxy-uris.md)).
- **Loading and eviction.** A partition loads when a proxy into it is resolved. An eviction manager keeps the
  resident partitions within a budget, by count or by bytes, unloading the least recently used ones between
  operations; a changed partition is saved before it is unloaded
  ([ADR 0011](../adr/0011-changed-partitions-leave-memory-between-operations.md)). An `operation()` scope brackets the
  application's work; eviction and trimming happen as the outermost scope closes. A walk that evicts behind itself
  lets an application visit a model larger than the heap ([ADR
0014](../adr/0014-a-walk-that-evicts-behind-itself.md)).
- **Keeping references valid.** Objects carry stable IDs. When an object moves to another partition, references to
  it from other partitions, loaded or not, must still reach it. Tessera does not rewrite them when it moves; it
  derives where an object is from a **location index** when a reference is resolved and when a file holding it is
  saved ([design review, lever 2](design-review.md#11-lever-2-derived-locations-as-far-as-they-go-2026-12-03)).
- **Sidecars.** Three indexes beside the partition files say what Tessera needs to know about partitions it has not
  loaded: a **catalog** (each partition's model), a **reverse-reference index** (what each partition refers to in
  others) and the **location index** (the objects each partition holds). Each is split into 256 shards by the
  partition ID's hash, so a lookup reads one shard and a save writes only the shards it changed
  ([ADR 0009](../adr/0009-sharded-sidecars.md), [ADR 0017](../adr/0017-sidecars-as-sharded-emf-resources.md);
  [Sidecar shards](../sidecars.md)).
- **Saving.** A save writes the changed partitions and the sidecar shards they touch. On an object store the files
  are committed together through one conditional write of a manifest, and concurrent sessions are kept apart by
  optimistic concurrency ([ADR 0007](../adr/0007-manifest-single-cas-commit.md),
  [ADR 0008](../adr/0008-optimistic-cas-no-last-write-wins.md)). Splits and merges, moving a subtree into or out of
  a partition of its own at run time, are saves ([ADR 0012](../adr/0012-split-and-merge-save.md)).
- **Access modes.** Tessera runs under plain EMF access, one thread at a time
  ([ADR 0013](../adr/0013-one-thread-at-a-time.md)), or under EMF Transaction, through one access seam
  ([ADR 0006](../adr/0006-one-model-access-seam.md)).
- **Bookkeeping.** What Tessera knows about each partition (state, model, version, pins) is itself an EMF model,
  checked by EMF's validator ([ADR 0016](../adr/0016-bookkeeping-is-an-emf-model.md)).

The study measured release 2.0.1. Section 4.9 and section 5 also report follow-ups on later code, which became
release 2.2.0; they are exploratory and do not change the pre-registered results.

## 3. Methods

This section describes the study as it was run, and says where that differs from the plan. The plan's
[deviations](deviations.md) and the [confirmatory runbook](confirmatory-runs.md) are the records it draws on.

### 3.1 The claim and the design

Tessera partitions one large EMF model into many XMI resources along its containment hierarchy, loads them on
demand and evicts them under a budget. The claim under test is that, with Tessera, the cost of ordinary EMF
operations (memory, load and save) tracks the **working set**, not the model's **total size**. "Tracks" is made
testable as a scaling statement: at a fixed working set, the cost's growth with model size N has a log–log slope near
zero, and any component that grows with N is small, identified and explained.

The claim has two parts that a reader will want kept apart, and the design separates them:

1. **Partitioning** makes cost track the working set.
2. **Tessera** delivers that with acceptable overhead, and without changing what the application sees.

So every size-sensitive measurement runs in three modes: a **monolith**, the whole model in one XMI resource; a
**hand-split**, the same model split into the same files by a small plain-EMF program; and **Tessera**. The monolith
against the hand-split shows what partitioning buys; the hand-split against Tessera shows what Tessera adds or costs
on top of it, on the same files doing the same work. A separate equivalence test checks the second half of part 2:
that Tessera gives the same model as the monolith under the same edits.

The study replaces earlier figures that came from in-process harnesses: one run per configuration in one JVM, model
sizes to 36,001 objects, no cross-partition references, a monolith saved without the IDs the partitions carried, and
the monolith as the only comparator. None of those could separate "partitioning helps" from "Tessera helps", or show
scaling over more than about one decade.

**Pre-registration.** The hypotheses, primary outcomes, decision rules, workloads and fork counts were committed to
the repository before any confirmatory data existed. Every later change is in a dated deviations log. One outcome per
hypothesis is primary; everything else is reported as exploratory.

### 3.2 Hypotheses

| | Hypothesis | Primary prediction |
|---|---|---|
| **H1** | Memory tracks the working set | At a fixed working set W, Tessera's live heap is flat in N (log–log slope ≈ 0); the monolith's grows linearly (≈ 1) |
| **H1b** | What grows with N is a cost per partition, not per object | Tessera's heap fits a + b·N + c·P with b ≈ 0 |
| **H2** | Save cost tracks the changed partitions | At a fixed number of changed partitions k, save time and bytes written are flat in N |
| **H3** | Aggregate-sized partitions beat fine ones | At equal resident bytes, partitions of about 100 to 1,000 objects beat finer ones on persist time and read latency, with an interior optimum |

H1b was added after the fourth pilot showed the retained heap at a fixed working set growing about 20× from 10⁴ to
10⁶ objects in both split modes, so that H1 was expected to fail; H1b asks what the growth is made of. It was
pre-registered before any confirmatory data.

Reading the code before measuring identified five places where H1 or H2 could partly fail, and each was given its own
condition rather than hidden: the root partition's aggregate of references to every branch; the save's scan of every
registered partition; the handles that eviction leaves behind; sidecar shards that grow with the number of
partitions; and traversals whose working set is not fixed.

### 3.3 The modes

**Tessera** is release 2.0.1 (commit `c6d3fa2`) as an application would configure it: `DefaultPartitionManager`
with its EMF bookkeeping and XMI sidecars, the 2.0 defaults, and eviction installed through `installEviction`
under a budget B. A model is reopened with `attachModel`, so a save runs Tessera's maintenance as it would in an
application.

**The monolith** is one `XMIResourceImpl` with UUIDs, holding the whole model. Opening it loads everything, nothing
can be evicted, and a save rewrites the file. It is the reference for "no partitioning".

**The hand-split** (`HandSplitModel`, 249 lines of plain EMF) is what a careful EMF team would write without Tessera,
for these workloads alone:

- **The same boundaries.** It splits at the same containment references as Tessera (`Library.branches`, and
  `Library.books` at the finer granularity): each object held there, and the model's root, becomes the root of its
  own resource, kept in its parent's list by EMF's cross-document containment. A test checks that it writes the
  same set of files as Tessera, each byte for byte identical, at both granularities, both hub policies, and with
  both object implementations.
- **Lazy loading** is EMF's own proxy resolution.
- **A memory bound:** an LRU of loaded resources under the same budget and unit as Tessera's (resources, or on-disk
  bytes), ordered by load, which is how Tessera's LRU orders partitions under plain navigation. A victim is saved
  first if modified, then unloaded, as with Tessera's default.
- **Saving** writes the resources EMF marks modified.

It deliberately leaves out what these workloads never need and Tessera provides: new partitions after the initial
split, moving objects between resources, repairing references after a move or delete, the partition catalog and
reference indexes, concurrency control, crash-safe commits and object stores. That difference is part of what the
comparison measures; it is not noise. A test fails if the hand-split names any class of Tessera.

**Access mode.** Every Tessera and hand-split cell also runs under EMF Transaction, Tessera through its transactional
access strategy. Plain access is the headline: the primary outcomes are judged under plain access, and the same
outcomes under EMF Transaction are reported beside them.

### 3.4 The model

The models are generated from the EMF "extended library" metamodel (`extlibrary.ecore`) by a deterministic
generator. A model is a root library holding branches, each a library of 89 objects in a fixed mix (8 writers, 40
books, 15 borrowers, 25 loans and the branch itself), so N = 21 + 89 × branches, and N grows by adding branches while
each branch stays the same. The sizes are 10⁴, 3·10⁴, 10⁵, 3·10⁵ and 10⁶ objects, with 3·10⁶ as an exploratory
size for the split modes.

- **IDs** are derived from the seed and identical in every mode and fork.
- **Hub policy.** A book whose author is in another partition points at a shared writer. Under `ROOT` the shared
  writers live in the root, so the always-resident root accumulates references to every such book: a term that
  grows with N by construction. Under `SHARDED`, each group of branches has a writer region of its own, which bounds
  every partition's fan-in. Both are run, so the root's aggregate can be measured and then controlled for; `SHARDED`
  is the headline for H1.
- **Locality**, the share of references that stay inside their partition, is 80% (medium) by default, with 95% and
  50% in the cold random reads at 10⁶ and in the partition-size sweep.
- **Partition size** s is 89 objects by default; the H3 sweep varies it from 1 to about 1,000, capped at 10⁵
  partitions per model.
- **Object implementation.** Dynamic EMF objects for the full grid. The primary-outcome cells also run with generated
  classes, paired with dynamic objects in runs of their own, since the two differ in memory per object.

### 3.5 Workloads, and what each is for

| Workload | What it does | Why |
|---|---|---|
| Steady-state read mix (`read-mix`) | 10,000 point reads, browses and queries over a hot set of W branches (W = 1, 8, 64, 256), B = 64 | H1's primary outcome: memory at a fixed working set, as N grows. W = 256 > B checks that eviction, not the working set, bounds memory |
| Minimum heap of the read mix | The smallest heap at which the read mix completes | H1's cross-check: needs no attribution or sampling |
| Heap breakdown (`heap-breakdown`) | Heap dumps at three checkpoints, every live object assigned to one term | H1b: which part of the heap grows with N or with P |
| Cold start | Open a saved model and read one object | What opening costs, by mode and size |
| Cold random read | 200 reads over 64 hot branches, B = 16, uniform and Zipf | Reads that miss: loads, evictions and their latency |
| Eviction budget | At N = 10⁵, reads over every branch at B = 1 to all | The memory–time trade-off a budget buys |
| Update and save (`update-save`) | Change k partitions (k = 1, 4, 16, 64), then save; the save alone is timed | H2's primary outcome is k = 1, change kind A, cold open |
| Partition-size sweep | The same model split at different s; persist, then read under a **byte** budget equal across s | H3. A budget counted in partitions would favor small partitions |
| Fan-out and full traversal | Walk a shared writer's books; visit every object once | Exploratory: working sets that are not fixed |
| Microbenchmarks (JMH) | One small update in a session that built the model; a reference hop into a cold partition | Exploratory: costs too small for the scenario runner |

**Change kinds** for H2 exercise the paths a save takes: **A**, an attribute edit inside one branch; **X**, a
cross-partition reference with no opposite; **O**, a reference whose opposite end is in another partition, so two
partitions change (and the root under `ROOT`); **S**, a structural add. **Session types:** a *cold-open* session
registers only the partitions it touches; a *build* session, the one that built the model, has every partition
registered, which exposes the save's scan of the registry.

### 3.6 What is held equal

Across modes: the metamodel, the generator, its seed and parameters, and the object IDs; the XMI resource
implementation (UUID XMI), the load options (deferred IDREF resolution) and the save options; the partition
boundaries and file names in the two split modes; the JVM flags; the budget B and its unit, and the save-then-evict
policy, in the two split modes; and the storage (the same filesystem, a fresh directory per fork). What cannot be held
equal is listed in section 3.10.

### 3.7 Measurement

**Forked JVMs.** Every measurement runs in a fresh forked JVM. Each configuration is first *prepared* (the model
generated and written) in a fork of its own; each measurement fork then copies the prepared model and measures it,
so building is never timed. Measurement forks run in an order shuffled from a recorded seed, so drift during a run
falls on every configuration alike. The runner records the machine, JVM, flags, commit and seeds of every run, and
checks that every fork ran with the flags it recorded.

**Heap series.** Every mode runs at an *equal* heap, 1 GiB (`-Xms1g -Xmx1g`, G1). The monolith also runs at a
*large* heap, 12 GiB, since it cannot fit 1 GiB at 3·10⁶ objects; a fork that runs out of memory is recorded as an
outcome, never removed.

**Time** is `System.nanoTime()` around the operation. **Settled heap** is read after `System.gc()`, repeated until
two readings agree within 1% or 256 KiB; the runner refuses flags that would make `System.gc()` a no-op. **Peak
heap** is the highest occupancy the collectors report during the operation. **Minimum heap** is found by geometric
bisection between 32 MiB and 16 GiB, each probe tried in 3 forks, and succeeds only if every fork completes with
pause collections under 25% of its wall time. **Process memory** (RSS) is reported as context. **I/O** is counted by
one counting handler placed in front of every mode's `URIConverter`, which sees Tessera's sidecar files too.

**The heap breakdown** dumps the heap at three checkpoints (cold, after touching the working set, after evicting it)
and assigns every live object to one term by a dominator tree, so nothing is counted twice: runtime, Tessera's
metadata, resident partition objects and their stubs, objects only the application holds, and a residual. The
analyzer runs in the fork; each dump is deleted once classified, and the classified terms are kept.

**Fork counts** come from a pilot on the same workstation: enough forks for a 95% interval of 5% of the median for
times and 2% for memory, and at least 20 forks for cold timings, 10 for warm ones (each 5 warm-up and 20 measured
iterations) and 5 to 10 for memory. The pilot also gated the environment: a primary metric whose between-fork spread
exceeds 20% of its median at 10⁶ would have stopped the runs.

**Raw data** of every run is written once, as CSV with a JSON environment record and a SHA-256 checksum per file, and
never edited. Derived tables come from checked-in scripts. The confirmatory runs (20 steps, 2026-12-08 to 2026-12-11)
are published in the repository, checksums verified before analysis.

### 3.8 Correctness before performance

No performance result is published from a commit whose full equivalence run has an unexplained divergence. The
equivalence test is a stateful, property-based test (jqwik): the same seeded sequence of edits is applied to a
monolithic model and a Tessera model with the same IDs, under budgets small enough that partitions unload and reload
constantly, with saves, reopens, moves across partitions, reference edits that maintain opposites, and branches added
and removed. Objects are addressed by persistent ID and looked up afresh before each operation. At checkpoints both
models are compared as canonical dumps, one line per object. The full run also injects failed writes and reads. It
runs eight cells (both access modes, both hub policies, budgets of 4 and 64 partitions), with files and an object
store as storage. The run on 2.0.1's
library code applied about 1.8 million operations in 19,999 sequences and left no divergence of Tessera's.

### 3.9 Analysis

A fork's value is the median of its measured iterations, since iterations in one JVM are not independent samples.

- **Scaling.** The slope β of log(metric) against log(N) is estimated by Theil–Sen over every fork's value, N from
  10⁴ to 10⁶, with a percentile-bootstrap 95% interval (2,000 resamples, forks resampled within each size).
- **Comparisons** are ratios of medians over forks, with the same bootstrap. Per-cell medians carry a 10,000-resample
  percentile-bootstrap interval in the runner's summaries.
- **H1b's fit** is least squares of the heap on N and P over the cells' medians, with bootstrap intervals for b and c.

**Decision rules,** applied to Tessera under plain access:

- **Manipulation check:** the monolith's live-heap slope must have a 95% interval that includes 1 and excludes 0.5;
  otherwise the memory instrument is not measuring the model, and no H1 conclusion is drawn.
- **H1:** against if the slope's interval lies above 0.10 (lower bound), or the median at 10⁶ exceeds 1.5× the median
  at 10⁴ (`SHARDED`, W = 8, B = 64).
- **H1b:** against if b's upper bound exceeds 2% of the monolith's retained bytes per object, or the fit leaves more
  than 15% of any cell's heap unexplained.
- **H2:** against if the save-time slope's lower bound exceeds 0.10 (k = 1, change kind A, cold open), or the
  bytes-written slope's does in any change kind and k; in a build session, a slope from the registry scan does not
  count only if the scan costs under 10% of the save at 10⁶.
- **H3:** against if the finest size the cap allows has both the best p95 read latency and the lowest persist time,
  or the aggregate sizes are within noise of the finest on every primary metric.
- **Tessera against the hand-split:** not a test, but where the hand-split beats Tessera by more than 25% on a
  primary outcome at 10⁶, Tessera's overhead is a headline finding.

The plan names a hub policy for H1 (`SHARDED`) and none for H2 or H3, which are judged under each.

**Setting.** One dedicated workstation: an Intel Core i5-4670K (4 cores, 3.4 GHz), 23 GiB of memory, Fedora 43
(kernel 6.18), btrfs, and Eclipse Temurin JDK 21.0.13.1, with only the warm page cache reported.

### 3.10 Deviations and limitations

**Changes from the plan,** each in the deviations log:

- The runs measured 2.0.1, not 2.1.0 as decided on 2026-12-09: they had begun on 2.0.1 the day before. 2.1.0's
  library code adds only a listing API that no measured path calls.
- Before any confirmatory data: H1b's adequacy bound was raised from 10% to 15%, and H2's bytes-written rule gained
  its 0.10 tolerance.
- The runs began before the hand-split's external review, on a written commitment to re-run every hand-split cell a
  change from the review can affect. The hand-split comparisons are provisional until then.
- The heap dumps are classified by an analyzer checked into the repository, run in each fork, rather than by Eclipse
  MAT offline. The analyzer is tested on dumps of known objects, and its shallow and retained sizes match MAT's
  exactly on the classes compared.
- The plan's statistics section names a BCa bootstrap; the runner and the analysis implement a percentile bootstrap,
  as the runner's own design records. No verdict rests on the difference.

**Mitigations planned and not carried out:** repeating the primary cells on a second JDK (all runs used JDK 21); a
durable-save condition (`fsync`), so saves measure writes into the page cache; and three skew values (the reads use
uniform and one Zipf exponent, 1.0). A cold page cache was not built.

**Threats that remain:**

- **Internal.** Tessera and the hand-split evict with different code, under the same budget, unit and dirty policy.
  Tessera's internal loads use empty load options, which the structural change kinds exercise. Tessera does work the
  hand-split does not (catalog, indexes, maintenance), which is measured by design.
- **Construct.** Settled heap is the live set, not the peak, and neither is RSS: all are reported, with minimum heap
  as the cross-check. The workloads are synthetic, with published parameters.
- **External.** One machine, one OS and one JDK family; one metamodel family, realistic but small in classes; results
  are not extrapolated past 10⁵ partitions.
- **Researcher.** The authors test their own framework. Mitigations: pre-registration, the deviations log, the
  external review of the baseline, and publishing the raw data, runner and analysis scripts.

## 4. Results

Every number in this section is taken from the generated [confirmatory
report](results/derived/2026-12-11-c6d3fa2-confirmatory/confirmatory.md) or the README's [Measured
results](../../README.md#measured-results), which the same script writes; intervals, both access modes and both hub
policies are there. The pre-registered record of these results is the plan's [Confirmatory
results](experiment-plan.md#confirmatory-results).

Unless stated, figures are for plain access, hub policy `SHARDED`, the equal 1 GiB heap, dynamic objects and the
median over forks, at N = 10⁴ and 10⁶ objects.

### 4.1 The runs

All 20 steps of the confirmatory runbook ran once each, back to back, from 2026-12-08 to 2026-12-11, on Tessera
2.0.1 (`c6d3fa2`) with a clean tree. Every file matched its checksum. Fifty forks ran out of the equal heap, and each
is reported as an outcome (section 4.8). The equivalence gate had passed on the same library code before the runs.

| Hypothesis | Verdict, by the rule as written |
|---|---|
| H1: memory tracks the working set | Against, as the plan predicted (and the manipulation check fails as written, section 4.2) |
| H1b: the growth is per partition, not per object | Against, on its adequacy test |
| H2: save cost tracks the changed partitions | Against: its primary outcome passes; bytes written and build-session saves do not |
| H3: aggregate-sized partitions beat fine ones | Consistent |

### 4.2 Memory

**The manipulation check fails as written.** The monolith's retained heap grows with slope 1.0040, with a 95%
interval of [1.0040, 1.0040]: it misses 1 by 0.004, because the heap varies between forks by less than 0.01%. The
check exists to catch a memory measurement that does not see the model; a slope of 1.004 is the model's growth.
By the plan's rule no H1 conclusion is drawn, and the verdict below is the rule's result, reported and not concluded
from.

**Retained heap at a fixed working set** (the read mix over W = 8 hot branches; B = 64 partitions resident in the
split modes):

| Objects | Monolith | Hand-split | Tessera |
|--:|--:|--:|--:|
| 10,027 | 3.16 MiB | 0.38 MiB | 0.50 MiB |
| 99,994 | 34.20 MiB | 1.15 MiB | 1.47 MiB |
| 1,000,051 | 320.05 MiB | 8.53 MiB | 11.12 MiB |
| Slope over N | 1.004 | 0.694 | 0.694 |
| 10⁶ ÷ 10⁴ | 101× | 22.6× | 22.3× |

![Retained heap against model size, log scale: the monolith rises in proportion to the model to 320 MiB at 10⁶ objects; Tessera and the hand-split rise together, more slowly, to 11.1 and 8.5 MiB.](figures/fig-heap-vs-size.svg)

*Figure 1. Retained heap in the read mix at a fixed working set, against model size. Drawn by [`whitepaper_figures.py`](../../tools/research/whitepaper_figures.py) from the confirmatory runs.*

At 10⁶ objects the split modes hold 1/29 (Tessera) and 1/38 (hand-split) of the monolith's heap. But neither is flat:
both grow 22× over two decades of N, with the same slope, so the growth comes from partitioning, not from Tessera. By
H1's rule (a slope whose interval lies above 0.10, or more than 1.5× from 10⁴ to 10⁶) H1 is against, as the fourth
pilot had predicted. Under `ROOT`, whose root partition holds references to every book, the slopes are 0.83 (Tessera)
and 0.85 (hand-split), and the heap at 10⁶ is 26.8 and 24.4 MiB.

**The heap a workload needs** (minimum heap, by bisection from a 32 MiB floor): Tessera and the hand-split complete
the read mix within 32 MiB at every size to 10⁶, so their true minimum is at or below the floor. The monolith needs
57, 152 and 490 MiB at 10⁵, 3·10⁵ and 10⁶.

**What grows (H1b).** Fitting the heap after touching the working set as a + b·N + c·P over eight cells (N from 10⁴
to 3·10⁶ at 89 objects a partition, and partitions of about 11 and 1,000 objects at 10⁵ and 10⁶):

| | b, bytes per object [95%] | c, bytes per partition [95%] | Largest share of a cell unexplained |
|---|---|---|--:|
| Hand-split | −0.14 [−0.31, 0.07] | 811 [807, 828] | 1.4% |
| Tessera | −2.80 [−2.81, −2.76] | 1,502 [1,499, 1,504] | 19.9% |

Neither mode's heap grows with the model's objects (b ≈ 0, well under the 6.7 B bound). What grows is a cost per
partition, which both modes pay. H1b nonetheless counts against, on its adequacy test: the fit misses one of
Tessera's cells by 19.9%, above the 15% bound. That cell is N = 10⁶ with partitions of 1,000 objects, where Tessera
holds 10.80 MiB against the fit's 8.65, all of the difference in resident objects; the other seven cells are within
5.3%. The same cell was the largest miss (13.2%) of an earlier, pre-2.0 run. These runs' heap dumps were not kept; a
later exploratory run ([follow-up](experiment-plan.md#follow-up-read-latency-and-heap-at-small-partitions)) suggests
why the straight line fails: much of Tessera's per-partition cost is sidecar shards, which rise with the shards the
working set reaches and stop at a budget, neither in proportion to N nor to P.

**Tessera's per-partition cost** is 85% above the hand-split's (1,502 against 811 bytes). Of the 691-byte difference,
about 520 is counted as resident objects (678 against 158 bytes a partition) and 94 is Tessera's own metadata. At the
read mix's 10⁶ cell this makes Tessera's heap 1.30× the hand-split's under `SHARDED`, and 1.10× under `ROOT`. The
exploratory follow-up found what the difference is: mostly sidecar shards, entries of the catalog and the location
index for every partition whose shard the working set read, which the heap analyzer counts as resident objects
because a shard is a loaded EMF resource; and a bookkeeping record of about 90 bytes for every partition. Since a fix
after 2.1.0 the sidecar part stays within the sidecar budget (16 MiB) even when the working set is loaded outside an
operation.

**Under EMF Transaction** the split modes' slopes are the same (Tessera 0.699, hand-split 0.691), and so is the fit
(Tessera's c 1,498 bytes, largest residual 18.5%). The monolith holds more: 389 MiB at 10⁶.

### 4.3 Saving one change

**Save time** (an attribute edit in one branch, then save, in a session that opened the model cold):

| Objects | Monolith | Hand-split | Tessera | Tessera, bytes written |
|--:|--:|--:|--:|--:|
| 10,027 | 15.04 ms | 1.46 ms | 4.94 ms | 9.6 KiB |
| 99,994 | 136.62 ms | 1.41 ms | 5.82 ms | 9.6 KiB |
| 1,000,051 | 1,605.28 ms | 1.30 ms | 9.17 ms | 9.6 KiB |

![Save time against model size, log scale: the monolith's rises in proportion to the model to 1,605 ms at 10⁶ objects; the hand-split's stays near 1.3 ms; Tessera's rises slowly from 4.9 to 9.2 ms.](figures/fig-save-vs-size.svg)

*Figure 2. Time to save one attribute edit, against model size. Drawn by [`whitepaper_figures.py`](../../tools/research/whitepaper_figures.py) from the confirmatory runs.*

The monolith's save grows linearly (slope 1.02), as it rewrites the whole model. H2's primary outcome, Tessera's
save-time slope for this edit, is 0.109 with an interval of [0.0995, 0.120] under `SHARDED`, and 0.0995 [0.092,
0.104] under `ROOT`: neither lower bound is above 0.10, so the primary outcome does not count against H2. Its bytes
written are flat (slope 0.000), and stay flat for 4, 16 and 64 changed partitions (slopes under 0.008).

H2 counts against on its other two rules:

- **Bytes written grow with N** for three of the four change kinds (`SHARDED`): a structural add (S) with slope 0.21,
  a cross-partition reference (X) 0.11, and an edit maintaining an opposite across partitions (O) 0.11. The sidecars
  are 76%, 48% and 54% of those bytes at 10⁶: a save rewrites a sidecar shard whole, and a shard grows with the
  model. Under `ROOT`, O's slope is 0.95, since the shared writer's partition is the root, which holds references to
  every book.
- **In a build session**, where every partition is registered, the save's time grows with slope 0.136 [0.120, 0.147].
  All of its growth from 10⁴ to 10⁶ comes to at most 94 ns per registered partition, up to 44% of the save at 10⁶;
  these runs cannot show the registry scan below the 10% the rule allows.

**Tessera's save is 7.0× the hand-split's** at 10⁶ (9.17 against 1.30 ms; 6.1× under `ROOT`), writing the same file
and the same bytes. A follow-up on a cloud machine
([exploratory](experiment-plan.md#follow-up-tesseras-save-time-overhead)) traced most of it to one check: each
reference the save writes into a partition that is not loaded is confirmed in that partition's shard of Tessera's
location index, which holds about N / 256 object IDs. Skipping the check in a scratch build took Tessera's save from
4.95 to 2.94 ms at 10⁴, and from 6.43 to 2.98 ms at 10⁶: it is all of the save's growth with N, and about 1.8 ms over
the hand-split remains without it. The check cannot simply be removed; how to make it cheaper is
[proposed](proposal-save-location-check.md).

Under EMF Transaction the primary slope is 0.099 [0.084, 0.109].

### 4.4 Partition size

At 10⁶ objects, reads under an equal 512 KiB budget, and the time to write the whole split model (the cap of 10⁵
partitions makes 10 objects the finest size at 10⁶):

| Objects a partition | Hand-split p95 read | Tessera p95 read | Hand-split persist | Tessera persist |
|--:|--:|--:|--:|--:|
| 10 | 2.5 ms | 16.3 ms | 13.3 s | 85.0 s |
| 89 | 6.5 ms | 13.7 ms | 6.2 s | 8.2 s |
| 1,000 | 21.3 ms | 24.1 ms | 5.2 s | 6.3 s |

For Tessera, the best p95 read latency is at 89 objects a partition and the lowest persist time at 1,000; the finest
size is best at neither, and the largest is clearly apart from it on both. H3 is consistent, under both hub policies.
The hand-split's curve differs: its reads are fastest at the finest size. Tessera's overhead is largest at fine
partitions (6.5× the hand-split's read latency and 6.4× its persist time at 10 objects) and nearly gone at 1,000
(1.13× and 1.20×). An exploratory profile
([follow-up](experiment-plan.md#follow-up-read-latency-and-heap-at-small-partitions)) traces it to each load
reading two sidecar shards, for the location check before resolving a reference and for the catalog lookup, each
parsing a shard that grows with the model, while fine partitions load far more often. Once Java has compiled them,
the two reads are about 2 to 3 ms of a load of about 8 ms at 10⁶ objects; this cell's 200 reads in a fresh JVM
also pay for compiling Tessera's longer load path.

### 4.5 Opening a model, and the budget

**Cold start to first access** (open a saved model, read one object):

| Objects | Monolith | Hand-split | Tessera | Tessera, retained heap |
|--:|--:|--:|--:|--:|
| 10,027 | 197 ms | 46 ms | 67 ms | 0.32 MiB |
| 99,994 | 667 ms | 118 ms | 145 ms | 1.29 MiB |
| 1,000,051 | 3,711 ms | 293 ms | 374 ms | 10.82 MiB |

**The eviction budget** (10⁵ objects, 2,000 uniform reads over every branch): read time falls slowly as the budget
grows to 256 partitions (Tessera 3,621 to 3,264 ms), then sharply once most of the model fits (2,288 ms with every
partition resident). Tessera is 1.19× to 1.26× the hand-split's time at every budget.

### 4.6 Tessera against the hand-split

Where the hand-split beats Tessera by more than 25% on a primary outcome at 10⁶, the plan makes Tessera's overhead a
headline finding:

| Outcome at 10⁶ | Tessera ÷ hand-split, `SHARDED` | `ROOT` |
|---|--:|--:|
| Retained heap, read mix | 1.30 | 1.10 |
| Save time, one change | 7.04 | 6.06 |
| p95 read latency, 10 / 89 / 1,000 objects a partition | 6.47 / 2.10 / 1.13 | 7.87 / 2.21 / 1.48 |
| Persist time, 10 / 89 / 1,000 objects a partition | 6.40 / 1.33 / 1.20 | 6.85 / 1.33 / 1.20 |

![Tessera's cost divided by the hand-split's at 10⁶ objects, by partition size: p95 read latency 6.47×, 2.10× and 1.13× at 10, 89 and 1,000 objects a partition; persist time 6.40×, 1.33× and 1.20×.](figures/fig-overhead-by-size.svg)

*Figure 3. Tessera against the hand-split by partition size, `SHARDED`. Drawn by [`whitepaper_figures.py`](../../tools/research/whitepaper_figures.py) from the confirmatory runs.*

Partitioning itself buys one to three orders of magnitude over the monolith in memory, save time and time to open. On
top of it, Tessera costs from 1.1× to 7.9× what a hand-written split costs for the same work, most at fine
partitions and in saves. That is the price of what the hand-split leaves out (new partitions after the split, moves
between files, keeping references current after a move, sidecar indexes, concurrency control and crash-safe
commits), paid here by workloads that use none of it.

### 4.7 Under EMF Transaction

The split modes' memory slopes are within 0.01 of their plain-access values, and their save-time slopes within 0.015;
each verdict would be the same under EMF Transaction. The monolith holds about 20% more heap under EMF Transaction
(389 against 320 MiB at 10⁶). The hand-split's live heap after a full traversal, 138.80 MiB under EMF Transaction
against 37.86 MiB under plain access, is mostly stale entries in EMF's own detached-ID map, left by a walk in one read
transaction ([follow-up](experiment-plan.md#follow-up-what-evicted-partitions-leave-reachable)).

### 4.8 Runs out of memory

At the equal 1 GiB heap, recorded as outcomes: the monolith at 3·10⁶ objects in the cold start and the cold random
reads (it ran at the 12 GiB heap beside them); and **both split modes in the fan-out traversal under `ROOT` at 10⁶**,
where a shared writer's books span the model. The budget did not bound that traversal because partitions that stayed
loaded kept dead copies of evicted ones alive (section 4.9).

### 4.9 Exploratory steps

The steps outside the primary outcomes are reported in the generated [exploratory
report](results/derived/2026-12-11-c6d3fa2-confirmatory/exploratory.md), scripted after the data. They decide nothing.
Plain access, `SHARDED` and 10⁶ objects unless stated.

**Dynamic against generated objects.** No verdict changes when the model objects are generated classes instead of
dynamic EMF:

| Outcome, Tessera at 10⁶ | Generated ÷ dynamic |
|---|--:|
| Live heap, read mix | 0.98 |
| Save time, one change | 1.01 |
| H3's p95 read latency and persist time, `SHARDED` and `ROOT` | 0.91 to 1.08 |

Tessera's bytes written are identical under both. Every verdict is the same under both implementations, so the threat
to internal validity that Methods names does not bear on the results.

**Cold random reads** (open cold, then 200 reads over 64 hot branches at B = 16). Tessera's open-and-read time grows
with slope 0.096 [0.089, 0.102], the hand-split's 0.081 and the monolith's 0.606. Tessera's p95 read latency grows
with slope 0.097 [0.090, 0.103]; the hand-split's is flat (0.008). At 10⁶ Tessera takes 1.36× the hand-split's
open-and-read time, with 1.86× its p95 read latency and 1.47× its live heap. Locality matters to both split modes
alike: from high to low locality the partitions loaded rise from 70 to 134, and Tessera's p95 read latency from 9.40
to 13.60 ms. At 3·10⁶ objects both split modes complete in 1 GiB (Tessera 2,019.78 ms, hand-split 1,152.53 ms), while
the monolith needs the 12 GiB heap (11.3 s).

**Save time for other changes.** For a cross-partition reference (X) Tessera's save takes 10.93 ms, 8.73× the
hand-split's; for an edit maintaining an opposite across partitions (O), 26.61 ms, 12.07×. Under `ROOT`, where O
rewrites the root partition, both split modes grow with N (Tessera 640.73 ms, hand-split 124.68 ms). With k changed
partitions:

| Mode | k = 1 | k = 4 | k = 16 | k = 64 | Slope over k |
|---|--:|--:|--:|--:|---|
| Tessera | 9.17 ms | 36.48 ms | 101.67 ms | 243.43 ms | 0.793 [0.788, 0.861] |
| Hand-split | 1.30 ms | 2.88 ms | 7.32 ms | 19.85 ms | 0.654 [0.643, 0.671] |
| Monolith | 1,605.28 ms | 1,606.19 ms | 1,624.79 ms | 1,633.08 ms | 0.004 [0.002, 0.005] |

Both split modes' saves grow less than proportionally with k, and the monolith's does not grow at all. But Tessera's
save-time slope over N rises with k, from 0.109 at k = 1 to 0.334 [0.323, 0.342] at k = 64, while the hand-split's
stays flat. That fits the location check of section 4.3, which runs for each reference a save writes into a partition
that is
not loaded, though k above 1 was not profiled. H2's primary outcome is at k = 1, so its verdict is unchanged.

**Fan-out traversal.** Under `SHARDED` Tessera takes 2.01× the hand-split's time (322.16 against 160.19 ms), nearly
flat in N. Under `ROOT` the live heap of both split modes grows with N (slopes 1.045 and 1.073, to 3·10⁵) while 64
partitions stay resident, so memory is held outside the resident partitions, consistent with both running out of
memory at 10⁶ (section 4.8). A follow-up on a cloud machine
([exploratory](experiment-plan.md#follow-up-what-evicted-partitions-leave-reachable)) traced Tessera's to the shared
writers in the root: their `books` lists kept the books of evicted partitions, and through each book's container chain
a dead copy of its whole branch. Fixed after 2.1.0, the same fan-out completes at 10⁶ objects in 1 GiB, leaving 83.9
MB. The hand-split's dead copies are held by its root resource's ID maps.

**Full traversal.** Time grows with N in every mode, Tessera's with slope 0.705, at 1.14× the hand-split's. Memory is
not bounded by B, against the plan's expectation: after visiting every object, with 64 partitions resident, Tessera's
live heap is 137.80 MiB (slope 0.785) and the hand-split's 37.86 MiB (0.556). A follow-up on a cloud machine
([exploratory](experiment-plan.md#follow-up-memory-after-a-full-traversal)) traced Tessera's excess to its location
index, which kept the object IDs of every partition the walk loaded, about 100 bytes an object, and was never trimmed
to its budget because the walk ran outside any operation. In both modes the rest is what each evicted partition
leaves, its unloaded resource and its stub, about 2 KB a partition: one of the plan's predicted size-dependent terms,
which a walk of every partition makes grow with N. With Tessera's index fixed after 2.1.0, the same walk leaves it
51.9 MB at 10⁶ objects, against the hand-split's 47.7 MB in that follow-up.

**Microbenchmarks** (JMH). A build-session update and save takes 695.9 µs in Tessera at 10⁶, 2.80× the hand-split's
249.0 µs, and grows faster with N (slope 0.312 against 0.163). A containment hop costs 21.1 ns in every mode. A
cross-reference into a partition that is not loaded costs 410.2 µs, 1.10× the hand-split's, and does not grow with N.

## 5. Discussion

### 5.1 What the results say about Tessera at run time

**Partitioning delivers what it promises, by one to three orders of magnitude.** Against the monolith at 10⁶
objects, either split mode cut retained heap thirty- to fortyfold, the minimum heap at least fifteenfold, the cost of
saving one change two to three orders of magnitude, and the time to open a model tenfold (section 4). Those gains
come from partitioning itself: the hand-split has them too.

**Memory does not grow with the model's objects, but does grow with its partitions.** No mode's heap had a
per-object term (b ≈ 0). Both split modes pay for every partition of the model, loaded or not: about 480 bytes for
the root's proxy for it, in both modes. Tessera adds about 90 bytes, its bookkeeping record, and, for every partition
whose sidecar shard the working set has read, that partition's sidecar entries, which a budget bounds (section 5.3).
That is why H1 fails as the plan predicted, and why Tessera's per-partition cost is above the hand-split's.

**Tessera's extra time is concentrated in index lookups.** Where Tessera is slower than the hand-split, profiles put
the difference in reading sidecar shards: on a save, the check that each reference into an unloaded partition is
still where its proxy says; on a partition load, the same check and the catalog lookup. Writing and parsing XML cost
about the same in both modes. A shard holds the entries of 1/256 of the partitions, so those reads grow with the
model.

**The overhead depends on partition size, and nearly vanishes at coarse partitions.** Against the hand-split,
Tessera's p95 read latency was 6.5× to 7.9× at 10 objects a partition and 1.1× to 1.5× at 1,000; its persist time
6.4× to 6.9× and 1.2×.

**It is Tessera's own work, not EMF's reflection.** Generated and dynamic model objects gave the same results within
2% to 9% on every primary cell (section 4.9).

**EMF Transaction changes no slope.** Tessera's and the hand-split's heap slopes under EMF Transaction matched plain
access (0.699 and 0.691). Its problems were memory held for the length of a read transaction, fixed after 2.1.0.

### 5.2 A cost model

The results fit a simple model of where a partitioning layer spends time:

> time ≈ EMF's own cost + crossings × (fixed cost per load + shard reads × (fixed cost per read + c · N / S))

where *crossings* are the partition boundaries an operation crosses (loads, and references written by a save), N the
model's size, S the number of index shards (256), and c the cost of a shard's entries per object it indexes. The
shard reads per crossing are not a constant: a working set reads more distinct shards as S grows, so S trades the
size of each read against the number of reads. This is the form T1's test arrived at (section 5.3); the lookup term
was first stated as simply proportional to N / S. Measured on a cloud machine after 2.1.0
([raw data](results/raw/2026-12-14-a41a287-shard-read-cost/README.md)), a shard read costs 0.1 to 0.3 ms plus a part
that grows with the shard: at 10⁶ objects in partitions of 10, about 0.4 ms for a catalog shard and 1.6 to 2.4 ms
for a location-index shard. The save's growth with N in the 7× cell was all of one such lookup
([follow-up](experiment-plan.md#follow-up-tesseras-save-time-overhead)).

The model makes two things plain. Sharding moved the constant, not the shape: at a fixed S, the size-dependent part
of a location lookup would cost about ten times as much at 10⁷ objects as at 10⁶, while the fixed part of each read
stays the same. And the overhead is paid per crossing, so it is largest exactly where crossings are most frequent:
fine partitions, and saves of references into unloaded partitions.

### 5.3 Theories

Each theory below is an inference from the results, not a result. Each comes with the test that would decide it.

**T1. The overhead is index lookups, and smaller shards would remove its growth with the model.** By the cost model,
the lookup term grows with N / S. **Test:** hash the location index over 4,096 shards instead of 256 (option A of
[the proposal](proposal-save-location-check.md)) and measure the save and read cells again; the growth with N should
fall about sixteenfold, and the fixed part should remain.

*Tested, and partly supported* ([follow-up](experiment-plan.md#follow-up-t1-more-location-index-shards)). In a scratch
build with 4,096 location-index shards, at 10⁶ objects the read cell at 10 objects a partition was about 30% faster
(p95 13.6 to 9.5 ms) and the save's growth from 10⁴ to 10⁶ halved (2.8 to 1.4 ms), rather than falling sixteenfold;
the save's other reads, which kept 256 shards, probably carry the rest. At 10⁴ objects the read cell was slower (326
against 260 ms): with a shard for nearly every partition, a working set reads more shards. The lookup term of the cost
model is therefore *reads × (fixed cost + a shard's size)*, and more shards trade the second factor against the
first. The fix the theory points to is a shard count chosen from the store's size, or entries readable one at a time.

**T2. Tessera's best partition size is coarser than plain EMF's, because its fixed cost per load is larger.** A
partition's size trades a fixed cost per load (opening the file, two index reads, registering it) against loading
objects nobody asked for. The hand-split's reads were fastest at 10 objects a partition, Tessera's at 89: a larger
fixed cost moves the optimum up. **Test:** sweep 10, 30, 89, 300 and 1,000 objects a partition in both modes, before
and after T1's change; Tessera's optimum should move toward the hand-split's as its fixed cost falls.

**T3. At large models, the per-partition placeholders become the memory limit.** Heap ≈ constant + p·P + the
resident working set + min(sidecar shards read, budget), with p about 570 bytes for Tessera and no per-object term for
data not loaded. At 10⁷ objects in partitions of 89, P is about 112,000 and p·P about 60 MB that no eviction budget
reduces, since the root holds them. **Test:** the heap-breakdown cells at 10⁷ objects. If it holds, intermediate
container partitions, so that the root holds a few hundred proxies rather than every partition's, are the design to
pursue.

**T4. Generality is paid for on every lookup, whether or not it is used.** The location check, the catalog lookup and
the index rewrites exist so that objects can move and references stay current. The benchmarks moved nothing in the
timed cells, and paid for all of it. **Test:** an optimistic path that skips the check when nothing has moved since a
file was written (option C of the proposal) should recover most of the save's overhead in those cells. Its
correctness argument, with two sessions merging their sidecar writes, is the hard part, and needs the concurrent
equivalence harness.

**T5. An eviction budget bounds only what the library itself holds.** The three memory defects the study found were
one failure in three forms: something outside the eviction manager kept a reference to data the budget had released
(the location index's cache of every loaded partition's IDs; dead copies of evicted partitions held through their
container chains; EMF Transaction keeping every notification of a long read). Each was fixed after 2.1.0 by cutting
that reference when a partition is unloaded. The general point is that a budget holds only if unloading severs every
path from live data to what it releases; an application cache, an adapter or an undo history can defeat it the same
way. **Test:** the heap-breakdown cells with the application holding objects (R > 0) and with adapters installed, and
the full-traversal and fan-out cells again on 2.2.0: after a full walk at 10⁶ objects Tessera's heap should be near
the hand-split's (about 52 MB against 48 MB in a scratch run), and the fan-out under `ROOT` should complete.

**T6. The headline latency overstates the cost in long-running processes.** The read cells measure 200 reads in a
fresh JVM, so part of what they measure is Java compiling Tessera's longer load path. Once compiled, the catalog read
on a load cost about 0.4 ms of a load that took about 8 ms, and skipping it saved nothing measurable in a fresh JVM,
because the next sidecar read paid for the compiling instead. A server that stays up should see a smaller gap than the
ratios above; a short-lived command-line tool pays them in full. **Test:** the partition-size read cell with a warm-up
phase of the same reads, or many more reads a run.

### 5.4 Implications for users

- **Choose aggregate-sized partitions,** about 100 objects or more, of objects used together. Tessera read fastest at
  89 objects a partition and both split modes persisted fastest at 1,000; at 10, Tessera's overhead is largest.
- **Size the sidecar budget for the working set** where latency matters and heap allows, and bracket work in
  operations, so that index shards are read once rather than on every load ([Sidecar shards](../sidecars.md)).
- **Walk large models with the library's own walk**, which evicts behind itself, rather than with EMF's
  `eAllContents()`; under EMF Transaction, prefer short reads.
- **Expect the cost to be per partition, not per object,** when planning for very large models (T3).

## 6. Related work

The idea that a large model should be persisted in aggregate-sized fragments is not Tessera's. What Tessera adds is
keeping such fragments correct as the model changes, on plain XMI files, with generated code unchanged. The approaches
to EMF models that do not fit in memory differ in where the model lives, in the unit they load, and in what an
application must change to adopt them.

**Fragmentation.** Scheidgen et al. [1] argued that most modeling tasks work with aggregates of objects, so that
persisting a model whole loads too much and persisting it object by object makes too many accesses. They proposed
fragments defined by the metamodel, gave an analytical framework for the time saved by loading models fragmented at
different granularities, and found no generally optimal fragmentation. H3's result agrees with theirs: aggregate-sized
partitions beat fine ones, and the best size depends on the workload and on the cost of a load (T2). Their framework,
EMF-Fragments [2], marks a containment reference as fragmenting with a metamodel annotation, as Tessera's boundary
strategy does, and stores fragments in key-value stores (MongoDB, HBase) or a distributed file system. Its documentation
asks generated models to use its own base class (`FObjectImpl`) with reflective feature delegation. Tessera differs in
keeping the fragments as XMI files that standard EMF tools can open, in needing only `containmentProxies="true"` of
generated code, and in what it manages at run time: eviction to a budget, references kept valid as objects move,
optimistic concurrency, crash-safe commits, and split and merge. EMF-Fragments' documentation was last revised in
2013, and this study did not measure it.

**Object-level persistence in a database.** Morsa [3] stores a model in a NoSQL database and loads objects on
demand, behind EMF's API. NeoEMF [4] persists models object by object in key-value, graph and wide-column stores.
Eclipse CDO [5] is a distributed shared model framework: objects live in a repository behind a server and load on
demand, with transactions. These bound memory by object rather than by fragment, and move the model out of XMI files
into a store an application must adopt and operate.

**Indexing.** Hawk [6] indexes models kept in file-based version control into a graph database, so that whole-model
queries run without loading the models. It is complementary to Tessera, whose costs are highest for exactly such
queries (sections 4.9 and 5.4).

**Modularity.** EMF Splitter [7] annotates a metamodel with modularity concepts (project, package, unit) so that
models are edited as folders and files, a structure for modeling time rather than for run-time residency. Later work
generalizes it as modularity services, including fragmentation strategies and model indexing [8].

**Splitting by hand.** EMF's own cross-document containment and proxies [9] make a hand-written split possible for a
fixed model shape. That split is this study's baseline, and section 4.6 measures what Tessera costs on top of it.

| Approach | Unit loaded | Where the model lives | What an application changes |
|---|---|---|---|
| One XMI resource | The whole model | One XMI file | Nothing |
| Hand-written split [9] | A resource | XMI files | Its own split, residency and save code, for a fixed shape |
| EMF-Fragments [1, 2] | A fragment | Key-value store or distributed file system | Metamodel annotations; generated code on its base class |
| Morsa, NeoEMF [3, 4] | An object | NoSQL or graph database | Its persistence back end |
| Eclipse CDO [5] | An object | Repository behind a server | Its persistence and deployment |
| Hawk [6] | Nothing (queries an index) | Index beside the models | Queries go to the index |
| Tessera | A partition | XMI files and sidecar indexes | Boundary annotations or a strategy in code; `containmentProxies="true"` |

The table is drawn from each system's publications. This study measured Tessera only against EMF itself, whole and
split by hand; measuring it against the others on the same workloads is future work.

### References

1. M. Scheidgen, A. Zubow, J. Fischer, T. H. Kolbe. Automated and Transparent Model Fragmentation for Persisting
   Large Models. MODELS 2012, LNCS 7590, Springer. [doi:10.1007/978-3-642-33666-9_8](https://doi.org/10.1007/978-3-642-33666-9_8)
2. EMF-Fragments. [github.com/markus1978/emf-fragments](https://github.com/markus1978/emf-fragments/wiki)
3. J. Espinazo-Pagán, J. Sánchez Cuadrado, J. García Molina. Morsa: A Scalable Approach for Persisting and Accessing
   Large Models. MODELS 2011, LNCS 6981, pp. 77–92, Springer.
   [doi:10.1007/978-3-642-24485-8_7](https://doi.org/10.1007/978-3-642-24485-8_7)
4. G. Daniel, G. Sunyé, A. Benelallam, M. Tisi, Y. Vernageau, A. Gómez, J. Cabot. NeoEMF: A Multi-database Model
   Persistence Framework for Very Large Models. Science of Computer Programming 149, pp. 9–14, 2017.
   [hal-01589588](https://hal.archives-ouvertes.fr/hal-01589588)
5. Eclipse CDO Model Repository. [projects.eclipse.org/projects/modeling.emf.cdo](https://projects.eclipse.org/projects/modeling.emf.cdo)
6. K. Barmpis, D. S. Kolovos. Hawk: Towards a Scalable Model Indexing Architecture. BigMDE 2013, ACM, pp. 6:1–6:9.
   [dblp](https://dblp.org/rec/conf/staf/BarmpisK13)
7. A. Garmendia, E. Guerra, D. S. Kolovos, J. de Lara. EMF Splitter: A Structured Approach to EMF Modularity. XM 2014,
   CEUR-WS 1239, pp. 22–31. [ceur-ws.org/Vol-1239](https://ceur-ws.org/Vol-1239/xm14_submission_3.pdf)
8. A. Garmendia, E. Guerra, J. de Lara, A. García-Domínguez, D. Kolovos. Scaling-up Domain-Specific Modelling
   Languages through Modularity Services. Information and Software Technology 115, pp. 97–118, 2019.
   [doi:10.1016/j.infsof.2019.05.010](https://doi.org/10.1016/j.infsof.2019.05.010)
9. D. Steinberg, F. Budinsky, M. Paternostro, E. Merks. EMF: Eclipse Modeling Framework, 2nd edition.
   Addison-Wesley, 2008.

## 7. Conclusion

Partitioning an EMF model along its containment hierarchy makes its memory and save costs track the working set and
the changes made, up to a cost per partition that grows with the model, and it does so by one to three orders of
magnitude against a single resource. A library that adds what a hand-written split lacks (new partitions, moves,
references kept current, concurrency and crash-safe commits) costs 1.1× to 7.9× as much as the hand-written split on
work that uses none of it. That overhead is index lookups whose cost grows with the model, and the study points to
where it can be cut. Its most useful finding may be about budgets: a memory budget held only once every path from
live data to released data was cut, and three such paths were found only by measuring.

## 8. Data and code availability

Tessera, the study's harness, its data and this paper are in one public repository,
[github.com/sdybiec/Tessera][repo], under the Eclipse Public License 2.0. The repository was named
`EMF-Model-Partitioning` until December 2026; GitHub redirects links that use the old name.

- **The code measured** is release 2.0.1, tag [`v2.0.1`][v201] (commit `c6d3fa2`), also published on Maven Central
  as `com.humanfactor.emf:partitioning:2.0.1`. The follow-ups in sections 4.9 and 5 ran on the code that became
  release 2.2.0, tag [`v2.2.0`][v220].
- **The pre-registration** is the [experiment plan][plan]: its hypotheses, primary outcomes and decision rules were
  committed before the confirmatory runs, as its history shows. Every later change is in the [deviations log][dev].
- **The raw data** of the 20 confirmatory runs is in [`docs/research/results/raw/`][raw], one directory per run, from
  `2026-12-08-c6d3fa2` to `2026-12-11-c6d3fa2-8`, each with its measurements, environment record, failures and SHA-256
  checksums.
- **The analysis** is scripted: [`confirmatory_report.py`][conf] produces the pre-registered results,
  [`exploratory_report.py`][expl] the exploratory ones, and [`whitepaper_figures.py`][figs] the figures. Their output
  is in [`docs/research/results/derived/`][derived], under `2026-12-11-c6d3fa2-confirmatory/`.
- **To run the study again**, the [runbook][runbook] gives the commands, and [`confirmatory.sh`][script] runs the 20
  steps and packs their results.
- **Documentation** for Tessera is at [sdybiec.github.io/Tessera](https://sdybiec.github.io/Tessera/).

[repo]: https://github.com/sdybiec/Tessera
[v201]: https://github.com/sdybiec/Tessera/tree/v2.0.1
[v220]: https://github.com/sdybiec/Tessera/tree/v2.2.0
[plan]: https://github.com/sdybiec/Tessera/blob/main/docs/research/experiment-plan.md
[dev]: https://github.com/sdybiec/Tessera/blob/main/docs/research/deviations.md
[raw]: https://github.com/sdybiec/Tessera/tree/main/docs/research/results/raw
[conf]: https://github.com/sdybiec/Tessera/blob/main/tools/research/confirmatory_report.py
[expl]: https://github.com/sdybiec/Tessera/blob/main/tools/research/exploratory_report.py
[figs]: https://github.com/sdybiec/Tessera/blob/main/tools/research/whitepaper_figures.py
[derived]: https://github.com/sdybiec/Tessera/tree/main/docs/research/results/derived
[runbook]: https://github.com/sdybiec/Tessera/blob/main/docs/research/confirmatory-runs.md
[script]: https://github.com/sdybiec/Tessera/blob/main/tools/research/confirmatory.sh
