<!-- SPDX-License-Identifier: EPL-2.0 -->

# Research: experiments and results

This folder holds the evidence behind Tessera's central claim: the cost of ordinary EMF operations
tracks the working set, not the model's size.

- [`experiment-plan.md`](experiment-plan.md): what is tested and how. It covers the hypotheses,
  workstreams, guardrails and threats to validity, and serves as the pre-registration.
- `results/raw/<date>-<short-commit>/`: raw output of full runs, written by the runner and never edited
  by hand.

## Running experiments

The runner is workstream 2 of the plan. Its code is in
[`src/experiments/java`](../../src/experiments/java/com/humanfactor/emf/partitioning/benchmark/runner/ExperimentRunner.java)
and builds as **test** code: it compiles with every `mvn test`, always measures the commit it was
built from, and never reaches the published jar. It adds no dependencies.

```bash
# Smoke: tiny models, 1 fork, well under a minute. Writes under target/experiments/raw/.
mvn -q -Pexperiments test-compile exec:exec

# Full: the plan's sizes and 5 forks per configuration. Writes under docs/research/results/raw/.
mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=full

# Options go in experiment.args, for example:
mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=full \
    -Dexperiment.args="--forks 10 --jvm-arg -Xms8g --jvm-arg -Xmx8g --jvm-arg -XX:+UseG1GC"
```

The smoke profile also runs as a unit test (`ExperimentRunnerSmokeTest`) in every `mvn test`, so CI
catches a broken runner. That test writes only to a temporary directory.

| Option | Meaning | Default |
|---|---|---|
| `--experiment NAME` | Run only this experiment; repeatable | all (today: `cold-start`) |
| `--forks N` | Forks per configuration | smoke 1, full 5 |
| `--warmup N` | Unrecorded iterations per fork | the experiment's (cold start: 0) |
| `--iterations N` | Recorded iterations per fork | the experiment's (cold start: 1) |
| `--seed N` | Run seed; the order, bootstrap and data seeds derive from it | 1 |
| `--jvm-arg ARG` | A JVM flag for the forks; repeatable; **replaces** the profile's flags | smoke `-Xms256m -Xmx256m -XX:+UseG1GC`; full `-Xms4g -Xmx4g -XX:+UseG1GC` |
| `--timeout SECONDS` | Wall-clock limit per fork | smoke 120, full 3600 |
| `--out DIR` | Where the run directory is created | smoke `target/experiments/raw`, full `docs/research/results/raw` |
| `--work DIR` | Scratch space for prepared models and fork logs | `target/experiments/work` |
| `--allow-dirty` | Run the full profile from a dirty working tree | off |
| `--keep-work` | Keep the scratch directory and fork logs | off |

**Dirty trees.** The full profile refuses to run when the working tree is dirty and exits with
status 2, listing the changed paths. "Dirty" means any change to a tracked file, or any untracked
file, outside `docs/research/results/` and `target/`. A tree whose state cannot be determined (no git)
counts as dirty. With `--allow-dirty` the run goes ahead, its directory name ends in `-dirty`, and
`environment.json` records `"dirty_override": true` and the dirty paths.

**Exit status.** 0 means every fork succeeded. 1 means at least one fork failed; the results are
still written, with the failures listed. 2 means a usage error or a refused run.

## How a run works

1. **Prepare.** For every configuration, one forked JVM builds the model and writes it to a cache
   directory. This is never timed.
2. **Measure.** For every configuration and fork, a fresh JVM copies the prepared model for each
   iteration and runs the scenario: warmup iterations first (discarded), then measured iterations
   (each one recorded). Forks run in a shuffled order from the order seed, so drift during a run falls
   on all configurations alike. Nothing from one fork (heap contents, JIT state, loaded classes) can
   reach another.
3. **Write.** The runner writes the run directory and deletes its scratch space.

Forks get exactly the configured JVM flags. `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS` and
`JDK_JAVA_OPTIONS` are removed from their environment, and `environment.json` names any it removed.
`-XX:+DisableExplicitGC` and `-XX:+ExplicitGCInvokesConcurrent` are refused, because the memory method
depends on `System.gc()`.

**Microbenchmarks.** Small-update save and reference-hop cost will run under JMH, in a Maven profile
that is not built yet, with JMH's per-iteration results converted into the same CSV.

## Output

Each run writes `<out>/<YYYY-MM-DD>-<short-commit>[-dirty][-N]/`. The date is UTC, and `-N`
distinguishes several runs of one commit on one day.

### `measurements.csv`

One row per metric per measured iteration per fork. This is the raw data. Never edit it.

| Column | Meaning |
|---|---|
| `experiment` | Scenario name, e.g. `cold-start` |
| `mode` | `monolith`, `hand-split` or `tessera` |
| `model_size_objects` | Total objects in the model |
| `granularity` | Partition granularity: `none` for the monolith, `coarse` for one partition per branch |
| `eviction_budget` | Resident-partition budget; empty where no eviction applies |
| `fork` | Fork number, from 1 |
| `iteration` | Measured iteration within the fork, from 1 |
| `metric` | Metric name (below) |
| `value` | The value; integers without a fraction, others to at most 3 decimals |
| `unit` | `ns`, `ms`, `bytes`, `count` or `flag` |

**Cold-start metrics.**

