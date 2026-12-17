<!-- SPDX-License-Identifier: EPL-2.0 -->

# Research: experiments and results

This folder holds the evidence behind Tessera's central claim: the cost of ordinary EMF operations
tracks the working set, not the model's size.

- [`experiment-plan.md`](experiment-plan.md): what is tested and how. It covers the hypotheses,
  workstreams, guardrails and threats to validity, and serves as the pre-registration.
- [`design-review.md`](design-review.md): why fixes to partitions, proxies and eviction keep adding code,
  the state and rules behind them, and the redesigns recommended.
- [`bookkeeping-formats.md`](bookkeeping-formats.md): what persisting Tessera's bookkeeping in EMF's own
  formats would cost, and dynamic EMF against generated classes, for
  [ADR 0015](../adr/0015-bookkeeping-as-an-emf-model.md).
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

# Smoke in both access modes, plain and EMF Transaction:
mvn -q -Pexperiments,emf-transaction test-compile exec:exec

# Full: the plan's sizes and fork counts, in both access modes. Writes under docs/research/results/raw/.
mvn -q -Pexperiments,emf-transaction test-compile exec:exec -Dexperiment.profile=full

# Options go in experiment.args, for example a 32 GB host's large heap:
mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=full \
    -Dexperiment.args="--large-jvm-arg -Xms24g --large-jvm-arg -Xmx24g --large-jvm-arg -XX:+UseG1GC --large-jvm-arg -XX:+ExitOnOutOfMemoryError"

# Add the jmh profile to include the JMH microbenchmarks (or run only them):
mvn -q -Pexperiments,jmh test-compile exec:exec
mvn -q -Pexperiments,jmh test-compile exec:exec \
    -Dexperiment.args="--experiment small-update --experiment reference-hop"
```

The smoke profile also runs as unit tests (`ExperimentRunnerSmokeTest`) in every `mvn test`, so CI
catches a broken runner or scenario:

- one test checks cold start's outputs in detail;
- one runs the other five scenarios, and checks that each produced rows in all three modes, and the
  monolith at both heaps;
- one runs cold start at a 4 MiB equal heap and checks that the forks that ran out of heap are
  recorded in `failures.csv` as `OutOfMemoryError` with their heap, while the large-heap monolith
  completes.

Together they take about two minutes and write only to a temporary directory. Under
`-Pemf-transaction`, as CI runs them too, every scenario also runs in its EMF Transaction arm, which
about doubles their time.

**Access modes.** The performance scenarios (workstreams 1–4) run each cell twice, side by side, once
per access mode, the `access_mode` column (spec §12.4):

- `plain`: the workload reaches the model directly, as plain EMF code does.
- `emf_transaction`: the workload runs in an EMF Transaction editing domain over the model's resource
  set, in every mode. The monolith and the hand-split get EMF Transaction's own domain; Tessera gets
  the domain of its `EmfTransactionModelAccessStrategy`. Each read runs in a read transaction of its
  own (`runExclusive`): each of `cold-random-read`'s and `eviction-budget`'s reads, each `read-mix`
  operation, cold start's first access, each branch `heap-breakdown` touches. Each edit is a
  `RecordingCommand` on the domain's command stack, recording undo, as an application's edits are
  (`update-save`). EMF Validation is off on commit in every mode, as the scenarios register no
  constraints. The monolith and the hand-split open and save in a read transaction. Tessera opens with
  `attachModel` and saves with `save()`, which run their own transactions.

    The partition-size sweep's persist phase, the initial partitioning, runs with plain access only.
    Both modes of a cell measure one prepared model.

    Plain access needs nothing. EMF Transaction needs `-Pemf-transaction`. A **full** run measures
    both, and the runner refuses to start it, before writing anything, without EMF Transaction on the
    class path. Set `EXPERIMENT_ACCESS=PLAIN`
    to leave it out on purpose, or `EXPERIMENT_ACCESS=EMF_TRANSACTION` to run that arm alone. Other
    profiles run what is on the class path. The JMH microbenchmarks run with plain access only.

| Option | Meaning | Default |
|---|---|---|
| `--experiment NAME` | Run only this experiment or microbenchmark; repeatable | all on the class path: `cold-start`, `cold-random-read`, `partition-size-sweep`, `eviction-budget`, `read-mix`, `update-save`, `fan-out`, `full-traversal`, `heap-breakdown`, `equivalence` and `exhaustive`, plus `small-update` and `reference-hop` with `-Pjmh` |
| `--forks N` | Forks per configuration, for every configuration | the configuration's own count in the full profile (cold experiments 20, warm ones and microbenchmarks 10, exploratory cells 5); otherwise smoke 1, pilot 30, full 5 |
| `--warmup N` | Unrecorded iterations per fork | the experiment's (cold start: 0) |
| `--iterations N` | Recorded iterations per fork | the experiment's (cold start: 1) |
| `--seed N` | Run seed; the order and bootstrap seeds derive from it, and the scenarios generate their models from it (the `data_seed` parameter) | 1 |
| `--implementation NAME` | The scenarios' model objects: `dynamic` EMF, or `generated`, the `examples.extlib` classes. Repeatable: both run side by side, paired, in one run, told apart by the `implementation` column ([dynamic against generated objects](#dynamic-against-generated-objects)). Microbenchmarks always use dynamic objects | `dynamic` |
| `--jvm-arg ARG` | A JVM flag of the **equal-heap** series, which every mode runs at; repeatable; **replaces** the profile's flags | `-Xms -Xmx -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError` at smoke 256m, pilot and full 1g |
| `--large-jvm-arg ARG` | A JVM flag of the **large-heap** series (the monolith's second series, and every prepare fork); repeatable; replaces the profile's flags | the same flags at smoke 512m, pilot and full 12g |
| `--timeout SECONDS` | Wall-clock limit per fork | smoke 120, full 3600 |
| `--out DIR` | Where the run directory is created | smoke `target/experiments/raw`, full `docs/research/results/raw` |
| `--work DIR` | Scratch space for prepared models and fork logs | `target/experiments/work` |
| `--allow-dirty` | Run the full profile from a dirty working tree | off |
| `--keep-work` | Keep the scratch directory and fork logs | off |
| `--mode NAME` | Run only this mode's configurations: `monolith`, `tessera` or `hand-split`; repeatable | all |
| `--bookkeeping map\|emf` | Run each Tessera cell of the performance scenarios under this bookkeeping ([ADR 0015](../adr/0015-bookkeeping-as-an-emf-model.md)): today's Java maps, or the EMF model (`-Dtessera.bookkeeping=emf` in the fork). Repeatable: both run side by side, in one run, and share one prepared model. A cell under the EMF model has the variant `emf_bookkeeping` | `map` |
| `--sidecars properties\|xmi` | Run each Tessera cell of the performance scenarios with its sidecars in this format ([ADR 0017](../adr/0017-sidecars-as-sharded-emf-resources.md), step 2): `.properties`, as before 2.0, or the stored sidecar model as XMI, 2.0's (`-Dtessera.sidecars` in the fork, in its prepare and measure phases). Repeatable: the formats run side by side, in one run, each with a prepared store of its own, written in its format. A cell in XMI has the variant `xmi_sidecars`, after any bookkeeping's, joined by `+` ([sidecar format cost](#sidecar-format-cost)) | `properties` |
| `--parallel N` | Run up to N forks at once; only for the experiments that time nothing, `equivalence` and `exhaustive`, and refused for any other | 1 |
| `--only FIELD=V[,V]` | Run only the configurations whose field is one of the values, or, as `FIELD<=N` or `FIELD>=N`, a number in that range. Repeatable; every filter must hold. The fields are a configuration's: `size`, `hub`, `w`, `change`, `budget`, `access` (the access distribution), `locality`, `mode`, `heap`, `access_mode`, `implementation`, and an experiment's parameters as `p.`name. An unknown field is refused, with the list | all |
| `--min-heap` | Search each configuration's minimum heap instead of measuring it ([minimum heap](#minimum-heap)) | off |
| `--min-heap-floor MB`, `--min-heap-ceiling MB` | The search's range | 32 and 16384 |

**Dirty trees.** The full profile refuses to run when the working tree is dirty and exits with
status 2, listing the changed paths. "Dirty" means any change to a tracked file, or any untracked
file, outside `docs/research/results/` and `target/`. A tree whose state cannot be determined (no git)
counts as dirty. With `--allow-dirty` the run goes ahead, its directory name ends in `-dirty`, and
`environment.json` records `"dirty_override": true` and the dirty paths.

**Exit status.** 0 means every fork succeeded. 1 means at least one fork failed; the results are
still written, with the failures listed. 2 means a usage error or a refused run.

## How a run works

1. **Prepare.** For every distinct model, one forked JVM builds it and writes it to a cache directory,
   at the large heap: this is never timed, and the largest monolith must be generated in memory to be
   written. Configurations that differ only in heap series, access distribution or fork count share
   one prepared model.
2. **Measure.** For every configuration and fork, a fresh JVM copies the prepared model for each
   iteration and runs the scenario: warmup iterations first (discarded), then measured iterations
   (each one recorded). Forks run in a shuffled order from the order seed, so drift during a run falls
   on all configurations alike. Nothing from one fork (heap contents, JIT state, loaded classes) can
   reach another.
3. **Write.** The runner writes the run directory and deletes its scratch space.

**Two heap series.** Every mode runs at one **equal** heap (`heap_series` = `equal`; full profile
1 GiB, which leaves Tessera and the hand-split several times their need at the largest size). A
monolith that does not fit records an `OutOfMemoryError` in `failures.csv` (with the mode, size and
`-Xmx`): that is a result, and its heap is not raised for it alone. Every monolith configuration also
runs at a **large** heap (`heap_series` = `large`; full profile 12 GiB, what a 16 GB host allows), so
each experiment has a complete monolith curve, labelled as such. `-XX:+ExitOnOutOfMemoryError` ends a
fork at its first `OutOfMemoryError`.

**Fork counts.** In the full profile each configuration carries the plan's floor for its kind: cold
single-shot timings 20 forks, warm timings and microbenchmarks 10, the exploratory 3·10⁶ cells 5.
`--forks` overrides them all.

Forks get exactly the configured JVM flags. `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS` and
`JDK_JAVA_OPTIONS` are removed from their environment, and `environment.json` names any it removed.
`-XX:+DisableExplicitGC` and `-XX:+ExplicitGCInvokesConcurrent` are refused, because the memory method
depends on `System.gc()`.

**Microbenchmarks** run under JMH and differ only in who forks:

- **Host:** the runner starts one host JVM per microbenchmark configuration, with the same flags and
  cleaned environment as any fork.
- **Forks:** JMH, inside that host, starts `--forks` measurement JVMs with exactly the host's flags.
  Each runs the configuration's warmup iterations and measured iterations.
- **Results:** every measured iteration of every fork becomes one row.

See [Microbenchmarks](#microbenchmarks) below.

## Minimum heap

```bash
# H1's primary cells: the read mix at W = 8, B = 64, SHARDED, in all three modes and both access modes
mvn -q -Pexperiments,emf-transaction test-compile exec:exec -Dexperiment.profile=full \
  -Dexperiment.args="--experiment read-mix --min-heap --only hub=sharded --only w=8"
