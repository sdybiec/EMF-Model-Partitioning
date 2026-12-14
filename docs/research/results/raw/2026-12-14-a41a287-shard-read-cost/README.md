<!-- SPDX-License-Identifier: EPL-2.0 -->

# What one shard read costs, and the catalog lookup on a first load, 2026-12-14

Raw output behind [the follow-up in the experiment
plan](../../../experiment-plan.md#follow-up-read-latency-and-heap-at-small-partitions) and step 0 of [the save-time
proposal](../../../proposal-save-location-check.md). Exploratory: on a 4-core cloud machine, on `main` at `a41a287`,
`SHARDED`, plain access, Tessera with the EMF bookkeeping and XMI sidecars. The ratios carry over, not the times.

| File or directory | What | How |
|---|---|---|
| `shard-timing.txt` | Cold reads of single catalog and location-index shards, at 10⁴, 10⁵ and 10⁶ objects with partitions of 89, and at 10⁵ and 10⁶ with partitions of 10 | `ShardRead.java.txt` and `ShardTiming.java.txt`, run against prepared models outside the runner |
| `holder-off/`, `holder-on/` | The partition-size sweep's read phase at 10 objects a partition, N = 10⁴ and 10⁶, Tessera, 3 forks each: as on `main`, and with a first-loaded partition's model taken from the partition holding its root instead of the catalog | runner output: `--experiment partition-size-sweep --only p.phase=read --only per_partition=10 --only hub=sharded --only locality=medium --only size=9997,999996 --mode tessera --forks 3`, with `--jvm-arg -Dscratch.holderModel=false` or `true` |
| `holder-on-profiled/`, `holder-on-profile.txt` | The same cell at 10⁶ with the switch on, 2 forks under Java Flight Recorder, and where its samples go | as in `../2026-12-14-3a69d1f-read-latency-heap/`; the recordings are not kept |
| `holder-model.patch.txt` | The scratch switch, in `DefaultPartitionManager.onPartitionLoaded` | applied for these runs only, never committed |
| `SidecarSize.java.txt` | The tool behind the memory table of [the sidecar shards guide](../../../../sidecars.md) | Tessera's estimate after a full walk |

**How a shard is timed.** A fresh manager opens the model cold. One partition is taken from each catalog shard
file; the first half are read as warm-up, then each of the other half is read once and timed:
`PartitionCatalog.modelIdOf` for a catalog shard, `LocationIndex.readEntry` for a location-index shard. Each read
is the first of its shard in that manager, so it opens, parses and checks the whole shard; the page cache is warm.
Three rounds, each with a fresh manager; round 0 is warm-up. The `FIRST` lines are round 0's first 20 reads, from a
second invocation: Java has not yet compiled the code they run. In each JVM the catalog reads come first, so the
location-index `FIRST` reads are a little warmer than the catalog's.

**The runs with the switch** carry run IDs ending in `-dirty`: the switch sat in the tree while they ran
(`environment.json` lists the file). With it off, `holder-off/`, the code behaves as `main`'s. Both full suites
also passed with the switch on (746 plain and 789 under EMF Transaction, run with `-DargLine` setting it); their
logs are not kept. The switch also logged every first load where the holder's model and the catalog's differed:
none did.
