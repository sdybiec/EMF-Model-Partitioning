<!-- SPDX-License-Identifier: EPL-2.0 -->

# Read latency and heap per partition at small partitions, 2026-12-14

Raw output behind [the
follow-up](../../../experiment-plan.md#follow-up-read-latency-and-heap-at-small-partitions) in the experiment plan.
Exploratory: on a 4-core cloud machine, not the confirmatory workstation, on `main` at `3a69d1f` (2.1.0 with the
memory fixes of #156, #157 and #158), single or paired forks; the ratios and what the dumps hold carry over, not the
times. Every run is `SHARDED`, plain access, partitions of 10 objects, Tessera with the EMF bookkeeping and XMI
sidecars.

| Directory or file | What | How |
|---|---|---|
| `read-latency/` | The partition-size sweep's read phase at 10 objects a partition, N = 10⁴ and 10⁶, Tessera and the hand-split, 2 forks each, every fork under Java Flight Recorder | runner output, as written: `--experiment partition-size-sweep --only p.phase=read --only per_partition=10 --only hub=sharded --only locality=medium --only size=9997,999996 --forks 2 --jvm-arg -XX:StartFlightRecording=...,settings=fine.jfc`, `fine.jfc` from `jfr configure --input profile jdk.ExecutionSample#period=1ms` |
| `read-profile.txt` | Where the timed reads' CPU samples go | `read_split.py.txt` and `read_profile.py.txt` over the recordings (8 files, 5 MB, not kept) |
| `heap-1e5/` | The heap-breakdown cell at 10 objects a partition, N = 10⁵, W = 570, R = 0, Tessera and the hand-split, 1 fork each | runner output: `--experiment heap-breakdown --only size=100004 --only per_partition=10 --only hub=sharded --only r=0 --forks 1`, with `HEAP_BREAKDOWN_KEEP_DUMPS` set |
| `heap-1e6/` | The same cell at N = 10⁶, Tessera only | as above, `--only size=999996` |
| `heap-findings.csv` | What the kept dumps hold: terms and details by `HeapBreakdown`, the class histogram of Tessera's dump minus the hand-split's at 10⁵ (`ScratchHisto`), the owners of the sidecar shards and of the treeified hash buckets (`ScratchHisto --owners`), and a smaller working set (W = 8) on `main` and on v2.0.1 | the dumps (about 60 and 190 MB) are not kept, as heap dumps are not |
| `ScratchMemoryDump.java.txt`, `ScratchHisto.java.txt` | The scratch harness and histogram tool, as run (never committed as code) | `-Dworkload=touch` opens a model cold and reads W branches, as the read mix does |

The heap runs' IDs end in `-dirty` because the two scratch sources sat untracked in the tree while they ran; their
`environment.json` lists them as the only dirty paths. Tessera's code was `main`'s.

**Fork order.** The recordings were matched to configurations by fork order (the runner's log against the forks'
process IDs): Tessera at 10⁴, PIDs 1320 and 1349; at 10⁶, 1436 and 1500; the hand-split at 10⁴, 1408 and 1471; at
10⁶, 1377 and 1530.
