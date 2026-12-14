<!-- SPDX-License-Identifier: EPL-2.0 -->

# T1: more location-index shards, 2026-12-14

Raw output behind [the follow-up in the experiment
plan](../../../experiment-plan.md#follow-up-t1-more-location-index-shards), the test of the whitepaper's theory T1. Exploratory: on a 4-core cloud machine, on `main` at `42be5e4` (2.2.0's
code) with a scratch switch for the location index's shard count, `SHARDED`, plain access, Tessera with the EMF
bookkeeping and XMI sidecars, the full profile's equal heap (`-Xms1g -Xmx1g`, G1).

| Directory or file | What | How |
|---|---|---|
| `save-256/`, `save-4096/` | `update-save`, change kind A, k = 1, cold open, at 10,027 and 1,000,051 objects, 3 forks of 20 iterations each, with 256 and 4,096 location-index shards | runner output: `--experiment update-save --only change=A --only p.changes=1 --only p.session=cold_open --only hub=sharded --only size=10027,1000051 --mode tessera --forks 3` |
| `read-256/`, `read-4096/` | The partition-size sweep's read phase at 10 objects a partition, at 9,997 and 999,996 objects, 3 forks | runner output: `--experiment partition-size-sweep --only p.phase=read --only per_partition=10 --only hub=sharded --only locality=medium --only size=9997,999996 --mode tessera --forks 3` |
| `shard-files.txt` | The location-index shard files in each run's kept work directory, counted by the length of their names | `find` over the prepared stores |
| `location-shards.patch.txt` | The scratch switch, in `ShardedSidecar` | applied for these runs only, never committed |

Every run passed `--jvm-arg -Xms1g --jvm-arg -Xmx1g --jvm-arg -XX:+UseG1GC --jvm-arg -XX:+ExitOnOutOfMemoryError
--jvm-arg -Dscratch.locationShards=N` and `--large-jvm-arg -Xmx6g --large-jvm-arg -XX:+UseG1GC --large-jvm-arg
-Dscratch.locationShards=N`, so that the forks that prepare the models and those that measure them agree on the
layout. `shard-files.txt` confirms it: two-digit shard names in the 256-shard stores, three-digit in the 4,096-shard
ones (fewer than 2 × N files where a model has fewer partitions than shards). The run IDs end in `-dirty` because the
switch sat in the tree.

**A first attempt was discarded.** It passed the switch with `--jvm-arg` only; the runner gives prepare forks the
large-heap flags instead, so those models were written with 256 shards and the 4,096-shard forks looked up shard
files that did not exist. Its save wrote 964 bytes of sidecar a save (an entry written afresh), which gave it away.
Those runs are not kept. The switch's tests: 234 of 236 sidecar, location, move and equivalence tests passed with
4,096 shards; the two that failed assert two-digit shard names.
