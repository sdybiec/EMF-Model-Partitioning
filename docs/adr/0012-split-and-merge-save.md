# 0012 — A split or a merge is a save (2.0)

**Status:** Accepted, for 2.0 · **Spec:** §14.8

## Context

Before 2.0, `promoteToPartition` and `inlinePartition` changed the cut in memory and left it for the next
`save()`. Between the two, the session held a cut the store did not: a partition with no stored copy after a split;
after a merge, a partition gone from the model whose stored copy the parent still named. Anything could happen in
that window, for as long as the application liked: edits, more splits and merges, `refresh`, `releaseModel`,
`deleteModel`, undo and redo, eviction passes, another session's commits, a crash. Each had to do the right thing in
a state that existed only there, and the equivalence property and the exhaustive sequences kept finding cases that
did not: findings 5, 6, 13, 18, 39, 40 and 43–46 of the
[experiment plan](../research/experiment-plan.md#findings), and the fixes of #63 and #65.
The granularity controller already saved after each of its own splits and merges.

The full case is the [proposal](../research/proposal-split-merge-save.md).

## Decision

**A split or a merge saves, before and after the change of cut.** Each call, as one operation under the structural
lock:

1. saves what is unsaved, as `save()` does (maintenance, then each changed partition with the store's CAS);
2. changes the cut in memory (`Repartitioner.apply`, as before);
3. saves again: the partitions the change touched, the sidecars, then the deletes.

The eviction pass comes when the operation ends, after step 3. A split of an object that roots a partition already
changes nothing and saves nothing.

**Batch forms.** `promoteToPartitions(Collection<EObject>)` and `inlinePartitions(Collection<Partition>)` make one
plan and save once, so a parent is written once, not once a child.

**Refused inside an open write transaction** (EMF Transaction): a transaction's changes reach maintenance when it
commits, and a save inside it would write partitions whose changes maintenance has not seen. The calls throw
`IllegalStateException` there.

**Unsaved edits are saved with the call.** The alternatives were to refuse when anything is unsaved, or to save only
the partitions the change touches; the second brings back a per-partition save path, which ADR 0011 removed.

## Consequences

- **Breaking.** The calls write to the store, and save every unsaved change with them. They throw what `save()`
  throws: `ConflictException`, `UncheckedIOException`. An application that split or merged and then dropped the
  change with `refresh` or `releaseModel` can no longer; taking back a merge is a split, and the reverse.
- **Breaking.** Under EMF Transaction, the calls are refused inside an open write transaction.
- **A failed save still leaves the unsaved cut.** If step 1 fails, the cut is unchanged. If step 3 fails, the cut is
  changed in memory and not wholly stored, the state these calls used to leave, and the next `save()` completes it;
  `refresh` and `releaseModel` still undo an unsaved merge or split. So the deferred delete, the guard that hides
  queued copies, the token check and the undo paths stay: they are reached only after a failed save.
- **What the tests must cover shrinks.** While saves succeed, a split or a merge followed by other operations is
  the same sequence as one with a `save()` after it. Tests of the unsaved cut reach it through the package-private
  `promoteUnsaved` and `inlineUnsaved`, which leave the state a failed step 3 leaves.
- **A loop of single splits under one parent writes the parent once a call**: the bytes written grow with the square
  of the loop. Use the batch forms; the streaming re-cut example does.
- Partial saves (findings 32–36) are untouched: a save that fails part-way still leaves the store part old, part
  new. An atomic save through the manifest (ADR 0007's protocol) is the change that would address them.
