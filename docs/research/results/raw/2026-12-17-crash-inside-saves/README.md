<!-- SPDX-License-Identifier: EPL-2.0 -->
# Crash points inside saves, measured (exploratory, 2026-12-17)

The first measurement of the equivalence harness's crash check inside saves
(`EquivalenceRun.checkCrashesInsideSaves`): after each of Tessera's storage writes and deletes, the stored model is
read cold by another manager, as a process would read it after a crash there, and compared with the models a crash
may leave (the model as last saved, or as at an operation boundary since, or the model after the operation). One that
is none of them is *torn*. See the [save journal proposal](../../../proposal-save-journal.md).

**How it was made.** `CrashInsideSaveTest`, on branch `claude/crash-fault` from `main` at `8858fe8`, with two print
statements added to it for this run and then removed: the move case (cell seed 1, 66 objects, `ROOT` hubs, budget 64,
on files; `MOVE_BOOK` of the first branch's first book to the second branch, then `SAVE`), and the random case (cells
with seeds 1 to 4, 66 objects, `SHARDED` hubs, budget 4, on files and on the in-memory S3 store, plain access, each a
sequence of 30 generated operations without `FAULT`, `FAULT_READ` or `OTHER`, then the closing save and reopen). On a
cloud machine; counts, not timings, so the machine does not matter.

`output.txt` holds what the two cases printed: per random sequence, the crash points judged and how many were torn or
unreadable; for the move case, the same and the first torn point, with the first line in which the stored model
differs from the model after the save.

| Storage | Crash points | Torn | Unreadable |
|---|--:|--:|--:|
| Files | 163 | 43 | 0 |
| S3 (in memory) | 177 | 50 | 0 |
| Both | 340 | 93 (27%) | 0 |

`sha256.csv` holds each file's checksum.
