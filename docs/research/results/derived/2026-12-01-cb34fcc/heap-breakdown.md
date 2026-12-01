<!-- SPDX-License-Identifier: EPL-2.0 -->

# Heap breakdown with the eviction fix and the partition-size factor (workstream 4)

**Run:** `results/raw/2026-12-01-cb34fcc/`. The `heap-breakdown` experiment, all 48 cells, with one fork
per cell (`--forks 1`), commit `cb34fcc`, clean tree, in a 4-core cloud container (14 GiB, JDK 21, G1,
12 GiB heap). 15 minutes of measurement, no failed forks. It supersedes the first run
([`2026-12-01-5a174b2`](../2026-12-01-5a174b2/heap-breakdown.md)) in two ways:

- **The eviction fix.** Evicted partitions are now released after a cold reopen.
- **Partition size as a factor.** s ∈ {10, 89, 1,000} at N = 10⁵ and 10⁶.

Files (from `tools/heap_breakdown_report.py`):

- `heap-breakdown-report.txt`: tables per cell, with slopes and their intervals.
- `memory-decomposition.csv`: every term per cell and size.
- `per-object-partition.csv`: the a + b·N + c·P fits.
- `heap-breakdown-tessera.svg` and `heap-breakdown-hand-split.svg`: the stacked-area figures.

With one fork per cell, every interval collapses to its estimate; the confirmatory three-fork run
supplies the spread.

## Per object and per partition

Each term is fitted as a + b·N + c·P over the R = 0 cells (N objects, P branch partitions; 8 cells per
mode and hub policy). Selected rows:

| Term | Checkpoint | Tessera `SHARDED`: b B/object, c B/partition | Tessera `ROOT` | Hand-split `SHARDED` | Hand-split `ROOT` |
|---|---|---|---|---|---|
| `heap_used` | cold | −0.7, **896** | 16.4, 834 | −0.8, 885 | 16.4, 834 |
| `M_resident.stubs` | cold | 0.0, **493** | **16.8**, 443 | 0.0, 485 | 16.8, 435 |
| `M_resident.objects` (the root's own) | cold | 0.0, 154 | 0.4, 155 | 0.0, 154 | 0.4, 155 |
| EMF intern pools | cold | 0.0, 104 | 0.0, 106 | 0.0, 107 | −0.1, 109 |
| `M_metadata` | evicted | −1.4, **182** | −1.4, 171 | −0.1, 4 | −0.1, 4 |
| `heap_used` | evicted | −1.5, **1,009** | 15.5, 955 | −0.3, 834 | 16.8, 790 |

**What grows with N is the partition count, not the object count, under `SHARDED`.** Every term's
per-object coefficient is zero within a byte. Each branch partition costs about 900 B of heap at
`cold`:

- a stub of about 490 B;
- the root's own entries for it, about 155 B;
- EMF's intern pools, about 105 B;
- about 150 B of runtime growth that no term owns.

At 1,000 objects a partition, Tessera at 10⁶ objects holds 6.1 MiB at `cold`. At 10 objects a
partition it holds 80 MiB.

**Under `ROOT` there is also a per-object term, about 17 B an object.** The root holds the writers,
and each writer keeps a proxy for every book it wrote, so the root's stubs grow with the books, not
only with the branches. This is the hub policy's cost, as the plan predicted, and the hand-split pays
it equally.

**Tessera's own metadata is per partition too.** It is about 170–180 B per partition after the eviction
pass. That figure holds once the session has touched all 256 sidecar shards: at s = 10, W = 570 touches
every shard. With fewer partitions touched it is proportionally less (55–73 B at s = 89, W = 64, in the
first run). It is about a fifth of the heap's per-partition cost, and the hand-split has no equivalent:
4 B per partition, its LRU.

## The eviction fix, confirmed

`M_resident.evicted_subtree` is 0 in every cell; in the first run it was 1.84 MiB after 64 evictions.
Tessera's `M_application` at R = 1,000 is now 0.74 MiB at every N, the same as the hand-split's. The
held books are attributed to the application again, rather than hidden inside retained trees.

## For the paper

Under `SHARDED`, Tessera's heap at fixed W is constant in the number of objects and linear in the
number of partitions, at about 1 KB per partition after an eviction pass. Of that, about 80% is
EMF's: the cost of proxy-based cross-resource references, which the hand-split pays to within 2%. The
claim that memory tracks the working set holds per partition, not per object. Partition size is
the lever: at 89 objects a partition, the per-partition cost amounts to about 11 B per object, against
the monolith's 338.