| Metric | Unit | Meaning |
|---|---|---|
| `open_first_access_time` | ns | Open the model and read one book's title |
| `heap_used_before`, `heap_used_after` | bytes | Settled heap before and after the operation |
| `heap_retained_delta` | bytes | `heap_used_after − heap_used_before`: heap the opened model retains |
| `heap_settle_rounds_before`, `heap_settle_rounds_after` | count | GC rounds the settle took |
| `heap_settled` | flag | 1 if both readings settled, 0 if either hit the round limit |
| `gc_pause_count`, `gc_pause_time` | count, ms | Pause collections during the operation |
| `gc_concurrent_count`, `gc_concurrent_time` | count, ms | Concurrent-cycle collections during the operation |
| `rss_before`, `rss_after`, `rss_peak` | bytes | Process resident set and its high-water mark (Linux only; omitted elsewhere) |

### `summary.csv`

One row per configuration (`experiment`, `mode`, `model_size_objects`, `granularity`,
`eviction_budget`) and metric (`metric`, `unit`), pooling every measured iteration of every fork.
Columns:

- `count`, `median`, `p25`, `p75`, `min`, `max`;
- `ci95_low` and `ci95_high`: a 95% confidence interval for the median.

Quantiles interpolate linearly between order statistics (Hyndman–Fan type 7, the default in R and
NumPy). The interval is a **percentile bootstrap**: 10,000 resamples with replacement from a recorded
seed, taking the 2.5th and 97.5th percentiles of the resampled medians. With few values it is coarse:
with five, the resampled medians can only take observed values, so use 10 or more forks for numbers
you intend to publish. With one value, the interval is that value.

### `environment.json`

Written once per run. It records:

- **Run:** run ID, profile, start and end time (UTC).
- **`git`:** commit and short commit, `dirty`, `dirty_override` and the dirty paths.
- **`seeds`:** run, order, bootstrap and data.
- **`jdk`:** vendor, version and VM.
- **`jvm`:**
  - the requested and the forks' actual flags, and whether every fork had the same;
  - `-Xms`, `-Xmx`, the GC chosen and the collectors;
  - maximum heap, and the environment variables removed.
- **`host`:** CPU model, logical processors, total RAM, OS, version and release.
- **`storage`:** filesystem type of the work directory and of the results directory.
- **`software`:** EMF bundle versions read from the jars on the class path, and the Tessera version.
- **`memory_method`:** the method used, and where RSS came from.
- **`runner`:** experiments, configurations, forks, timeout and outcome counts.

It never contains a host name, a user name or an absolute path.

### `failures.csv` and `sha256.csv`

`failures.csv` lists every prepare or measure fork that exited non-zero or timed out, with its
configuration, phase, exit code (−1 for a timeout) and the last line of its output. It holds only a
header when nothing failed. `sha256.csv` holds the SHA-256 of the four other files.

## Memory method and its limits

Each memory reading is taken the same way:

1. **Settle the heap.** Call `System.gc()`, pause 50 ms, and read heap used from `MemoryMXBean`.
   Repeat until two consecutive readings each differ from the one before by at most 1% or 256 KiB
   (whichever is larger), for at most 10 rounds. The rounds taken, and whether it settled, are
   recorded.
2. **GC activity over the measured operation.** Collection counts and accumulated times come from each
   `GarbageCollectorMXBean`, snapshotted before and after the operation and subtracted. The settling
   collections happen outside that window, so they are not counted. Collectors whose name contains
   "Concurrent" or "Cycles" (G1's `G1 Concurrent GC`, ZGC's `ZGC Cycles`) are reported separately from
   pause collectors.
3. **Process memory.** `VmRSS` and `VmHWM` from `/proc/self/status`, before and after the operation.

Limits to keep in mind when reading the numbers:

- **`System.gc()` is a request.** HotSpot honours it with a full collection unless explicit GC is
  disabled or made concurrent. The runner refuses those flags, but another JVM may behave differently.
  `heap_settled` = 0 flags a reading that never stabilised.
- **Settled heap is the live set after a collection, not the peak.** Garbage created and collected
  during the operation never shows. Peak occupancy is not measured here; the plan's minimum-heap
  measurement is the cross-check.
- **Small differences are noise.** Heap used is not exact to the byte. Under G1 a humongous object
  occupies whole regions, and the runner's own allocations between readings are included. Differences
  of a few hundred KiB are therefore not meaningful at small model sizes, and the smoke profile's
  numbers are for checking the pipeline, not for interpretation. Compare configurations through the
  spread across forks, not through single readings.
- **The baseline is not zero.** `heap_used_before` includes the JVM, the metamodel and the runner. Use
  `heap_retained_delta` for the model's own footprint.
- **GC time is collector time, not pause time.** `getCollectionTime()` is the collector's accumulated
  elapsed time. For pause collectors that is close to pause time; for concurrent collectors it
  overlaps with application work. Neither breaks pauses down by phase.
- **RSS includes everything else.** Native memory, metaspace, code cache, thread stacks and committed
  but unused heap all count, so RSS is context, not a model measurement. It is Linux-only here. Flags
  that pre-touch the heap (`-XX:+AlwaysPreTouch`) make RSS track the heap size and should not be used
  when RSS matters.
- **The OS page cache is not controlled.** A cold open reads files the page cache may already hold from
  the prepare step. `environment.json` records the filesystem type but not the cache state.

## Adding an experiment

Implement `runner.Scenario`, with:

- `name()`;
- `configurations(profile)`, the design points for each profile;
- `prepare(...)`: build and persist, not timed;
- `measure(...)`: run once and record metrics.

Then register the scenario in `runner.Scenarios`. A scenario that needs package-private benchmark
classes, like `ColdStartScenario`, lives in the `benchmark` package under `src/experiments/java`.
