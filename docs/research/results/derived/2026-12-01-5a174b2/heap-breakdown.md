<!-- SPDX-License-Identifier: EPL-2.0 -->

# Heap breakdown, first full-size run (workstream 4)

**Run:** `results/raw/2026-12-01-5a174b2/`, the `heap-breakdown` experiment at the full profile's sizes
with **one fork per cell** (`--forks 1`; the plan's 3 are for the confirmatory run). Commit `5a174b2`,
clean tree. Run in a 4-core cloud container, 14 GiB, JDK 21, G1, 12 GiB heap; prepare and measure took
about 25 minutes. Heap dumps are deterministic up to allocation order, so one fork shows the shape;
the confirmatory run adds the spread.

**Design:** Tessera and the hand-split; N ≈ 10⁴, 10⁵, 10⁶, 3·10⁶ objects; one partition per branch of
89 objects, so P ≈ N / 89; W = 64 hot branches, B = 65 partitions (the root counts); R ∈ {0, 1,000}
objects held; hub policies `ROOT` and `SHARDED` (writer regions of 16 branches). Checkpoints: `cold`
(the root open), `touched` (the W hot branches read), `evicted` (W further branches read; the 10⁴ model
has 112 branches, so 48). Full tables: `heap-breakdown-report.txt`; every median and slope:
`heap-breakdown.csv` (both from `tools/heap_breakdown_report.py`).

## Answer: what grows with N at fixed W

| Term | Grows with N? | Evidence (R = 0) |
|---|---|---|
| `M_runtime` | **Flat** | 5.21 MiB (hand-split), 5.25 MiB (Tessera) at every N |
| `M_resident.stubs` | **Yes, linearly** (slope 1.00 at `cold`), in **both modes** | `SHARDED`: 0.05 → 0.52 → 5.2 → 15.6 MiB; `ROOT`: 0.20 → 2.1 → 20.8 → 62.2 MiB |
| `M_resident.objects` | Hot set flat; the **root partition grows linearly** | `cold` (root only): 0.02 → 1.6 → 5.0 MiB (`SHARDED`, 10⁴ → 10⁶ → 3·10⁶); the 64 touched branches add a flat ≈ 2.2 MiB |
| `M_metadata`, Tessera | **Yes, roughly linearly once warm**, from the sidecar shards | `SHARDED`, `touched`: 0.04 → 0.06 → 0.38 → 1.03 MiB; `evicted`: 0.13 → 0.22 → 0.78 → 2.02 MiB. Almost all `ShardedSidecar` |
| `M_metadata`, hand-split | Flat | 0.1 MiB (its LRU and the unloaded resources' handles) |
| `M_resident.evicted_subtree`, Tessera | Flat in N; **grows with partitions evicted** | 1.84 MiB at every N ≥ 10⁵, after 64 evictions; 0 for the hand-split |
| `M_application` | Flat in N | Hand-split, R = 1,000: 0.74 MiB at every N. Tessera: 0.005 MiB, because the held objects stay inside the evicted trees Tessera retains (next section) |
| EMF intern pools (in runtime, `dump_intern_pools`) | **Yes, linearly** (slope 0.74 over the range, 1.0 from 10⁶ to 3·10⁶) | 1.1 MiB at 10⁶, 3.4–3.5 MiB at 3·10⁶, in both modes |

**Plainly: the proxy stubs grow linearly with model size, and so does Tessera's metadata.**

- **Stubs.** At fixed partition size, the stub count is a fixed multiple of P, so of N. It is 1.05 stubs
  per branch partition under `SHARDED` (one per child partition, plus the writer regions) and 9.0 under
  `ROOT` (the root's writers hold proxies into the branches). The per-partition cost does not change
  with N:

    | Per branch partition, at `cold` (10⁶ and 3·10⁶ agree within 1%) | `SHARDED` | `ROOT` |
    |---|---|---|
    | Stubs (proxy objects and the partition URIs they share) | 477–486 B | 1,928–1,938 B |
    | Root partition's own objects and ID-map entries | 152–154 B | 183–189 B |
    | EMF's URI and string intern pools | 107–109 B | 103–105 B |
    | **Total** | **≈ 740 B** | **≈ 2,220 B** |

    This accounts for the early signal against H1 in the second pilot, which measured 753 B per
    partition under `SHARDED` and 2,273 B under `ROOT`. **The hand-split pays the same**, within 2%: it is
    the cost of EMF's proxy-based cross-resource references, not of Tessera's own structures. At 3·10⁶
    objects under `SHARDED` it is 25 MiB, against about 2.2 MiB for the 64 hot branches.

- **Tessera's metadata.** The reverse-reference index and the catalog are each split into 256 fixed
  shards by key hash (`ShardedSidecar.SHARD_COUNT`), each holding about P / 256 partitions' entries.
  Touching W partitions loads up to W distinct shards per sidecar, so the resident metadata is about
  min(W, 256) × P / 256 entries: linear in N at fixed W. Shards stay loaded after their partitions are
  evicted, so it also grows over the session, towards the whole catalog and index (the class's own
  comment estimates 48 B per partition per sidecar). Measured: 55–73 B per branch partition at
  `evicted`, about a tenth of the stub cost. It is Tessera's only metadata term that grows with N; the
  registry and `DefaultPartition` objects are flat at fixed W.

## Tessera retains evicted partitions

> **Fixed after this run.** The cause turned out to be narrower than first written below: Tessera
> already swaps an empty proxy into the parent's list on unload (`ManagedResource.doUnload`), but the
> swap missed for a model reopened from disk whose containment has a container reference as its
> opposite (`parentBranch` here). Each branch file saves that reference as an `href`, so a loaded
> branch's container is a proxy for the root, not the live root whose list holds it, and EMF's unload
> clears it before the swap. The fix finds the live parent first; see the plan's decision log. This
> run's `evicted_subtree` numbers are from before the fix.

An evicted partition's objects stay on the heap in Tessera, not in the hand-split:
`M_resident.evicted_subtree` is 1.84 MiB after 64 evictions at every N from 10⁵ up, which is 29 KiB per
evicted branch, about what a loaded branch takes. EMF's `Resource.unload()` turns each object of the
resource into a proxy *in place*, contents included, and the parent partition's containment list still
held the old branch root, so the whole proxified tree stayed reachable until that branch was next
accessed and the proxy resolved. The hand-split swaps a fresh, empty proxy into the parent's list and
the tree is collected.

This does not grow with N at fixed W, but it grows with every partition evicted and not touched again,
up to the size of the model: **eviction did not bound Tessera's heap.** A session that touched every
partition once ended holding the proxified whole model.

The same mechanism hides the application term. In Tessera, the R = 1,000 books the application holds
are inside the retained trees, so the dominator analysis does not give them to `M_application`. At
R = 1,000 the evicted subtree is 1.49 MiB and the stubs are 0.49 MiB larger than at R = 0 (`SHARDED`,
10⁶): the held books, proxies now, count as stubs.

## The residual

`M_residual` is the settled heap less `M_runtime` and the three terms. It is within 10% of the settled
heap in 73 of 96 checkpoint cells. The other 23 are at 10⁶ and 3·10⁶, up to 18% (hand-split, `SHARDED`,
3·10⁶, `evicted`). Most of it is **EMF's global intern pools**: `URI`'s pool and `CommonUtil`'s
string pool. Their tables grow with the distinct URIs and strings interned, so with the stubs, but no
model object dominates them, so they stay in the runtime term. They are recorded as
`dump_intern_pools`. Without them, the residual is at most 8.4% in every cell. The rest is a constant
1.4 MiB gap between the settled `MemoryMXBean` reading and the dump's live objects, present in
`M_runtime` too (so it cancels), plus runtime growth not attributed.

Two analyser rules were settled by this run, both logged in `deviations.md`:

- A `URI` no single object dominates counts as `M_resident.stubs`. It is a partition's base URI,
  shared by every stub pointing into that partition. The first full run left it in runtime: 1.8 MiB at
  10⁶ under `ROOT`.
- The intern pools are reported, not reassigned.

## Against H1

At fixed W and B, Tessera's heap grows with N. Under `SHARDED`, the hub policy H1 is stated for, it
goes from 13.8 MiB at 10⁶ to 31.3 MiB at 3·10⁶ cold, and from 7.9 MiB at 10⁴ to 16.7 MiB at 10⁶
touched. That is 2.1×, beyond the 1.5× rule. The plan's prediction for term 2 ("does not grow with N at
fixed P") holds only trivially: at a fixed partition size, P grows with N.

What this bounds, for the paper:

- Partitioning at a fixed granularity cannot make memory independent of N. It replaces about 340 B per
  object (the monolith, second pilot) with about 740 B per *partition* (8.3 B per object at 89 objects
  a partition, a 40× reduction). The reduction scales with partition size.
- That per-partition term is EMF's (stubs, the root's ID map, the intern pools), shared with any
  proxy-based split. Tessera adds the sidecar shards, about a tenth of it, and the retained evicted
  trees, a defect since fixed.

The confirmatory design should report the per-partition slope as a primary outcome rather than
expect flatness. It should also vary the partition size at a fixed N, to separate the N term from the
P term.
