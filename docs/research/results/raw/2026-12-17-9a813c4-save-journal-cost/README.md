<!-- SPDX-License-Identifier: EPL-2.0 -->

# What the save journal costs a save, 2026-12-17

Raw output behind the cost in [ADR 0018](../../../../adr/0018-a-save-commits-through-a-journal.md). Exploratory: on a
4-core cloud machine, not the confirmatory workstation; the ratios, not the times, are what carry over.

Both runs are the confirmatory runs' H2 primary cell: `update-save`, change kind A, k = 1, cold open, hub policy
`SHARDED`, plain access, the equal 1 GiB heap, Tessera with the EMF bookkeeping and XMI sidecars, at 10,027 and
1,000,051 objects, 5 forks of 20 saves a size. They ran one after the other, from separate worktrees:

| Directory | Code |
|---|---|
| `main-ad8a8ad/` | `main` at `ad8a8ad`, before the journal |
| `journal-9a813c4/` | `claude/save-journal` at `9a813c4`, with it |

The command, from each worktree:

```bash
EXPERIMENT_ACCESS=PLAIN mvn -q -Pexperiments test-compile exec:exec -Dexperiment.profile=full \
  "-Dexperiment.args=--experiment update-save --only change=A --only p.changes=1 --only p.session=cold_open \
  --only hub=sharded --only size=10027,1000051 --mode tessera --forks 5 --bookkeeping emf --sidecars xmi \
  --allow-dirty --out OUT --work WORK"
```

| `save_time`, 100 saves a cell | 10,027 objects | 1,000,051 objects |
|---|--:|--:|
| `main`, median (quartiles) | 4.19 ms (3.74–4.82) | 6.40 ms (5.72–7.25) |
| journal, median (quartiles) | 4.65 ms (4.15–5.30) | 6.85 ms (6.14–7.87) |
| ratio of medians | 1.11 | 1.07 |

A one-change save wrote 9,808 bytes in 1 file before, and 19,651 bytes in 3 files with the journal: the partition's
bytes twice, staged and in place, and the journal of 35 bytes. The runner counts writes, not the journal's deletes
of itself and its staged file.
