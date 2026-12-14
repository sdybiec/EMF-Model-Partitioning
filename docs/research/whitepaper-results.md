<!-- SPDX-License-Identifier: EPL-2.0 -->

# Results (draft for the whitepaper)

**Status:** a draft of the whitepaper's Results section. Every number is taken from the generated
[confirmatory report](results/derived/2026-12-11-c6d3fa2-confirmatory/confirmatory.md) or the README's
[Measured results](../../README.md#measured-results), which the same script writes; intervals, both access modes and
both hub policies are there. How the study was run is in [Methods](methods.md); the pre-registered record of these
results is the plan's [Confirmatory results](experiment-plan.md#confirmatory-results). The hand-split comparisons are
provisional until the baseline's external review ([Open question 4](experiment-plan.md#open-questions)).

Unless stated, figures are for plain access, hub policy `SHARDED`, the equal 1 GiB heap, dynamic objects and the
median over forks, at N = 10⁴ and 10⁶ objects.

## 1. The runs

All 20 steps of the confirmatory runbook ran once each, back to back, from 2026-12-08 to 2026-12-11, on Tessera
2.0.1 (`c6d3fa2`) with a clean tree. Every file matched its checksum. Fifty forks ran out of the equal heap, and each
is reported as an outcome (§8). The equivalence gate had passed on the same library code before the runs.

| Hypothesis | Verdict, by the rule as written |
|---|---|
| H1: memory tracks the working set | Against, as the plan predicted (and the manipulation check fails as written, §2) |
| H1b: the growth is per partition, not per object | Against, on its adequacy test |
| H2: save cost tracks the changed partitions | Against: its primary outcome passes; bytes written and build-session saves do not |
| H3: aggregate-sized partitions beat fine ones | Consistent |

## 2. Memory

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
index for every partition whose shard the working set read, which the heap analyser counts as resident objects
because a shard is a loaded EMF resource; and a bookkeeping record of about 90 bytes for every partition. Since a fix
after 2.1.0 the sidecar part stays within the sidecar budget (16 MiB) even when the working set is loaded outside an
operation.

**Under EMF Transaction** the split modes' slopes are the same (Tessera 0.699, hand-split 0.691), and so is the fit
(Tessera's c 1,498 bytes, largest residual 18.5%). The monolith holds more: 389 MiB at 10⁶.

## 3. Saving one change

**Save time** (an attribute edit in one branch, then save, in a session that opened the model cold):

| Objects | Monolith | Hand-split | Tessera | Tessera, bytes written |
|--:|--:|--:|--:|--:|
| 10,027 | 15.04 ms | 1.46 ms | 4.94 ms | 9.6 KiB |
| 99,994 | 136.62 ms | 1.41 ms | 5.82 ms | 9.6 KiB |
| 1,000,051 | 1,605.28 ms | 1.30 ms | 9.17 ms | 9.6 KiB |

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

## 4. Partition size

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

## 5. Opening a model, and the budget

**Cold start to first access** (open a saved model, read one object):

| Objects | Monolith | Hand-split | Tessera | Tessera, retained heap |
|--:|--:|--:|--:|--:|
| 10,027 | 197 ms | 46 ms | 67 ms | 0.32 MiB |
| 99,994 | 667 ms | 118 ms | 145 ms | 1.29 MiB |
| 1,000,051 | 3,711 ms | 293 ms | 374 ms | 10.82 MiB |

**The eviction budget** (10⁵ objects, 2,000 uniform reads over every branch): read time falls slowly as the budget
grows to 256 partitions (Tessera 3,621 to 3,264 ms), then sharply once most of the model fits (2,288 ms with every
partition resident). Tessera is 1.19× to 1.26× the hand-split's time at every budget.

## 6. Tessera against the hand-split

Where the hand-split beats Tessera by more than 25% on a primary outcome at 10⁶, the plan makes Tessera's overhead a
headline finding:

| Outcome at 10⁶ | Tessera ÷ hand-split, `SHARDED` | `ROOT` |
|---|--:|--:|
| Retained heap, read mix | 1.30 | 1.10 |
| Save time, one change | 7.04 | 6.06 |
| p95 read latency, 10 / 89 / 1,000 objects a partition | 6.47 / 2.10 / 1.13 | 7.87 / 2.21 / 1.48 |
| Persist time, 10 / 89 / 1,000 objects a partition | 6.40 / 1.33 / 1.20 | 6.85 / 1.33 / 1.20 |

Partitioning itself buys one to three orders of magnitude over the monolith in memory, save time and time to open. On
top of it, Tessera costs from 1.1× to 7.9× what a hand-written split costs for the same work, most at fine
partitions and in saves. That is the price of what the hand-split leaves out (new partitions after the split, moves
between files, keeping references current after a move, sidecar indexes, concurrency control and crash-safe
commits), paid here by workloads that use none of it.

## 7. Under EMF Transaction

The split modes' memory slopes are within 0.01 of their plain-access values, and their save-time slopes within 0.015;
each verdict would be the same under EMF Transaction. The monolith holds about 20% more heap under EMF Transaction
(389 against 320 MiB at 10⁶). The hand-split's live heap after a full traversal, 138.80 MiB under EMF Transaction
against 37.86 MiB under plain access, is mostly stale entries in EMF's own detached-ID map, left by a walk in one read
transaction ([follow-up](experiment-plan.md#follow-up-what-evicted-partitions-leave-reachable)).

## 8. Runs out of memory

At the equal 1 GiB heap, recorded as outcomes: the monolith at 3·10⁶ objects in the cold start and the cold random
reads (it ran at the 12 GiB heap beside them); and **both split modes in the fan-out traversal under `ROOT` at 10⁶**,
where a shared writer's books span the model. The budget did not bound that traversal because partitions that stayed
loaded kept dead copies of evicted ones alive (§9).

## 9. Exploratory steps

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
stays flat. That fits the location check of §3, which runs for each reference a save writes into a partition that is
not loaded, though k above 1 was not profiled. H2's primary outcome is at k = 1, so its verdict is unchanged.

**Fan-out traversal.** Under `SHARDED` Tessera takes 2.01× the hand-split's time (322.16 against 160.19 ms), nearly
flat in N. Under `ROOT` the live heap of both split modes grows with N (slopes 1.045 and 1.073, to 3·10⁵) while 64
partitions stay resident, so memory is held outside the resident partitions, consistent with both running out of
memory at 10⁶ (§8). A follow-up on a cloud machine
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
