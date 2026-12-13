<!-- SPDX-License-Identifier: EPL-2.0 -->

# Tessera's save-time overhead against the hand-split, 2026-12-13

Raw output behind
[the follow-up in the experiment plan](../../../experiment-plan.md#follow-up-tesseras-save-time-overhead)
and [the proposal](../../../proposal-save-location-check.md). Exploratory: on a 4-core cloud machine, not the
confirmatory workstation; the ratios, not the times, are what carry over.

Every run is the confirmatory runs' H2 primary cell: `update-save`, change kind A, k = 1, cold open, hub policy
`SHARDED`, plain access, the equal 1 GiB heap, Tessera with the EMF bookkeeping and XMI sidecars, at 10,027 and
1,000,051 objects, 2 forks a configuration, on `main` at `9c73c81` (2.1.0's library code). The three directories are
runner output, as written:

| Directory | What | How |
|---|---|---|
| `profiled/` | Tessera and the hand-split, each fork under Java Flight Recorder | `--jvm-arg -XX:StartFlightRecording=filename=DIR/fork-%p.jfr,settings=fine.jfc`, `fine.jfc` from `jfr configure --input profile jdk.ExecutionSample#period=1ms` |
| `as-is/` | Tessera, unchanged | the same cell, without the recorder |
| `check-skipped/` | Tessera with the save's location check skipped | a scratch patch, below, with `--jvm-arg -Dhack.trustUnloaded=true` |

`as-is/` and `check-skipped/` ran from a worktree holding the patch, so their run IDs end in `-dirty`; `as-is/` ran it
with the flag off, which leaves the code's behaviour as on `main`.

`profile.txt` is `tools/research/save_profile.py` over the `profiled/` recordings, grouped by configuration. The
recordings (8 files, 9 MB) are not kept, as heap dumps are not.

**The scratch patch** (not committed) made one condition of `DefaultPartitionManager.currentLocation` true when the
flag is set, so a reference into a partition that is not loaded is written as it stands, without asking the location
index:

```diff
-            } else if (locationIndex.objectsOf(named).contains(objectId)) {
+            } else if (Boolean.getBoolean("hack.trustUnloaded") || locationIndex.objectsOf(named).contains(objectId)) {
```

It is not a fix: the check is what corrects a stored reference to an object that has since moved.

**Shard reads.** A recording of every file read inside the save (`jdk.FileRead#threshold=0ms`, one fork a size, not
kept) showed each cold-open save reading four sidecar shards: three of the location index (the written partition's,
and those of the two partitions its references point into) and one of the reverse-reference index.

| `save_time`, median | 10,027 objects | 1,000,051 objects |
|---|--:|--:|
| Tessera, `profiled/` | 4.88 ms | 6.65 ms |
| Hand-split, `profiled/` | 1.26 ms | 1.10 ms |
| Tessera, `as-is/` | 4.95 ms | 6.43 ms |
| Tessera, `check-skipped/` | 2.94 ms | 2.98 ms |
