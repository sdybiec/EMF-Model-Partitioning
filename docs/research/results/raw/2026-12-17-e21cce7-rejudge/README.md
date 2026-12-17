<!-- SPDX-License-Identifier: EPL-2.0 -->
# Re-judging the workbench bench against the study's runner (2026-12-17)

The run that the workbench proposal's
[re-judging rules](../../../proposal-workbench.md#re-judging-phase-2-written-before-the-run-2026-12-16) were written
for, before it: both parts on `e21cce7` (`main` with #170, #171 and #172, a clean tree), one after the other on one
cloud machine, from 8:10 PM to 8:41 PM Eastern on 2026-12-16.

- `runner/`: the study's own runner for the 10⁶-object H3 reference cells, `--experiment partition-size-sweep --mode
  tessera --bookkeeping emf --sidecars xmi --only size>=900000 --only hub=sharded --only locality=medium --only
  access_mode=plain`, full profile, its own 10 forks a cell, output as written (its `sha256.csv` verified).
- `bench/`: `tools/research/workbench_validation.sh <dir> B`, 5 forks a cell: per source and size, the bench's CSV
  (`--csv`), its text report and its log; `models.txt` and `twin-*.txt` from writing the models and twins; `commit.txt`
  and `java.txt`. `result.md` is that script's own judgement against the study's numbers (the first criterion);
  `rejudge.md` is `tools/research/workbench_rejudge.py runner/measurements.csv bench bench/rejudge.md`, the
  judgement under the re-judging rules. The models themselves are not kept; `WorkbenchValidationModels` (seed 1) and
  the twin commands in the script rewrite them.

`bench/sha256.csv` holds the checksum of each file under `bench/`.
