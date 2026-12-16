<!-- SPDX-License-Identifier: EPL-2.0 -->
# Why the bench differed from the study's runner (exploratory, 2026-12-16)

Diagnostic runs on a cloud machine, not a test of any rule: they find why the workbench bench's reads at 1,000
objects a partition, and its persist at 10, differed from the study's runner on the same machine. The write-up is in
the [workbench proposal](../../../proposal-workbench.md#why-the-bench-differed-exploratory-2026-12-16).

**Code.** A scratch merge, never pushed, of `claude/bench-method` at `3114c7b` and `claude/emf-bookkeeping-register`
at `fa54d58` (the bookkeeping fix), so the bench and the runner both had the fix. `with-deferral/` adds one line to
the bench's measuring fork, the change committed as `1d07574`: `Workbench.deferIdReferences(resources)`.

**Models.** The tier B originals, `original-n1000000-s{10,89,1000}.xmi`, written by `WorkbenchValidationModels`
(seed 1) as in [tier B](../2026-12-15-fe447a5-workbench-validation/README.md).

**Files.**

- `without-deferral/s{10,89,1000}.csv`: the bench, `--read-by navigation`, otherwise as tier B, 3 forks a size.
- `with-deferral/s{10,89,1000}.csv`: the same, with ID references deferred in the measuring fork.
- `runner-profile/measurements.csv`: one fork of the study's runner at s = 1,000, `--bookkeeping emf --sidecars xmi`,
  recorded with Java Flight Recorder (1 ms sampling) through `--jvm-arg -XX:StartFlightRecording=...`.
- `bench-profile/b.csv`: one bench fork at s = 1,000 without deferral, recorded the same way.
- `profiles.txt`: where the samples inside each run's reads fall, from `readprof.py.txt`; and, from a second pair of
  forks recording every file read (`jdk.FileRead`, threshold 0), the partition and sidecar bytes each read phase
  read, from `ioprof.py.txt`. The recordings themselves are not kept.

`sha256.csv` holds each file's checksum.