```

The plan's most reviewer-proof memory metric ([measurement methods](experiment-plan.md#measurement-methods)): the
smallest `-Xmx` at which a configuration's workload completes, with its collectors' pause time at most 25% of the
workload's wall time. It needs no attribution and no sampling. `--min-heap` turns a run into a search for it: each
configuration is prepared as usual, and then, instead of its measurement forks, `MinHeapSearch` bisects between 32 MiB
and 16 GiB (`--min-heap-floor`, `--min-heap-ceiling`) to a resolution of 8 MiB or 5% of the heap, whichever is larger.

- **A probe** is one heap size, tried in 3 forks in the pilot and full profiles (1 in smoke; `--forks` changes it),
  each at `-Xms` = `-Xmx` = the probe's size with the equal series' other flags. It succeeds only if every fork
  completes, and stops at the first that does not: one that runs out of heap, times out, fails, or spends more than
  25% of the workload's time in pause collections (G1's young and full collections; its concurrent cycles run beside
  the application and are not counted).
- **A probe fork** runs the workload as a measurement fork does, on a fresh copy of the prepared model, once (no
  warmup, one iteration) unless `--warmup` or `--iterations` say otherwise, and records nothing of it. Its
  settled-heap readings are reduced to a single reading each, so that the collections it counts are the workload's
  own and not its readings' `System.gc()`. It times the workload, the copy of the model excluded.
- **The bisection** is geometric, at the geometric mean of the heaps known to fail and to succeed, since the range
  spans more than two decades: about seven probes. Its ends are tried only when the search reaches them. A workload
  that completes at the floor is reported there, with `min_heap_at_floor` = 1: its true minimum is at most that. One
  that does not complete at the ceiling has no minimum and is a row of `failures.csv`, phase `min-heap`.
- **The monolith's two heap series** are one search, at the equal series (the heap is what the search varies).
- **Not searchable:** `heap-breakdown`, whose forks dump the heap, the experiments that time nothing, and the JMH
  microbenchmarks. The run refuses them.

A search writes:

- `min-heap.csv`: every probe fork, in order, with the configuration's columns, `probe_xmx_mb`, `fork`,
  `completed`, `gc_time_fraction` and `wall_seconds` (empty for a fork that did not exit normally), `exit_code` and
  `error_class` (as in `failures.csv`);
- `measurements.csv`: per configuration, `min_heap` (bytes) and `min_heap_at_floor` (a flag), fork 0, iteration 1;
- `environment.json`: the search's range, resolution, forks per probe and the test of a completed fork, under
  `runner.min_heap`, and the probes' flags without their heap sizes.

A search costs about 7 probes, a failing one usually a single fork, so 10 to 20 forks a configuration. Run it on the
primary cells, not the whole grid. Like the timings, it wants an idle machine: GC time is a share of wall time, and a
loaded machine stretches both. Each configuration gives one minimum, so H1's minimum-heap slope over N is fitted
on the configurations' values, without an interval over forks.

## Confirmatory runs

The plan's confirmatory measurements of Tessera 2.0, every step and its command, are in the
[runbook](confirmatory-runs.md) and run by `tools/research/confirmatory.sh`.

The runs of 2026-12-08 to 2026-12-11 (on 2.0.1) are judged in the plan's
[Confirmatory results](experiment-plan.md#confirmatory-results), from the report
`tools/research/confirmatory_report.py` generates:

```bash
python3 tools/research/confirmatory_report.py docs/research/results/raw/*-c6d3fa2* \
    --out docs/research/results/derived/2026-12-11-c6d3fa2-confirmatory --readme README.md
```

The [whitepaper](whitepaper.md)'s three figures are drawn from the same runs, with the report's readers and
statistics, by `tools/research/whitepaper_figures.py` (standard library only):

```bash
python3 tools/research/whitepaper_figures.py docs/research/results/raw/*-c6d3fa2* --out docs/research/figures
```

The steps outside the primary outcomes are reported, deciding nothing, in the plan's [Exploratory
steps](experiment-plan.md#exploratory-steps), from the report `tools/research/exploratory_report.py` generates into
the same directory:

```bash
python3 tools/research/exploratory_report.py docs/research/results/raw/*-c6d3fa2* \
    --out docs/research/results/derived/2026-12-11-c6d3fa2-confirmatory
```

## Pilot

```bash
mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=pilot
python3 tools/research/pilot_report.py docs/research/results/raw/<run-id>
```

The `pilot` profile runs the plan's pilot: `cold-start`, `cold-random-read` (uniform reads) and
`read-mix` (W = 8) at N = 10⁴ and 10⁶, both hub policies, all three modes, 30 forks each, with the full profile's
JVM flags. Other experiments have no pilot cells. The first pilot, below, predates `read-mix` and the
hand-split. It writes under `docs/research/results/raw/` like a full run and, like it, refuses a dirty
tree.

`tools/research/pilot_report.py` writes `docs/research/results/derived/<run-id>/pilot.md` and
`pilot.csv`:

- each primary metric's between-fork spread (interquartile range and full range, as a share of the
  median) against the plan's gate of 20% at N = 10⁶;
- the forks needed for a 95% CI half-width of 5% (time) or 2% (memory), within the plan's floors (20
  and 5) and cap (50);
- how many forks' heap readings settled.

The first pilot is [`2026-12-01-1b01175`](results/derived/2026-12-01-1b01175/pilot.md): memory is
fit (spread at most 4%), timing fails the gate on the 4-vCPU cloud VM it ran on.

The second, [`2026-12-01-d2a04d8`](results/derived/2026-12-01-d2a04d8/pilot.md), ran the same cells
plus `read-mix` on a dedicated workstation (4-core i5-4670K, 23 GiB, JDK 21) and **passes the gate**:
every cell at 10⁶ has an interquartile range within 10.3% of its median. It measured commit `d2a04d8`,
before the hand-split, the first equivalence suite's Tessera fixes and workstream 3, at a 4 GiB heap.
It took 3 h 23 min: 720 forks of 24 configurations, about 17 s a fork.

The fourth, [`2026-12-07-9e58e25`](results/derived/2026-12-07-9e58e25/pilot.md), ran the pilot profile on the
released 2.0.0 on the same workstation (6 h 22 min, 1,440 forks) and **passes the gate**: every cell at 10⁶ within
8.6% of its median. It sets the confirmatory runs' fork counts: cold timings 20, warm timings 10, live heap 10.

## Bookkeeping cost

```bash
mvn -q -Pexperiments,emf-transaction test-compile exec:exec -Dexperiment.profile=full \
  -Dexperiment.args="--experiment cold-start --mode tessera --bookkeeping map --bookkeeping emf"
mvn -q -Pexperiments,emf-transaction test-compile exec:exec -Dexperiment.profile=full \
  -Dexperiment.args="--experiment update-save --mode tessera --bookkeeping map --bookkeeping emf --forks 5"
python3 tools/research/bookkeeping_cost.py docs/research/results/raw/<run-id>
```

These runs measure what [ADR 0015](../adr/0015-bookkeeping-as-an-emf-model.md)'s EMF bookkeeping adds to Tessera.
Each Tessera cell runs twice in one run, under today's maps and under the EMF model. The two share one prepared
model, and their forks are shuffled together. The monolith and the hand-split are left out, since their cells do not
change.

`tools/research/bookkeeping_cost.py` writes `docs/research/results/derived/<run-id>/bookkeeping-cost.md` and
`bookkeeping-cost.csv`. For each cell and metric it gives:

- each side's median over forks, a fork's value being the median of its measured iterations;
- the ratio EMF over maps, with a 95% percentile-bootstrap interval that resamples each side's forks (10,000
  resamples, seeded per cell);
- for memory, the difference as well.

It then pools each metric over the cells of an access mode: the geometric mean of their ratios, with a bootstrap
interval that resamples every cell's forks at once (2,000 resamples).

The first runs, on commit `bfc9b5d`, are
[`2026-12-05-bfc9b5d`](results/derived/2026-12-05-bfc9b5d/bookkeeping-cost.md) (cold start) and
[`2026-12-05-bfc9b5d-2`](results/derived/2026-12-05-bfc9b5d-2/bookkeeping-cost.md) (update and save). The
[design review](design-review.md#16-what-the-emf-bookkeeping-costs-2026-12-05) reads them.

It pairs the read scenarios too: cold random read, eviction budget and the read mix. There a cell is also told
apart by its budget, working set, access distribution and locality. A cell with one fork a side, as in a read mix
run with `--forks 1`, has no interval of its own, and its pooled interval resamples the cells instead of the forks.

The second runs, on commit `08f9c62`, measure the generated model with all its state, in all five scenarios, with
fewer forks (5, 2, 3, 3 and 1):

- [`2026-12-05-08f9c62`](results/derived/2026-12-05-08f9c62/bookkeeping-cost.md): cold start;
- [`2026-12-05-08f9c62-2`](results/derived/2026-12-05-08f9c62-2/bookkeeping-cost.md): update and save;
- [`2026-12-05-08f9c62-3`](results/derived/2026-12-05-08f9c62-3/bookkeeping-cost.md): cold random read;
- [`2026-12-05-08f9c62-4`](results/derived/2026-12-05-08f9c62-4/bookkeeping-cost.md): eviction budget;
- [`2026-12-05-08f9c62-5`](results/derived/2026-12-05-08f9c62-5/bookkeeping-cost.md): read mix.

The [design review](design-review.md#19-the-generated-bookkeeping-with-all-its-state-measured-2026-12-05) reads
them, beside the first.

## Sidecar format cost

```bash
export EXPERIMENT_ACCESS=PLAIN
mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=full \
  -Dexperiment.args="--experiment cold-start --mode tessera --sidecars properties --sidecars xmi --forks 5"
mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=full \
  -Dexperiment.args="--experiment update-save --mode tessera --sidecars properties --sidecars xmi --forks 2"
mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=full \
  -Dexperiment.args="--experiment read-mix --mode tessera --sidecars properties --sidecars xmi --forks 1"
python3 tools/research/paired_cost.py docs/research/results/raw/<run-id> --by variant --baseline "" --other xmi_sidecars
```

Plain access only (`EXPERIMENT_ACCESS=PLAIN`): the format is about the files, and the full profile otherwise runs
both access modes, and refuses to start without EMF Transaction on the class path.

These runs measure what XMI, the stored format of [ADR 0017](../adr/0017-sidecars-as-sharded-emf-resources.md)
and of 2.0, costs against `.properties`, as its step 2 asked before the default format was decided. Each Tessera
cell runs once in each format, in one run, with its forks shuffled together. Unlike the bookkeepings, the formats
do not share a prepared model: each cell's store is prepared in its format, so a run measures each format at rest,
not a store migrating.
`update-save` counts what a save writes, the sidecars' share apart (`sidecar_files_written`,
`sidecar_bytes_written`); the paired report gives their ratios beside the times. In PowerShell, as for the runs
below, put the whole `-Dexperiment.args=...` in double quotes.

`paired_cost.py` pairs any two values of a column; `--by variant` with an empty baseline pairs a format against
`.properties`, whose cells have no variant, and shows that arm as `none`. With `--bookkeeping emf` as well, pair
`--baseline emf_bookkeeping --other emf_bookkeeping+xmi_sidecars`. With `--other`, the report is named after that
arm, `variant-xmi_sidecars-cost.md`, so one run's pairings sit side by side.

The runs of 2026-12-06, in the cloud container
([design review, section 20](design-review.md#step-2-part-3-the-measurement-2026-12-06)):

- [`2026-12-06-5b1cf7a`](results/derived/2026-12-06-5b1cf7a/variant-xmi_sidecars-cost.md): cold start;
- [`2026-12-06-5b1cf7a-2`](results/derived/2026-12-06-5b1cf7a-2/variant-xmi_sidecars-cost.md): update and save;
- [`2026-12-06-346fb2d`](results/derived/2026-12-06-346fb2d/variant-xmi_sidecars-cost.md): update and save again,
  `.properties` and XMI only, with XMI shards read through EMF's parser pool;
- [`2026-12-06-3af339a`](results/derived/2026-12-06-3af339a/variant-xmi_sidecars-cost.md): the read mix, `.properties`
  and XMI, with the parser pool.

The first two runs measured EMF's binary format as well (`variant-binary_sidecars-cost.md`), which 2.0 dropped.

## Dynamic against generated objects

The scenarios' model objects are dynamic EMF unless `--implementation generated` asks for the generated
`examples.extlib` classes, from the same `.ecore`. Generated objects hold their values in fields, not a settings
array beside them: 58 bytes a `Book` against 82, and faster reads
([measured](bookkeeping-formats.md#dynamic-emf-against-generated-classes)). The plan lists that as a threat to
internal validity, mitigated by running the primary-outcome cells both ways. These runs do that: each primary
outcome's cells under both implementations, paired in one run, with their forks shuffled together.

Plain access only (`EXPERIMENT_ACCESS=PLAIN`): the implementation is about the model objects, and the access mode is
measured elsewhere. On Linux or macOS:

```bash
export EXPERIMENT_ACCESS=PLAIN
# H1: the read mix at W = 8, B = 64, SHARDED; 40 configurations, 5 forks each
mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=full \
  -Dexperiment.args="--experiment read-mix --implementation dynamic --implementation generated --only hub=sharded --only w=8 --forks 5"
# H2: update and save, change A, k = 1, cold open; 80 configurations, 5 forks of 20 iterations each
mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=full \
  -Dexperiment.args="--experiment update-save --implementation dynamic --implementation generated --only change=A --only p.changes=1 --only p.session=cold_open"
# H3: the partition-size sweep at N = 10^6; the longest, run it last
mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=full \
  -Dexperiment.args="--experiment partition-size-sweep --implementation dynamic --implementation generated --only size>=900000"
python3 tools/research/paired_cost.py docs/research/results/raw/<run-id>   # once for each run
```

In Windows PowerShell, set the variable with `$env:EXPERIMENT_ACCESS = "PLAIN"`, and quote each property whole,
since PowerShell splits an unquoted `-D` argument at its dot:

```powershell
$env:EXPERIMENT_ACCESS = "PLAIN"
mvn -q -Pexperiments test-compile exec:exec "-Dexperiment.profile=full" `
  "-Dexperiment.args=--experiment read-mix --implementation dynamic --implementation generated --only hub=sharded --only w=8 --forks 5"
mvn -q -Pexperiments test-compile exec:exec "-Dexperiment.profile=full" `
  "-Dexperiment.args=--experiment update-save --implementation dynamic --implementation generated --only change=A --only p.changes=1 --only p.session=cold_open"
mvn -q -Pexperiments test-compile exec:exec "-Dexperiment.profile=full" `
  "-Dexperiment.args=--experiment partition-size-sweep --implementation dynamic --implementation generated --only size>=900000"
python tools/research/paired_cost.py docs/research/results/raw/<run-id>
```

- **One at a time, on an idle machine:** these are timings. Close what else runs, and do not run two at once.
- **A clean working tree:** the full profile refuses a dirty one, so that a run names the commit it measured.
- **How long:** on the 4-vCPU cloud VM a read-mix fork took about 50 s and an update-and-save fork about 25 s, so
  the read mix about 3 hours and update and save about 3 hours there; a faster workstation takes less. `--forks 3`
  on the update-and-save run takes it to under 2 hours. The sweep at 10⁶ objects is longer than both.
- **A monolith that runs out of the 1 GiB equal heap** at 10⁶ objects is recorded in `failures.csv`, as in every
  run; its large-heap series still completes.

[`tools/research/paired_cost.py`](../../tools/research/paired_cost.py) writes
`docs/research/results/derived/<run-id>/implementation-cost.md` and `.csv`. For each cell, in every mode, and each of
its experiment's metrics, it gives each implementation's median over forks and the ratio generated over dynamic, with
a 95% bootstrap interval; the ratios pooled over cells by mode; and, for every series of cells that differ only in
size, the Theil–Sen slope of log value against log size under each implementation, with the difference. Those
slopes are H1's and H2's primary outcomes: **the threat is answered if each mode's slope is the same under both
implementations, within its interval,** whatever the level. It pairs any two arms of any column (`--by`,
`--baseline`, `--other`): on a bookkeeping run, `--by variant --baseline '' --other emf_bookkeeping` gives what
`bookkeeping_cost.py` gives, in every mode.

## Equivalence property

Workstream 5's gate ([plan](experiment-plan.md#workstream-5-equivalence-test)): Tessera never changes
the logical model. `TesseraEquivalenceProperties`, a jqwik property, builds the same model with the
same IDs as a monolith and in Tessera, applies the same random sequence of operations to both, and
compares canonical dumps:

- after every save, reopen, eviction pass, split and merge;
- at the end, after saving and reopening both cold.

Every dump after a reopen resolves every reference, so a stale href shows up as `!id`. The end also
checks invariants: no dangling reference, every opposite paired.

Beyond the logical model, it checks Tessera's own state:

- **Right after a save:** no partition is dirty and no maintenance is pending; and once compared, an
  eviction pass brings residency down to the root, plus, for the fair and weighted managers, at most one
  partition per group.
- **After every save and reopen, and at the end:** what Tessera persisted is consistent, read back
  with plain EMF (`PersistedState`):
    - every partition reachable from the root is stored, and every stored partition is reachable;
    - the catalog lists exactly the stored partitions;
    - each partition's entry in the reverse-reference index names every target its hrefs point at.

- **Operations.**
    - Attribute edits; add or remove a book, a loan or a borrower.
    - Move a book, within its partition or across partitions; change a book's author, across
      partitions; point a loan at a book in another branch.
    - Reorder a list; add or remove a branch.
    - Split a book (or a branch merged earlier) into a partition of its own; merge one back.
    - Save, evict now, reopen.
    - Undo and redo, on an EMF Transaction cell: both arms make their edits as commands on an editing
      domain, Tessera's with its undo history held up to B partitions, and undo or redo their last.

    Objects are named by persistent ID and looked up afresh along their containment path.

- **Cells.** These vary across sequences:
    - a data seed;
    - the hub policy, `ROOT` or `SHARDED`;
    - the budget, B = 4 (the root plus the three partitions the widest operation needs) or 64;
    - where Tessera stores its partitions and sidecars: local files, or an object store
      (`S3PartitionStore` over an in-memory S3, with ETag compare-and-set writes);
    - the access strategy: plain EMF, or EMF Transaction, where the arm edits inside write
      transactions and reads its dumps inside read transactions, as an application on a transactional
      editing domain does. EMF Transaction is drawn only when `-Pemf-transaction` puts its strategy on
      the class path;
    - the eviction manager: the default (LRU), the fair one or the weighted one. The fair and weighted
      managers divide partitions into three groups by a hash of their ID, so their floors and quotas
      protect partitions the default manager would evict;
    - how Tessera keeps its partition-level bookkeeping: Java maps, the default, or the EMF model of
      [ADR 0015](../adr/0015-bookkeeping-as-an-emf-model.md), its prototype. Tessera chooses it by an
      internal switch as a manager is made; the arm sets the switch around making each of its managers.
- **On a failure** the property shrinks the sequence by delta debugging over the recorded operations,
  prints it with the cell, and writes it to `target/equivalence-failures/minimal-*.seq`, in the format of
  the regression cases.

**The CI size runs in every `mvn test`:** 200 sequences of 50 operations on about 500 objects, about
20 seconds. On its own, with other sizes:

```bash
mvn test -Dtest=TesseraEquivalenceProperties -Djqwik.tries.default=1000 -Dequivalence.length=100 \
    -Dequivalence.objects=2000 -Dequivalence.hub=SHARDED -Dequivalence.budget=4 \
    -Dequivalence.storage=S3
```

Each `equivalence.*` override fixes that dimension of the cell: `equivalence.storage` is `FILE` or `S3`,
`equivalence.access` is `PLAIN` or `EMF_TRANSACTION`, `equivalence.eviction` is `DEFAULT`, `FAIR` or
`WEIGHTED`, and `equivalence.bookkeeping` is `MAP_BOOKKEEPING` or `EMF_BOOKKEEPING`. To include EMF Transaction:

```bash
mvn test -Pemf-transaction -Dtest=TesseraEquivalenceProperties -Dequivalence.access=EMF_TRANSACTION
```

jqwik reruns a failing seed first. Delete `target/jqwik-database` to start from fresh seeds.

**The long run** goes through the runner, which records its totals with the run. It is the deepest tier of
equivalence testing in [CONTRIBUTING's testing conventions](../../CONTRIBUTING.md#testing-conventions):
every cell at depth 3, then the B = 4 cells at depth 4.

```bash
mvn -q -Pexperiments,emf-transaction test-compile exec:exec -Dexperiment.profile=full \
    -Dexperiment.args="--experiment exhaustive --parallel 4 --timeout 10800"
EXHAUSTIVE_DEPTH=4 EXHAUSTIVE_BUDGETS=4 \
mvn -q -Pexperiments,emf-transaction test-compile exec:exec -Dexperiment.profile=full \
    -Dexperiment.args="--experiment exhaustive --parallel 4 --timeout 172800"
```

- **Cells:** hub policy × budget (B = 4 and 64) × storage (files and the object store) × access
  strategy (plain and EMF Transaction) × bookkeeping (the maps and ADR 0015's EMF model), one fork
  each: 32 cells. As for `equivalence`, a full run refuses to start without EMF Transaction, and
  `EQUIVALENCE_ACCESS=PLAIN` leaves it out. `EXHAUSTIVE_BOOKKEEPING` (`map`, `emf`, or both separated by
  a comma) and `EXHAUSTIVE_BUDGETS` (`4`, `64`, or both) run fewer. The model comes from the run's seed
  (`--seed`). Storage, access strategy and bookkeeping are in each row's `variant` column, as
  `s3/plain` under the maps and `s3/plain/emf` under the EMF model. `EXHAUSTIVE_SIDECARS`
  (`properties`, `xmi`, or both separated by a comma; `properties` alone by default) runs every cell with XMI
  sidecars too, or instead (ADR 0017), adding `/xmi` to the variant.
- **Depth:** the full profile runs every sequence of up to 3 operations, fails every write of each,
  and fails every read of each sequence of up to 2; the smoke profile, of 1. `EXHAUSTIVE_DEPTH`,
  `EXHAUSTIVE_FAULT_DEPTH` and `EXHAUSTIVE_READ_FAULT_DEPTH` (0 fails no read) set others. A step more
  multiplies the run by the operations a step offers, about 25. A cell at depth 3 takes about half an
  hour of one core; at depth 4, many hours.
- **Forks at once:** `--parallel N` runs N cells at a time, one core each. The runner allows it only for
  experiments that time nothing, `equivalence` and `exhaustive`: the cells' `wall_time` is then a note
  for planning, not a result. `environment.json` records it as `parallel_forks`. Set N to the cores you
  can spare, and `--timeout` to cover the slowest cell.
- **Totals**, as measurement rows of experiment `exhaustive`: `sequences` (run without a fault),
  `fault_runs` (replayed with a failed write or read), `alphabet` (the operations offered at the first
  step), `divergences`, the harness's totals as for `equivalence` (`read_faults_injected` among them),
  and `wall_time`.
- **A divergence** is a finding, not a failed fork. The fork records it, writes the minimal sequence
  to `EQUIVALENCE_FAILURES` (default `target/equivalence-failures`), and goes on to its sequence
  count, up to 10 divergences. **The run passes when `divergences` is 0 in every cell.**
- **Seeds:** jqwik draws fresh seeds per launch, so a run is not repeatable as a whole; every
  divergence is, from its minimal sequence.

**Regression cases.** Each minimal sequence a failure produced is a file in
`src/test/resources/equivalence/regressions/`, with a note on its cause and fix. `EquivalenceRegressionTest`
replays every one in every `mvn test`. All of them diverged before the fixes listed in the
[plan](experiment-plan.md#findings).

`EquivalenceHarnessTest` checks the harness itself:

- the arms agree on an unedited model;
- a planted fault is caught at the next checkpoint and shrunk to its one operation;
- splits and merges change the partitions but not the model;
- the invariant check and the resolving dump catch what they should.

`EquivalenceScenarioTest` checks the long run's scenario: its cells, its totals, and what it does with
a divergence.

**Part B**, EMF's contracts under Tessera, is the [compatibility matrix](compatibility-matrix.md),
asserted by `ContractCharacterizationTest` in every `mvn test`.

### Exhaustive short sequences

The property samples long random sequences. `ExhaustiveSequences` runs **every** short one instead: the
same operations, arms and checks, in every order up to a depth, on a tiny model. The property's failing
sequences shrink to two to six operations, so a bug that needs few operations is found here whatever
seeds the property draws.

- **The model** is tiny: a cell under 110 objects gets 5 branches of a few objects each (66 objects: 9
  each), plus the 20 shared writers and the root. With the root, that is more partitions than B = 4 keeps
  resident, so eviction has work to do.
- **The operations at each step** are a fixed list drawn from the model's state then, about 25 to 27:
  every operation type, on a few *focus* objects fixed at the start (two branches, a book in each, a
  loan), so that successive operations meet on the same objects.
    - A move takes a focus book to the other focus branch, and back once it is there.
    - Split or merge is offered, whichever applies to the object.
    - A refresh of the partition that holds each focus object, applied only while nothing has been edited
      since the last save, so that it drops no edit: what it meets is a split or a merge since that save,
      or a save that failed. Not after a failed write to a file, which is torn: nothing reloads it.
    - Undo and redo are offered on an EMF Transaction cell, and the other session's commits on an
      object-store cell with plain access.

    It is a small alphabet, not every operand: the count grows as its size to the depth.

- **Every sequence of 1 to *d* operations** is run from a fresh model, and ends saved and reopened cold.
  A sequence that diverges is recorded once, as a regression case, and nothing that extends it is run.
- **Every failure point.** For each sequence that passes, every storage write and delete Tessera made in
  it is failed in turn: the sequence is replayed with a `FAULT` before the operation that made it. This
  replaces the property's random choice of which write fails.
- **Every failed read**, up to a depth of its own. For each sequence that passes, every storage read Tessera
  made in each operation is failed in turn: the sequence is replayed with a `FAULT_READ` before that
  operation. Tessera must report it, as a `PartitionReadException`, lose nothing, and succeed when the
  operation is made again ([experiment plan](experiment-plan.md#workstream-5-equivalence-test)).
- **Every crash point between operations.** After every operation, the stored model is read cold by
  another manager and must be the model as last saved, whole: what a session opening the store would
  find if this one crashed there. Tessera may have saved since the sequence's last save, to evict at the
  end of an operation, so any operation boundary since then is accepted. It is not checked while the
  store holds no consistent commit (after an injected failure, until a save succeeds), nor while it holds
  another session's commit this one has not saved over.
- **Not checked: a crash inside a save.** Tessera's save is not atomic across partitions, so it promises
  nothing about a store a crash leaves half written.

`ExhaustiveSequencesTest` runs it in every `mvn test` at depth 2, in a file cell and an object-store cell
(and an EMF Transaction cell with `-Pemf-transaction`): about a thousand sequences and 450 replays with
a failed write, in about 25 seconds. Deeper, or other cells:

```bash
mvn test -Dtest=ExhaustiveSequencesTest -Dexhaustive.depth=3 -Dexhaustive.faultDepth=3 \
    -Dexhaustive.cells="seed 1, 66 objects, SHARDED, B = 4; seed 1, 66 objects, ROOT, B = 4, S3"
```

`exhaustive.depth` is the longest sequence, `exhaustive.faultDepth` the longest whose every write is
failed, `exhaustive.readFaultDepth` the longest whose every read is failed (0, none, by default), and
`exhaustive.cells` the cells, written as a regression case's `cell:` line and separated by `;`.

A depth-4 cell is about 200,000 to 300,000 sequences and more than an hour in one process.
`-Dexhaustive.shard=k/n` runs one of n disjoint parts of each cell's sequences (those whose first
operation is number k, k + n, and so on, of the first step's), so that a cell can be split over several
processes or cores: run every k from 0 to n − 1 and add the counts.

`tools/exhaustive.py` does that for you, and survives an interruption. It splits each cell into shards of a
few minutes, runs as many at once as there are cores (each in a git worktree of its own, a snapshot of
the working tree with any uncommitted changes), and records each finished shard on disk. Run the same
command again after a crash or a Ctrl-C and it runs only the shards still to run:

```bash
python3 tools/exhaustive.py run --tier 2                          # two cells, before a pull request
python3 tools/exhaustive.py run --tier 2-sidecars                 # and both in .properties, for the sidecars
python3 tools/exhaustive.py run --tier 3                          # all 32 cells
python3 tools/exhaustive.py run --tier 3 --depth 4 --only "B = 4" # the B = 4 cells at depth 4
python3 tools/exhaustive.py report .exhaustive                    # what the runs found
```

It keeps its runs and worktrees in `.exhaustive/` (ignored by git). A diverged sequence is a regression
case under `.exhaustive/runs/<run>/failures/`. The exit code is 0 when every shard ran and none diverged,
1 when any diverged, and 2 when shards are still to run. The **Exhaustive sequences** workflow
(`.github/workflows/exhaustive.yml`, run by hand from the Actions tab) runs the same tiers on GitHub's
runners, a slice of the shards on each, and adds up the slices in the run's summary.

At depth 3, every cell of the runner's experiment has been run once (seed 1, a 4-vCPU cloud VM,
2026-12-03). With plain access nothing diverged. Under EMF Transaction the four B = 4 cells found two
Tessera bugs in undo ([findings 41 and 42](experiment-plan.md#findings)); with both fixed, nothing
diverges there either. The counts are sequences, then replays with a failed write.

| Storage | Hub policy | B | Plain access | EMF Transaction |
|---|---|--:|--:|--:|
| Files | `ROOT` | 4 | 9,470 + 6,949 | 10,126 + 10,044 |
| Files | `ROOT` | 64 | 9,470 + 6,104 | 10,255 + 6,201 |
| Files | `SHARDED` | 4 | 9,470 + 13,587 | 10,116 + 17,565 |
| Files | `SHARDED` | 64 | 9,470 + 6,358 | 10,255 + 6,458 |
| Object store | `ROOT` | 4 | 12,417 + 8,319 | 10,126 + 10,044 |
| Object store | `ROOT` | 64 | 12,417 + 7,380 | 10,255 + 6,201 |
| Object store | `SHARDED` | 4 | 12,417 + 15,177 | 10,116 + 17,565 |
| Object store | `SHARDED` | 64 | 12,417 + 7,231 | 10,255 + 6,458 |

- **Plain access** and **EMF Transaction at B = 64** ran on the commit that added the experiment
  (`d626359`).
- **EMF Transaction at B = 4** is the rerun with the two fixes. Before them, 8 sequences diverged in each
  `ROOT` cell (finding 41) and 2 in each `SHARDED` cell (finding 42), and no others.
- A cell took 4 to 13 minutes. Most ran several at a time on the 4 cores, so the times are not
  comparable.

**With the refresh operation**, depth 3 was run again in all 16 cells (seed 1, the same VM, 2026-12-03).
The first round, on the code with the fixes of findings 43 to 46, found 47 sequences in 8 cells: two cases
of those findings that the fixes had missed, and a torn file the fix of finding 46 had left behind
([findings](experiment-plan.md#findings)). On the code with those fixed too, nothing diverged: 208,866
sequences and 168,687 replays with a failed write, about 92 CPU-minutes.

**With a split and a merge saving** ([ADR 0012](../adr/0012-split-and-merge-save.md)), depth 3 was run
again in all 16 cells (seed 1, the same VM, 2026-12-03). Nothing diverged: 210,922 sequences and
648,927 replays with a failed write, about 208 CPU-minutes. The replays are about four times as many,
because each split and merge now writes, and every one of its writes is a failure point. A split or a
merge that changed the cut counts as a save in the harness's bookkeeping: after one, the saved rules
(S1 to S4) must hold, and the stored model must be the whole current one.

**The long run** goes through the runner, which records its totals with the run:

```bash
mvn -q -Pexperiments,emf-transaction test-compile exec:exec -Dexperiment.profile=full \
    -Dexperiment.args="--experiment exhaustive --timeout 10800"
```

- **Cells:** hub policy × budget (B = 4 and 64) × storage (files and the object store) × access
  strategy (plain and EMF Transaction), one fork each: 16 cells. As for `equivalence`, a full run
  refuses to start without EMF Transaction, and `EQUIVALENCE_ACCESS=PLAIN` leaves it out. The model
  comes from the run's seed (`--seed`). Storage and access strategy are in each row's `variant`
  column, as `s3/plain`.
- **Depth:** the full profile runs every sequence of up to 3 operations and fails every write of each;
  the smoke profile, of 1. `EXHAUSTIVE_DEPTH` and `EXHAUSTIVE_FAULT_DEPTH` set others. A step more
  multiplies the run by the operations a step offers, about 25.
- **Totals**, as measurement rows of experiment `exhaustive`: `sequences` (run without a fault),
  `fault_runs` (replayed with a failed write), `alphabet` (the operations offered at the first step),
  `divergences`, the harness's totals as for `equivalence`, and `wall_time`.
- **A divergence** is a finding, not a failed fork: its sequence is printed and written to
  `EQUIVALENCE_FAILURES` (default `target/equivalence-failures`) as a regression case, up to 10 a cell.
  **The run passes when `divergences` is 0 in every cell.**
- **Unlike the property's, the run is repeatable:** the same seed and depth run the same sequences.

`ExhaustiveScenarioTest` checks the scenario: its cells, its totals, and what it does with a divergence.

## Microbenchmarks

The two JMH benchmarks are ports of the `SmallUpdateHarness` and `ReferenceCostHarness` experiments,
on the scenarios' model in all three modes.
They live in `src/jmh/java`, which the `jmh` Maven profile adds as **test** sources. JMH (`jmh-core`
1.37, plus its annotation processor at compile time) is a test-scoped dependency of that profile only.
So neither the benchmarks nor JMH reach the published jar, and the default build never resolves JMH.

The runner finds them through `java.util.ServiceLoader`, so its own code has no JMH dependency.
Without `-Pjmh` they are simply absent, and asking for one by name says it needs the profile.

| Experiment | JMH method | Metric | What one operation is |
|---|---|---|---|
| `small-update` | `updateAndSave` | `update_save_time` | Change the title of branch 2's first book, then save. The monolith rewrites the whole document; Tessera and the hand-split re-save the one dirty partition |
| `reference-hop` | `containmentHop` | `containment_hop_time` | Navigate branch 0 → its first book and read its title, inside one loaded resource |
| `reference-hop` | `crossReference` | `cross_reference_time` | Follow the first generated loan whose `item` is a book in another branch, and read the title. In the monolith this is a pointer; in Tessera and the hand-split the book's partition is unloaded before every operation (untimed), so each one pays a cold proxy resolve |

**Benchmark settings.**

- **Mode:** average time, so each row's unit is `ns/op` (JMH's mean over that iteration's operations).
- **Model:** built once per fork and not timed, exactly as the scenarios build it: the extended
  generator's model under `SHARDED`, medium locality, data seed 1 (`ScenarioSupport.buildSession`).
- **Modes and granularity:** `monolith` (saved with UUIDs, as in cold start), `hand-split` and
  `tessera` (a partition per branch and writer region); the monolith at both heaps.
- **The save's session:** the one that built the model, so every partition is loaded and, in Tessera,
  registered, and the save's dirty-partition scan covers all of them: the plan's build-session.
  `update-save` measures the cold-open session.

| Profile | Sizes (objects) | Warmup | Measured | Iteration length | Forks |
|---|---|--:|--:|--:|--:|
| smoke | 500 | 1 | 2 | 100 ms | 1 |
| full | 10⁴ / 10⁵ / 10⁶ | 5 | 20 | 1 s | 10 |

`--warmup`, `--iterations` and `--forks` override these as for scenarios. A microbenchmark host's
timeout is `--timeout` × forks. JMH's own console output for each configuration goes to
`<work>/logs/<task>.harness.log`, which `--keep-work` keeps.

**CI.** `MicrobenchmarkSmokeTest` runs both microbenchmarks through the runner's smoke profile. It is
compiled only with `-Pjmh`, so CI runs it in its own step:
`mvn -Pjmh test -Dtest=MicrobenchmarkSmokeTest -Dsurefire.failIfNoSpecifiedTests=false`.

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
| `granularity` | Partition granularity: `none` for the monolith; `branch` for a partition per branch (and per writer region), `book` for one per book as well |
| `eviction_budget` | Tessera's resident budget, in the unit of `eviction_budget_unit`; empty where no eviction applies |
| `fork` | Fork number, from 1 |
| `iteration` | Measured iteration within the fork, from 1 |
| `metric` | Metric name (below) |
| `value` | The value; integers without a fraction, others to at most 3 decimals |
| `unit` | `ns`, `ms`, `bytes`, `count` or `flag`; `ns/op` for microbenchmarks |
| `hub_policy` | Where the model's shared writers live: `root` or `sharded` ([Model generator](#model-generator)) |
| `objects_per_partition` | Objects in each partition at this granularity: a branch's (89 by default), or 1 for `book`; empty for the monolith |
| `implementation` | `dynamic` or `generated` model objects |
| `eviction_budget_unit` | `partitions` (a count) or `bytes` (on-disk bytes of the resident partitions other than the root; see [Partition-size sweep](#scenarios-and-their-metrics)); empty where there is no budget |
| `working_set` | W: the hot branches the reads draw from (`read-mix`, `cold-random-read`, the sweep's read phase; every branch in `eviction-budget`); empty where the workload does not fix one |
| `change_kind` | The plan's H2 change kind (`update-save`): `A`, an attribute edit; `X`, a cross-partition reference with no opposite; `O`, an opposite-maintaining edit across partitions; or `S`, a structural add; empty for workloads that change nothing |
| `access_distribution` | How reads pick a hot branch: `uniform`, or `zipf` (probability ∝ 1/rank over the hot set's seeded order); empty for workloads that do not sample |
| `locality` | The model's reference locality: `high`, `medium` or `low`, the share of a book's authors and a loan's items taken from the referrer's own partition (95%, 80% and 50%; cross-partition probability 0.05, 0.2 and 0.5). `intra_partition_reference_share` records the share realised over all references |
| `heap_series` | `equal`, the heap every mode runs at, or `large`, the monolith's series at a heap large enough to complete |
| `variant` | A dimension of a scenario's own cells that has no column: for `exhaustive`, the storage and access strategy, as `file/plain`, `s3/plain` or, with `-Pemf-transaction`, `file/emf_transaction` and `s3/emf_transaction`, with `/emf` after them under the EMF bookkeeping; for a Tessera cell run with `--bookkeeping emf`, `emf_bookkeeping`, and with `--sidecars xmi`, `xmi_sidecars`, joined by `+` when both (`emf_bookkeeping+xmi_sidecars`); empty otherwise |
| `access_mode` | How the workload reaches the model ([access modes](#running-experiments)): `plain`, or `emf_transaction`, in an EMF Transaction editing domain. `plain` for the equivalence and exhaustive runs, whose access strategy is in `variant`, and for the microbenchmarks. A file written before it has 22 columns, and its rows read as `plain` |
| `changes` | k, the branches `update-save` changes before a save (its parameter `p.changes`); empty for the other scenarios |
| `session` | `update-save`'s session (its parameter `p.session`): `cold_open`, the model opened cold, or `build_session`, the session that built it, every partition loaded and registered; empty for the other scenarios. The last column. A file written before `changes` and `session` has 23 columns |

The columns after the first ten came later, so they are appended: a reader that takes the first ten
columns by position still works.

### Scenarios and their metrics

The scenarios are ports of the harnesses in the `benchmark` package, moved onto the
[extended generator](#model-generator), plus the plan's read mix and update-and-save. Every configuration's model is generated from its columns and
parameters (`branches`, `branch_objects`, `region_size`, and `data_seed`, the run seed), with the IDs of
`assignIds`, so every mode and every fork reads the same objects under the same IDs. The monolith is
saved with those IDs too, like Tessera's partitions.

**Three modes.** Every scenario runs `monolith`, `tessera` and `hand-split` side by side; in
`eviction-budget`, where the monolith has no budget, it runs once per hub policy and distribution as
the reference. The hand-split is the
plain-EMF baseline ([below](#hand-split-baseline)); it lays out the same partition files as Tessera,
byte for byte, and gets the same eviction budget in the same unit.

**XMI options.** One constant, `XmiOptions`, holds every mode's load and save options. Loads use
`XMLResource.OPTION_DEFER_IDREF_RESOLUTION`; saves use an empty map, as Tessera's internal saves do. Without it, each reference to an ID the parser has not reached
yet makes EMF scan the whole resource, so a monolith's load is quadratic: 17 s at 3·10⁴ objects and
155 s at 10⁵, against 0.34 s and 0.83 s with the option (3.9 s at 10⁶).

**Both hub policies, side by side.** Every scenario runs each of its configurations under `ROOT` and
under `SHARDED` (writer regions of 16 branches), recorded in `hub_policy`. The two generate different
models, so the monolith runs under both as well.

**Object implementation.** Dynamic EMF by default; `--implementation generated` reruns the same
design with the generated classes, as the plan does for its primary-outcome cells.

Where Tessera has an eviction budget, it is a `DefaultEvictionManager` installed with
`installEviction`, so eviction runs on every load as in an application; the harnesses instead called
`touch` and `onMemoryPressure` by hand. The hand-split's own LRU also runs on every load. The cold
scenarios run 0 warmup and 1 measured iteration per fork, so each sample is a JVM that has never opened a
model; `read-mix` and `update-save` run warmup iterations.

Sizes are targets: each configuration takes the whole number of branches that comes closest, and
`model_size_objects` records the exact count (for example 9,989 objects under `ROOT` and 10,027 under
`SHARDED` for 10⁴).

| Experiment | Port of | Modes and granularity | Budget | Sizes: smoke / full (target objects) | What is timed |
|---|---|---|---|---|---|
| `cold-start` | `ColdStartHarness` | monolith; Tessera and hand-split `branch` | none | 500 / 10⁴, 3·10⁴, 10⁵, 3·10⁵, 10⁶, and 3·10⁶ (`SHARDED`, 5 forks) | Open the model and read one book's title |
| `cold-random-read` | `BenchmarkHarness` (monolith and coarse rows) | monolith; Tessera and hand-split `branch`; `uniform` and `zipf`; locality medium, and low and high at 10⁶ under `SHARDED` | 16 partitions (smoke 4; split modes) | 500 / 10⁴ … 10⁶ (5 sizes), and 3·10⁶ (`SHARDED`, 5 forks) | Open the model, then K = 200 reads (smoke 50; seed 7) over a hot set of W = 64 branches, timed separately and together |
| `partition-size-sweep` | `BenchmarkHarness` (granularity sweep), redesigned for H3 | monolith; Tessera and hand-split `branch` at about 10, 89 (today's) and 1,000 objects a branch (smoke 10 and 89), and `book`; locality medium, and low and high at 10⁵ under `SHARDED` | Split modes, read phase: **bytes**, smoke 32 KiB, full 512 KiB, at every level | 1,000 / 10⁴, 10⁵ and 10⁶ | Two phases, each in its own forks: **persist** (write the model generated in memory) and **read** (as `cold-random-read`, uniform) |
| `eviction-budget` | `EvictionBudgetHarness` | monolith (the reference, no budget); Tessera and hand-split `branch`; `uniform` and `zipf` (smoke uniform) | full 1, 4, 16, 64, 256, 1,024 and all partitions; smoke 1 and all | 750 / 10⁵ | Reads only (smoke 40, full 2,000; seed 11) over every branch (W = all), after an untimed cold open |
| `read-mix` | New: the plan's steady-state read mix (H1) | monolith; Tessera and hand-split `branch`; W = 1, 8, 64, 256 (smoke 1, 8) | Split modes: 64 partitions (smoke 4) | 2,000 / 10⁴ … 10⁶ (5 sizes) | 10,000 operations (smoke 500) over the hot set, after an untimed open and priming; 5 warmup + 20 measured iterations (smoke 1 + 2); 10 forks |
| `update-save` | New: the plan's small update and save (H2) | monolith; Tessera and hand-split `branch`; change kinds `A`, `X`, `O` and `S` at k = 1, cold open; `A` at k = 4, 16 and 64 (smoke 2), cold open; `A` at k = 1 and 16 (smoke 1 and 2) in the build session | none | 500 / 10⁴ … 10⁶ (5 sizes) | Open cold or build (untimed), navigate (untimed); change k branches from branch 2 and save; 5 warmup + 20 measured iterations (smoke 1 + 2) |
| `fan-out` | New: the plan's fan-out traversal (H1, exploratory) | monolith; Tessera and hand-split `branch` | Split modes: 64 partitions (smoke 4) | 2,000 / 10⁴ … 10⁶ (5 sizes), 5 forks | Open the model (untimed), then for each of 8 shared writers (smoke 2; seed 19) read the title of every book in its `books`, each writer one read |
| `full-traversal` | New: the plan's full traversal (H1, exploratory) | monolith; Tessera and hand-split `branch` | Split modes: 64 partitions (smoke 4) | 2,000 / 10⁴ … 10⁶ (5 sizes), 5 forks | Open the model (untimed), then visit every object under the root once, in one read |

Every configuration is at medium locality unless the table says otherwise, and every monolith
configuration also runs at the large heap.

- **Read mix.** H1's primary workload: `POINT_READ` (a random book's title), `BROWSE` (every book's
  title) and `QUERY` (the borrower of every unreturned loan), in `WorkloadDriver`'s 35 : 20 : 10 read
  proportions, each on a hot branch picked uniformly from W branches drawn once (seed 13).
    - **No fan-out.** `WorkloadDriver`'s query follows a loan's item and its author, which can be in
      another branch or a writer region. This one stays in the branch, so the workload touches exactly
      W branch partitions at every N.
    - **Steady state.** Each iteration opens the model and touches every hot branch once, both
      untimed, then times the operations. Warmup iterations warm the JIT; each iteration reopens a
      fresh copy.
    - **Fixed seeds.** The hot set and the operation sequence (seed 17) are the same in every fork and
      iteration, so fork-to-fork variance is measurement variance.
    - **Cells left out:** W above the model's branch count (W = 256 at 10⁴, which has 112 branches).
    - **The memory window** runs from just before the open to just after the operations, so
      `heap_retained_delta` is what the model holds in steady state.
- **Update and save.** H2's grid. The primary cells, `A` at k = 1 in a cold-open session, and `S` beside them,
  run in both access modes at the warm fork floor (10). The rest is exploratory, at 5 forks: `X` and `O` at k = 1
  in both access modes, and k above 1 and the build session with plain access.
    - **Change kinds**, each made in each of the k branches: `A` edits the title of the branch's first book. `X`
      makes the branch's first loan of one of its own books lend the next branch's first book instead
      (`Loan.item`, no opposite): only the loan's partition changes. `O` gives the branch's first book by a
      shared writer the next branch's first writer as its author (`Book.author`, whose opposite is
      `Writer.books`): the book's partition, the new writer's and the shared writer's change, the root under
      `ROOT`, the writer region under `SHARDED`. `S` adds a loan of the branch's first book to its first
      borrower, in the branch. Looking for `X`'s loan and `O`'s book reads references without resolving them,
      so finding them loads nothing more.
    - **k** (`changes`): the changed branches are spread evenly over the model from branch 2; a change's "next
      branch" is the one after it, which may be another changed branch. Under EMF Transaction each change is a
      command of its own. Cells with k above the branch count are left out.
    - **Sessions** (`session`): `cold_open` opens a fresh copy cold for each iteration, so only what the changes
      touch is loaded and registered. `build_session` is the session that generated and wrote the model, so
      every partition is loaded and, in Tessera, registered, which is what exposes a save's work over the
      registered partitions. It is built once a fork, untimed, in the fork's scratch directory, and every
      iteration changes and saves it again: `A`, `X` and `O` change back and forth, so each iteration changes as
      much as the first. It runs with plain access only, and records no `intra_partition_reference_share`.
    - **Timed:** `update_save_time` (the changes and the save) and `save_time` (the save alone). `files_written` and
      `bytes_written` come from a counting `URIHandler` (`IoCounter`) at the front of the resource set's
      `URIConverter`, which every mode writes through, Tessera's sidecars included; `sidecar_files_written` and
      `sidecar_bytes_written` are the sidecars' share (files other than `.xmi`: the partition catalog and the
      index shards), and `files_deleted` the files the save removed. Tessera's local configuration writes no
      manifest (its manifest commit is not wired into `DefaultPartitionManager`), so there is none to count.
    - **Cost:** about 520 configurations against the 160 of `A` and `S` alone, most at 5 forks: on the order of a
      day on the workstation. `--only change=A --only p.changes=1 --only p.session=cold_open` runs H2's primary
      cells alone, and `--only p.session=build_session` or `--only p.changes=4,16,64` a part of the rest.
- **Fan-out.** `WorkloadDriver`'s `TRAVERSE` through `author.books`, which the plan keeps out of the
  fixed-W conditions: a shared writer's books are in many branches, so the working set is whatever the
  writer's books span. The sample is 8 distinct shared writers drawn uniformly from a fixed seed, by
  position, so choosing loads nothing: under `ROOT` among the root's 20, whose books spread over every
  branch and grow in number with the model; under `SHARDED` among every region's, whose books stay in
  their region's 16 branches. Each writer is one read (a read transaction under EMF Transaction), its
  books read by index, since a load may evict and set proxies in the list. Recorded: `fan_out_time`,
  `writer_time_p50` and `_max`, `books_visited`, `partitions_touched` (the distinct partitions the books
  were in, the realised working set; 1 for the monolith), `partition_loads`, `partition_loads_distinct`
  and `partition_unloads` during the traversal, the memory window from just before the open, and
  residency.
- **Full traversal.** Every object under the root, once, with eviction on: time grows with N in every
  mode; the question is whether a split model's memory (`heap_peak`) stays bounded by B. Each mode walks
  as its application would: the monolith and the hand-split with `root.eAllContents()` (the hand-split
  loading each partition through EMF's containment proxies, its LRU evicting on every load), Tessera
  with `manager.walk(root)`, its walk that lets each partition go as it leaves it (ADR 0014). The walk
  is one read. Recorded: `traversal_time`, `objects_visited` (the same in every mode: the model's
  objects but the root), the loads, distinct loads and unloads during the walk, the memory window from
  just before the open, and residency.
- **Write amplification:** `bytes_written` ÷ `logical_bytes_changed`, the UTF-8 size of the changed
  object's own XMI element after the change (its start tag with every attribute and cross-reference
  set, references as bare IDs, no children), summed over every object the changes alter: the book for `A`, the
  loan for `X` and `S`, the book and both writers for `O`. It is computed from the objects, so it is the same in
  every mode.
- **Reads** (`cold-random-read`, the sweep's read phase, `eviction-budget`): each read picks a branch from
  a hot set of W branches drawn once (the reads' seed), uniformly or by Zipf (probability ∝ 1/rank,
  exponent 1), then one of its books or loans uniformly; it reads one attribute and **follows the
  object's cross-references one hop**: a book's author (the writer's name), a loan's item (the book's
  title) and borrower (the last name). Writer regions are never picked, but an author can be in one.
  Following references is what makes locality matter: under a budget, a reference into another
  partition loads it. The hot set keeps W the same at every model size.
- **Partition-size sweep.** The model size is fixed and the partition size varies:
    - at granularity `branch`, every branch is scaled to about 10 (the shelf-sized level: the extended
      library has no shelves), 89 (today's branch) or 1,000 objects
      (`withObjectsPerBranch`, today's mix of writers, books, borrowers and loans), with as many
      branches as keep the model at the target size;
    - at granularity `book`, branches are today's 89 objects and every book is a partition too;
    - the monolith is today's branches in one file.

    `objects_per_partition` records the level. A level is left out where it would need more than 10⁵
    partitions (target size ÷ objects per partition), the plan's cap, so `book` runs at 10⁴ and 10⁵ only. The
    persist and read phases share the configuration columns and are told apart by metric name.

- **The sweep's byte budget.** H3 compares partition sizes at equal resident bytes, so the read phase's
  budget is in bytes and the same at every level; a partition count would favour small partitions.
    - It counts each resident partition's on-disk XMI bytes (`EvictionEstimators.fileBytes()`), the
      same at every level, so no expansion factor is needed.
    - **The root partition counts 0.** It stays resident whatever the budget, because the eviction
      manager protects an in-use model's root. Its size depends on the level and the hub policy: it
      holds a proxy per child partition and, under `ROOT`, the shared writers. At 10⁵ objects it ranges
      from about 47 KB to 710 KB. Counting it would leave each level a different budget for the
      partitions the reads touch.
    - The budget holds a few of the largest partitions, so the largest level is evicting, not
      thrashing on a budget smaller than one partition. On disk a branch is about 1.3 KB at 10
      objects, 10 KB at 89 and 114 KB at 1,000, and a book about 0.3 KB. The full profile's
      512 KiB is about four 1,000-object branches; the smoke profile's 32 KiB is three 89-object
      branches, or about 25 of 10 objects.
    - `resident_bytes` records what the budget counted at the end of the reads.
- **Eviction budget:** at a fixed 10⁵ objects (1,123 branches), budgets from one partition to all of
  them (the root, every branch and, under `SHARDED`, every writer region). Its reads touch a book or
  loan and its references, where the harness only touched the branch. The monolith, with no budget, is
  the reference line.

**Metrics.**

| Metric | Unit | Experiments | Meaning |
|---|---|---|---|
| `open_first_access_time` | ns | cold-start | Open the model and read one book's title |
| `open_time` | ns | cold-random-read, partition-size-sweep (read) | Load the first resource: the whole monolith, or Tessera's root partition |
| `read_time` | ns | cold-random-read, partition-size-sweep (read), eviction-budget | The reads |
| `read_latency_p50`, `_p95`, `_p99`, `_max` | ns | cold-random-read, partition-size-sweep (read), eviction-budget | Per-read latency percentiles over the fork's reads (nearest rank) |
| `resources_loaded`, `resources_reloaded`, `resources_unloaded` | count | cold-start (loaded only), cold-random-read, partition-size-sweep (read), eviction-budget | Distinct resources loaded during the operation; loads of a resource loaded before (reloads after eviction); unloads (evictions). From EMF's `isLoaded` notifications |
| `open_read_time` | ns | cold-random-read, partition-size-sweep (read) | Both together |
| `persist_time` | ns | partition-size-sweep (persist) | Write the model generated in memory: the monolith's save, Tessera's `partition()` or the hand-split's `split()` |
| `xmi_files` | count | partition-size-sweep (persist) | XMI files written: 1 for the monolith, one per partition for Tessera |
| `bytes_on_disk` | bytes | partition-size-sweep (persist) | Total size of every file written, sidecars included (apparent size) |
| `resident_resources` | count | cold-random-read, partition-size-sweep (read), eviction-budget, read-mix | Resources loaded at the end: 1 for the monolith; resident partitions for Tessera |
| `resident_bytes` | bytes | cold-random-read, partition-size-sweep (read), eviction-budget, read-mix (split modes only) | On-disk bytes of the resident partitions other than the root, at the end: what a byte budget counts |
| `read_mix_time` | ns | read-mix | All the operations |
| `op_time_p50`, `op_time_p95`, `op_time_p99` | ns | read-mix | Operation-time percentiles over the iteration's operations (nearest rank) |
| `point_read_time_p95`, `browse_time_p95`, `query_time_p95` | ns | read-mix | The 95th percentile per operation type |
| `partition_loads`, `partition_unloads` | count | read-mix | Resource loads and unloads during the operations, from EMF's `isLoaded` notifications: for the split modes, reloads and evictions (above 0 when W > B, the plan's manipulation check); 0 for the monolith |
| `update_save_time`, `save_time` | ns | update-save | The change and the save, and the save alone |
| `files_written`, `bytes_written` | count, bytes | update-save | Every file the save writes, and its bytes: the monolith's one file, the hand-split's changed partitions, Tessera's changed partitions and sidecar shards |
| `sidecar_files_written`, `sidecar_bytes_written`, `files_deleted` | count, bytes, count | update-save | The sidecars' share of the writes (0 for the monolith and the hand-split), and the files the save deleted |
| `logical_bytes_changed`, `write_amplification` | bytes, ratio | update-save | The changed object's own XMI element, and `bytes_written` over it |
| `intra_partition_reference_share` | ratio | every scenario | The share of the model's cross-references (every reference value but containment) whose target sits in the referrer's partition, at the configuration's granularity (branch partitions for the monolith); computed when the model is prepared |

Every timed operation except `persist_time` also records the memory window:

| Metric | Unit | Meaning |
|---|---|---|
| `heap_used_before`, `heap_used_after` | bytes | Settled heap before and after the operation |
| `heap_retained_delta` | bytes | `heap_used_after − heap_used_before`: heap the opened model retains |
| `heap_settle_rounds_before`, `heap_settle_rounds_after` | count | GC rounds the settle took |
| `heap_settled` | flag | 1 if both readings settled, 0 if either hit the round limit |
| `heap_peak` | bytes | The highest heap occupancy observed during the operation: the largest pre-collection occupancy any collector's notification reported, or the heap used at the window's start or end. A lower bound on the true peak, close to it in practice since a collection starts when the heap fills |
| `gc_pause_count`, `gc_pause_time` | count, ms | Pause collections during the operation |
| `gc_concurrent_count`, `gc_concurrent_time` | count, ms | Concurrent-cycle collections during the operation |
| `rss_before`, `rss_after`, `rss_peak` | bytes | Process resident set and its high-water mark (Linux only; omitted elsewhere) |

The persist phase records the `gc_*` metrics and `heap_peak` only.

### `summary.csv`

One row per configuration (every configuration column of `measurements.csv`) and metric (`metric`,
`unit`), pooling every measured iteration of every fork. Columns:

- the configuration columns and the metric, as in `measurements.csv`, with the columns from
  `hub_policy` on appended at the end;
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
- **`jvm`:** per heap series (`equal` and `large`):
    - the requested and the forks' actual flags, and whether every fork of the series had the same;
    - `-Xms`, `-Xmx`, the GC chosen and the collectors, and the forks measured;
    - maximum heap.

    Also the series prepare forks ran at (`large`), and the environment variables removed.

- **`host`:** CPU model, logical processors, total RAM, OS, version and release.
- **`storage`:** filesystem type of the work directory and of the results directory.
- **`software`:** EMF bundle versions read from the jars on the class path, and the Tessera version.
- **`memory_method`:** the method used, and where RSS came from.
- **`runner`:** experiments, configurations, forks, timeout and outcome counts.

It never contains a host name, a user name or an absolute path.

### `failures.csv` and `sha256.csv`

`failures.csv` lists every prepare or measure fork that exited non-zero or timed out, with its
configuration, phase, exit code (−1 for a timeout) and the last line of its output, with the
configuration's other columns appended, then:

- `xmx_mb`: the fork's `-Xmx`, in MiB;
- `error_class`: `OutOfMemoryError` if the log names one anywhere, `timeout`, else the simple name of the
  first exception or error the log names, or `exit`.
- `variant` and `access_mode`, last, as in `measurements.csv`.

A monolith that runs out of the equal heap is a row here: mode, size, `heap_series` `equal`, `xmx_mb`
and `OutOfMemoryError`. It holds only a header when nothing failed. `sha256.csv` holds the SHA-256 of the four other files.

## Hand-split baseline

`HandSplitModel` (package `benchmark.handsplit`) is the plain-EMF baseline of workstream 1: what a
careful EMF team writes without Tessera for these workloads. The plan's
[workstream 1](experiment-plan.md#workstream-1-hand-split-emf-baseline) has the full design and every
deliberate omission. In brief:

- **Plain EMF only.** `HandSplitImportRuleTest` fails if it names any class of this project outside its
  package.
- **Same layout as Tessera.** One resource per fragment root, `partitions/<id>.xmi`, with containment
  proxies between them. `HandSplitParityTest` checks the files are byte-identical to Tessera's.
- **Lazy loading** is EMF's proxy resolution.
- **Memory bound:** an LRU over loaded resources, run on every load, ordered by load as Tessera's is under
  EMF navigation. It counts the same unit as Tessera (resources with the root counting 1, or on-disk bytes
  with the root counting 0) and never unloads the root. It saves a modified victim before unloading it,
  and swaps an empty proxy in for the evicted tree.
- **Saving** saves only the resources EMF's modification tracking marks as modified.
- **Size:** 249 non-blank, non-comment lines; application code calls into it at 5 places.

**B = 1 holds the root, the partition being read and the one read before it.** The root counts 1.
Neither mode's eviction pass after a load evicts:

- the partition just loaded, which is being read;
- the one loaded before it. EMF's content iterators resolve one element ahead, so a walk's next load
  comes before the walk has received the partition loaded last.

So at B = 1 a read keeps its partition and the previous one, two over budget, and the next read evicts
the oldest. The same applies under a byte budget smaller than one partition (`HandSplitModelTest`).
Tessera also spares the partitions containing the one loaded, and the last one loaded at each level of
partition nesting; the hand-split partitions one level only.

History, from the [plan's findings](experiment-plan.md#findings):

- until the first equivalence suite's fixes, both modes evicted a partition inside its own load, and
  the read got an empty proxy;
- until #32, they evicted the partition loaded before it, and a walk at B = 2 read most of the model as
  proxies.

## Model generator

The experiments' model generator is `ExtendedLibraryGenerator`, in `src/experiments/java`, package
`com.humanfactor.emf.partitioning.benchmark.data`. It extends the workload package's
`LibraryDataGenerator`, which generates an extended-library model of branches holding writers, books,
borrowers and loans, from a seed and with power-law skew.

**`Config.defaults(seed, branches)` reproduces `LibraryDataGenerator.Config.scale(seed, branches)`
object for object.** It makes the same random draws in the same order, and
`ExtendedLibraryGeneratorTest` proves it over several seeds and sizes. Every extension below is off in
the defaults.

| Setting | Values | What it controls |
|---|---|---|
| `hubPolicy`, `regionSize` | `ROOT` (default), `SHARDED` | Where the shared writers live. `ROOT` puts them in the root library: since `Writer.books` is the opposite of `Book.author`, they collect a reference from every cross-partition book, so the always-resident root partition grows with the model. `SHARDED` gives every `regionSize` branches a *writer region* of their own, named `Writer region k`. It is a library under the root's `branches`, so a partition, and those branches' cross-partition authors come only from it, so no partition grows with the number of branches |
| `crossAuthorTarget` | `SHARED_WRITERS` (default), `OTHER_BRANCHES` | Whether a cross-partition author is a shared writer, or a local writer of a random earlier branch (no shared writers are then generated) |
| `crossPartitionProbability` | 0.2 (default) | How often a book's author, or a loan's item, is in another partition |
| `withObjectsPerBranch(s)` | default 89 | Each branch at exactly `s` objects, in today's mix of 8 writers : 40 books : 15 borrowers : 25 loans; at least 4 |
| `forObjects(seed, n)`, `withObjects(n)` | | The branch count that brings the model closest to `n` objects, writer regions included; for example 11,236 branches for 10⁶ |
| `LibraryMetamodel.dynamic()` / `.generated()` | | Dynamic EMF from `extlibrary.ecore`, or the generated `examples.extlib` classes from the same `.ecore`. They produce the same model, but memory per object differs |

**What a generated model provides.**

- **Branches and regions:** `GeneratedModel` lists the real `branches` and, separately, the writer
  `regions`. Both are children of the root's `branches` feature, so a workload should pick from
  `branches`.
- **Size:** `Config.expectedObjects()` gives the total object count before generating.
- **Deterministic IDs:** `ExtendedLibraryGenerator.assignIds(resource, seed)` gives every object an
  `xmi:id`, `o<seed in base 36>-<index in base 36>` in containment order.
    - Call it after adding the root to an `XMLResource` and before partitioning.
    - Tessera keeps existing IDs, so partitions are named after them and every mode and fork shares
      them. The test checks this by partitioning, reopening cold, and finding a branch and a book by
      their generated IDs.

Every scenario and both JMH microbenchmarks use this generator (see
[Scenarios and their metrics](#scenarios-and-their-metrics)); the deprecated harnesses in `src/main`
still use `BenchmarkModel`.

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

## Heap breakdown

`heap-breakdown` ([plan, workstream 4](experiment-plan.md#workstream-4-memory-split-into-four-terms))
splits the heap into terms, to show which grow with the model's total size N and which with the
working set. Tessera and the hand-split, W = 64 hot branches, B = W + 1 partitions (the root counts),
R ∈ {0, 1,000} objects held by the application, both hub policies, N ∈ {10⁴, 10⁵, 10⁶, 3·10⁶}; the
smoke profile runs N = 2,000, W = 2, R ∈ {0, 50}. 3 forks per cell, all at the large heap (dump forks
are never timed).

**Partition size** is a second factor: at N = 10⁵ and 10⁶, partitions of 10 and 1,000 objects beside
the sweep's 89 (`objects_per_partition`), at R = 0, with the working set held equal in objects
(W = 570, 64 and 6 partitions; the smoke profile adds s = 10 at W = 18). With N fixed the partition
count P moves on its own, which separates per-object from per-partition growth.

Each fork reads the settled heap with an empty resource set and manager (`M_runtime`), opens the model,
and takes three checkpoints: `cold` (the root only), `touched` (the W hot branches read) and `evicted`
(W further branches read, so the hot set is evicted). At each it settles the heap, dumps it
(`HotSpotDiagnosticMXBean.dumpHeap(file, live = true)`) and splits the dump with the checked-in
analyser in `benchmark.heap`:

1. **`HeapGraph`** reads the HPROF file into a compact graph. Shallow sizes follow MAT's rule for a
   64-bit JVM with compressed references: a 12-byte header, each class level's fields rounded up to
   4 bytes, the object to 8; arrays a 16-byte header. A `java.lang.ref.Reference`'s `referent` is not
   an edge, so what only weak or soft references reach counts as unreachable (`dump_unreachable`).
2. **`Dominators`** builds the dominator tree (Cooper, Harvey and Kennedy's algorithm). An object
   reachable from two owners is attributed to their closest common dominator, so nothing is counted
   twice.
3. **`HeapBreakdown`** walks the tree from the GC roots, giving each object the term of the first
   classified object on its dominator chain:
    - the `ApplicationHolder` → `M_application`;
    - a model object (`DynamicEObjectImpl`, or a generated `extlib` class) → `M_resident`, sub-term
      `stubs` if it is a proxy, `evicted_subtree` if it is a proxy inside a proxified tree, else
      `objects`; a loaded resource → `M_resident` (its ID maps);
    - a `URI` no single object dominates → `M_resident.stubs`: a partition's base URI, shared by the
      proxy URIs of every stub pointing into that partition;
    - an unloaded resource, the resource set, or any Tessera or hand-split class → `M_metadata`, by
      class (`M_metadata.<Class>`, `M_metadata.unloaded-resource`, `M_metadata.resource-set`);
    - under EMF Transaction, its editing domain, command stack, change recorder and recorded changes,
      in Tessera (whose domain and stack subclass EMF Transaction's) and the hand-split alike →
      `M_metadata.transaction`;
    - anything else → runtime (`dump_runtime`).

The analyser's sizes match Eclipse MAT's exactly on the classes compared (shallow and retained), and
`HeapBreakdownTest` checks exact retained sizes on dumps of known objects. Set
`HEAP_BREAKDOWN_KEEP_DUMPS` to a directory to keep every dump; `HeapBreakdown DUMP HOLDER-CLASS` prints a
kept dump's terms, and MAT opens it.

| Metric | Unit | Meaning |
|---|---|---|
| `M_runtime` | bytes | Settled heap before the model opens: JVM, classes, metamodel, an empty resource set and manager |
| `M_metadata@c`, `M_resident@c`, `M_application@c` | bytes | The three terms at checkpoint `c` (`cold`, `touched`, `evicted`) |
| `M_resident.objects@c`, `M_resident.stubs@c`, `M_resident.evicted_subtree@c` | bytes | `M_resident`'s sub-terms: loaded model objects and loaded resources' ID maps; proxies standing in for unloaded partitions, with the partition URIs they share; the inside of a proxified tree an evicted partition leaves while its old root is still held |
| `M_metadata.<kind>@c` | bytes | `M_metadata` by class or kind |
| `heap_used@c` | bytes | Settled heap |
| `M_residual@c` | bytes | `heap_used − M_runtime − M_metadata − M_resident − M_application`; the smoke test requires it within 10% of `heap_used` |
| `dump_live@c` | bytes | The dump's strongly reachable total; `heap_used − dump_live` is the gap between the settled reading and the dump: about 1.4 MiB in every cell, at both heap sizes, and already in `M_runtime`, so it cancels in the residual |
| `dump_runtime@c`, `dump_unreachable@c` | bytes | The dump's runtime objects; what only weak or soft references reach |
| `dump_intern_pools@c` | bytes | Of `dump_runtime`, what EMF's global intern tables retain (`URI`'s pool and `CommonUtil`'s string pool). They grow with the distinct URIs and strings interned, so with the stubs, but no model object owns them, so they stay in runtime and show up in the residual |
| `stubs@c` | count | Proxy objects in the dump |
| `registered_partitions@c`, `resident_partitions@c` | count | Tessera's `statistics()` |
| `pass_branches` | count | Branches the eviction pass touched: W, or fewer when the model has under 2·W branches |
| `branch_partitions` | count | P, the model's branch partitions, for the per-partition fit |

`tools/heap_breakdown_report.py RUN-DIR [--out DIR]` prints each term's median over forks at every N,
per partition size, with its slope over N: Theil–Sen over the per-fork values of log(term) against
log(N), with a percentile bootstrap 95% interval (2,000 resamples of the forks within each size; the
plan's [Statistics](experiment-plan.md#statistics)). Where a run has more than one partition size, it
also fits each term as a + b·N + c·P over the R = 0 cells and prints b (bytes per object) and c (bytes
per partition), each with a bootstrap interval. With one fork per cell the intervals collapse to the
estimate. `--out DIR` writes the plan's deliverables: `memory-decomposition.csv` (every term per cell
and size: median, quartiles, range, forks, slope and interval), `per-object-partition.csv` (the fits)
and one stacked-area figure per mode, `heap-breakdown-<mode>.svg` (the terms against N at 89 objects a
partition and R = 0, a panel per hub policy and checkpoint; light and dark).

## Adding an experiment

Implement `runner.Scenario`, with:

- `name()`;
- `configurations(profile)`, the design points for each profile;
- `prepare(...)`: build and persist, not timed;
- `measure(...)`: run once and record metrics.

Then register the scenario in `runner.Scenarios`. A scenario that needs package-private benchmark
classes, like `ColdStartScenario`, lives in the `benchmark` package under `src/experiments/java`.

**Adding a microbenchmark.**

1. Write a JMH benchmark class in `src/jmh/java`. Its `@Param` fields `mode` and `branches` are set
   from the configuration.
2. Add a `JmhMicrobenchmark` subclass naming it and mapping each `@Benchmark` method to a metric name.
3. List that subclass in
   `src/jmh/resources/META-INF/services/com.humanfactor.emf.partitioning.benchmark.runner.Microbenchmark`.
