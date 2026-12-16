<!-- SPDX-License-Identifier: EPL-2.0 -->
# Deferred ID references as Tessera's default (exploratory, 2026-12-16)

The workbench bench at 10⁶ objects, as tier B of the
[workbench validation](../2026-12-15-fe447a5-workbench-validation/README.md) ran it, but reading by navigation and
with 3 forks a size, on a cloud machine. Neither run sets any load option in the bench's measuring fork, so each
measures what an application using Tessera's defaults gets.

- `before/`: Tessera as on `main` after #170 (the bookkeeping fix), which loads partitions with EMF's default,
  resolving an ID reference met before its target by searching the partition.
- `after/`: the same, with `defer-default.patch.txt` applied, the core change of this branch: the manager's
  resource set defers ID references by default, and every partition load takes the resource set's load options.

Both ran from a scratch merge, never pushed, of `claude/bench-method` at `3114c7b` and the bookkeeping fix. The
models are `original-n1000000-s{10,89,1000}.xmi`, written by `WorkbenchValidationModels` (seed 1). Each CSV is the
bench's output for one size, workloads `follow` and `persist`. `sha256.csv` holds each file's checksum.

Medians of 3 forks:

| s = 10 / 89 / 1,000 | p50 read latency | p95 read latency | Persist time |
|---|---|---|---|
| Before | 0.26 / 2.39 / 11.12 ms | 11.84 / 7.67 / 23.71 ms | 12.95 / 7.20 / 5.60 s |
| After | 0.26 / 2.11 / 5.00 ms | 11.73 / 7.30 / 13.89 ms | 11.82 / 6.40 / 5.76 s |
