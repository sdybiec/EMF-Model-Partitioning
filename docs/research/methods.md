<!-- SPDX-License-Identifier: EPL-2.0 -->

# Methods (draft for the whitepaper)

**Status:** a draft of the whitepaper's Methods section, written from the [experiment plan](experiment-plan.md),
its [deviations](deviations.md) and the [confirmatory runs](confirmatory-runs.md). The plan is the pre-registered
record and is authoritative; this text describes the study as it was run, and says where that differs from the plan.
Results are not reported here; they are in the plan's
[Confirmatory results](experiment-plan.md#confirmatory-results).

## 1. The claim and the design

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

## 2. Hypotheses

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

## 3. The modes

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

## 4. The model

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

## 5. Workloads, and what each is for

| Workload | What it does | Why |
|---|---|---|
| Steady-state read mix (`read-mix`) | 10,000 point reads, browses and queries over a hot set of W branches (W = 1, 8, 64, 256), B = 64 | H1's primary outcome: memory at a fixed working set, as N grows. W = 256 > B checks that eviction, not the working set, bounds memory |
| Minimum heap of the read mix | The smallest heap at which the read mix completes | H1's cross-check: needs no attribution or sampling |
| Heap breakdown (`heap-breakdown`) | Heap dumps at three checkpoints, every live object assigned to one term | H1b: which part of the heap grows with N or with P |
| Cold start | Open a saved model and read one object | What opening costs, by mode and size |
| Cold random read | 200 reads over 64 hot branches, B = 16, uniform and Zipf | Reads that miss: loads, evictions and their latency |
| Eviction budget | At N = 10⁵, reads over every branch at B = 1 to all | The memory–time trade-off a budget buys |
| Update and save (`update-save`) | Change k partitions (k = 1, 4, 16, 64), then save; the save alone is timed | H2's primary outcome is k = 1, change kind A, cold open |
| Partition-size sweep | The same model split at different s; persist, then read under a **byte** budget equal across s | H3. A budget counted in partitions would favour small partitions |
| Fan-out and full traversal | Walk a shared writer's books; visit every object once | Exploratory: working sets that are not fixed |
| Microbenchmarks (JMH) | One small update in a session that built the model; a reference hop into a cold partition | Exploratory: costs too small for the scenario runner |

**Change kinds** for H2 exercise the paths a save takes: **A**, an attribute edit inside one branch; **X**, a
cross-partition reference with no opposite; **O**, a reference whose opposite end is in another partition, so two
partitions change (and the root under `ROOT`); **S**, a structural add. **Session types:** a *cold-open* session
registers only the partitions it touches; a *build* session, the one that built the model, has every partition
registered, which exposes the save's scan of the registry.

## 6. What is held equal

Across modes: the metamodel, the generator, its seed and parameters, and the object IDs; the XMI resource
implementation (UUID XMI), the load options (deferred IDREF resolution) and the save options; the partition
boundaries and file names in the two split modes; the JVM flags; the budget B and its unit, and the save-then-evict
policy, in the two split modes; and the storage (the same filesystem, a fresh directory per fork). What cannot be held
equal is listed in §10.

## 7. Measurement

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
analyser runs in the fork; each dump is deleted once classified, and the classified terms are kept.

**Fork counts** come from a pilot on the same workstation: enough forks for a 95% interval of 5% of the median for
times and 2% for memory, and at least 20 forks for cold timings, 10 for warm ones (each 5 warm-up and 20 measured
iterations) and 5 to 10 for memory. The pilot also gated the environment: a primary metric whose between-fork spread
exceeds 20% of its median at 10⁶ would have stopped the runs.

**Raw data** of every run is written once, as CSV with a JSON environment record and a SHA-256 checksum per file, and
never edited. Derived tables come from checked-in scripts. The confirmatory runs (20 steps, 2026-12-08 to 2026-12-11)
are published in the repository, checksums verified before analysis.

## 8. Correctness before performance

No performance result is published from a commit whose full equivalence run has an unexplained divergence. The
equivalence test is a stateful, property-based test (jqwik): the same seeded sequence of edits is applied to a
monolithic model and a Tessera model with the same IDs, under budgets small enough that partitions unload and reload
constantly, with saves, reopens, moves across partitions, reference edits that maintain opposites, and branches added
and removed. Objects are addressed by persistent ID and looked up afresh before each operation. At checkpoints both
models are compared as canonical dumps, one line per object. The full run also injects failed writes and reads. It
runs eight cells (both access modes, both hub policies, budgets of 4 and 64 partitions), with files and an object
store as storage. The run on 2.0.1's
library code applied about 1.8 million operations in 19,999 sequences and left no divergence of Tessera's.

## 9. Analysis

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

## 10. Deviations and limitations

**Changes from the plan,** each in the deviations log:

- The runs measured 2.0.1, not 2.1.0 as decided on 2026-12-09: they had begun on 2.0.1 the day before. 2.1.0's
  library code adds only a listing API that no measured path calls.
- Before any confirmatory data: H1b's adequacy bound was raised from 10% to 15%, and H2's bytes-written rule gained
  its 0.10 tolerance.
- The runs began before the hand-split's external review, on a written commitment to re-run every hand-split cell a
  change from the review can affect. The hand-split comparisons are provisional until then.
- The heap dumps are classified by an analyser checked into the repository, run in each fork, rather than by Eclipse
  MAT offline. The analyser is tested on dumps of known objects, and its shallow and retained sizes match MAT's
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
