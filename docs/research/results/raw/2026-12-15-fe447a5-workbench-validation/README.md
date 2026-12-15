<!-- SPDX-License-Identifier: EPL-2.0 -->

# Workbench bench against the study's partition-size result

The runs that test phase 2's done-criterion in the
[workbench proposal](../../../proposal-workbench.md#phase-2s-done-criterion-written-before-the-runs-2026-12-15),
whose rules were written and pushed before either run. Made by `tools/research/workbench_validation.sh` and judged
by `tools/research/workbench_validation.py`, on a cloud machine (4 CPUs, 15 GB), JDK 21, plain access, dynamic
objects.

| Run | Objects | Sources | Forks a cell | Heap | Commit |
|---|--:|---|--:|---|---|
| `A/` | 10⁵ | original, twin at scale 1 | 10 | 1g | `289bc99` |
| `B/` | 10⁶ | original, twin at scale 1, twin at scale 10 of the 10⁵ model | 5 | 3g | `fe447a5` |

`fe447a5` differs from `289bc99` only in how the workbench loads a model file (it resolves XMI ID references after
the whole file is read). That step is untimed; it made run A's preparation slow, not its measurements.

Each source and size has:

- `<source>-n<objects>-s<objects-per-branch>.csv`: every fork's metrics, as `bench --csv` wrote them;
- the same name `.txt`: the bench's text report;
- for twins, `twin-….txt` and `twin10-….txt` in `B/`: the twin's comparison with its original.

`result.md` in each run is the judgement; `models.txt` lists the generated models; the models themselves are not
kept (about 100 MB each at 10⁶) and are rewritten exactly by `WorkbenchValidationModels` with seed 1.
