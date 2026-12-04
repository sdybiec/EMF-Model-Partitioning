<!-- SPDX-License-Identifier: EPL-2.0 -->

# Bookkeeping hot paths, 2026-12-04

Raw output behind [section 14 of the design review](../../../design-review.md#14-where-the-bookkeeping-is-hot-2026-12-04).
Not runner output: each is one session in one JVM.

| File | What | How |
|---|---|---|
| `session.txt` | each phase's time | `BookkeepingHotPaths 100000 64`, on `3405d3b` with this commit's program |
| `profile.txt` | where the session's time goes | the same run under Java Flight Recorder, sampling every millisecond (`-XX:StartFlightRecording=filename=session.jfr,jdk.ExecutionSample#period=1ms`), then `jfr print --events jdk.ExecutionSample --stack-depth 200 session.jfr > samples.txt` and `python3 tools/research/bookkeeping_profile.py samples.txt` |
| `counts.txt` | how often each phase reads and writes each bookkeeping record | the same session on a build with counters added, see below |

The recording (1.7 MB) is not kept, as heap dumps are not.

**The counters** were a scratch patch to the library on `c68724f`, not committed. `main` changed nothing in
the library between `c68724f` and `3405d3b`. Each count is one call of:

- `PartitionRegistry`: `add`, `remove`, `rekeyRoot`, `byId`, `byResource`, `byRoot`, `all`;
- `DefaultPartition`: `moveTo` (by the state moved to), `state`;
- `PartitionCatalog`: `put`, `remove`, `modelIdOf` (as `get`), `partitionsOf`;
- `LocationIndex`: `setPartitionObjects` (as `set`, with `set.objects` adding the number of objects),
  `removePartition`, `objectsOf`, `partitionOf`;
- `ReverseReferenceIndex`: `setPartitionTargets` (as `set`, with `set.targets` adding the number of
  targets), `removePartition`, `mergeInto`, `referrers`, `targetsOf`;
- `ShardedSidecar`: `get`, `put`, and each shard file read and written, by sidecar;
- `DefaultEvictionManager`: `touch` (LRU), `pin`, `unpin`, `hold`, `onAdmission`, `evictToTarget` (as a pass),
  `evict`;
- `DefaultPartitionManager`: `onPartitionLoaded`, `recordNestedPartitions`, `containingPartitionOf`, and every
  put to the containing-partition hints;
- `DefaultMaintenanceCore.onDelta`, by the kind of delta;
- `NotificationDeltaSource.notifyChanged`, every EMF notification the maintenance adapter receives.

The counted build ran the same session, but before the program's timings were added, so its phases are
labelled slightly differently.

**Machine.** A cloud VM: 4 cores of an Intel Xeon at 2.10 GHz, 15 GB, Linux, OpenJDK 21.0.13. Another
Maven test run used other cores throughout, so the times carry its noise. The counts do not, and the
profile's shares moved by at most two points between two runs.
