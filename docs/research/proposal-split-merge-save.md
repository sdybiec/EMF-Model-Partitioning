<!-- SPDX-License-Identifier: EPL-2.0 -->

# Proposal: a split or a merge is a save

**Status:** accepted, for 2.0, with the two decisions below (2026-12-03), and implemented: the decision is
[ADR 0012](../adr/0012-split-and-merge-save.md), and this page is kept as its background.

**Decided:**

- **4.1:** a split or a merge saves the edits that are unsaved when it is called.
- **4.6:** both are refused inside an open EMF Transaction write transaction.

**The decision asked for:** should `promoteToPartition` and `inlinePartition` save, instead of leaving
their change for the next `save()`?

**Recommendation:** yes, with a batch form of each call, and before 2.0 is tagged. The gain is smaller
than "the unsaved state disappears": the state stays reachable through a save that fails
([section 6](#6-what-goes-away-and-what-stays)). What disappears is every way to reach it while saves
succeed.

## 1. Today

`promoteToPartition(object)` (a split) and `inlinePartition(partition)` (a merge) change the cut in
memory and return. Their documentation says "call `save()` to persist". Between the call and the save,
the session holds a cut the store does not have:

| After | In memory | In the store |
|---|---|---|
| a split | a partition in state `NEW`, with no stored copy; its parent changed | the parent, still holding the content |
| a merge | the partition unregistered; its content in the parent, changed; its catalog and index entries gone; its stored copy queued for deletion and hidden from this session | the partition's copy, and a parent that still names it |

The application may do anything in that window, for as long as it likes: edit, move, split or merge
again, remove, `refresh`, `releaseModel`, `deleteModel`, undo and redo. Eviction passes run in it.
Another session may commit to the store in it. The process may crash in it. Each of those has to do the
right thing in a state that exists only there.

The save itself already has to pass through the same state: its reconcile makes and deletes partitions
before its writes. So the code for the state cannot all go. What can go is the open-ended window.

Two callers already close the window themselves. `DefaultGranularityController.apply` calls `save()`
straight after each split and merge. The specification describes a split as the enforcement path
followed by the commit (§14.1, §14.5), not as an edit left pending.

## 2. What the window has cost

The findings that involve a manual split or merge
([experiment plan, findings](experiment-plan.md#findings)), and whether the sequence that showed each
one would still be reachable under this proposal while saves succeed:

| Finding | What happened in the window | After the change |
|---|---|---|
| 5 | a moved object was promoted before the save reconciled the move | unreachable: the move is saved first |
| 6 | a merge left references made since the last save naming the deleted partition | unreachable: none are unsaved at the merge |
| 13 | until the parent's next save, the merged partition's index entry was missing | unreachable |
| 18 | a merge deleted a file that hrefs to a pending move still named | unreachable: no move is pending |
| 39 | another session, or a crash, saw the store between the merge and the save | the window is the call itself; the save's order (writes, sidecars, deletes) stays |
| 40 | a nested partition's container was read after a merge and before the save | unreachable as found; the merge's rewrite of nested partitions stays |
| #63 | another session committed to the merged partition before the save | a race inside the call; the token check stays |
| #63 | a merge, a split of the same object and a removal before one save | unreachable |
| #65 | `refresh` or `releaseModel` after an unsaved merge | unreachable |
| 29, 42 | an undo after a merge or a split | reachable: the undo comes after the call either way |
| 30 | `FORCE` eviction of a partition never saved | reachable only for a model not saved yet |
| 33, 34, 36 | a delete that failed | reachable: a failed save |
| 43, 44 | `refresh` of a partition, a referrer or the partition a split came out of, between a split or a merge and the save ([question 4](#9-open-questions)) | unreachable |
| 45 | `refresh` after a save that stored a merge and then failed ([question 4](#9-open-questions)) | reachable: a failed save |
| 46 | `refresh` after the merge of a partition never saved | unreachable |

Nine of the fifteen rows are sequences that could no longer be written, and two more shrink to a race
inside the call. Those up to finding 42 are fixed on main, where depth 3 of the
[exhaustive sequences](README.md) is clean in all 16 cells. Findings 43 to 46 came after: 43 to 45 by reading the save for this proposal, and 46
by the refresh operation the equivalence property gained to reach them. They are fixed on the branch
`claude/refresh-after-repartition`, not yet on main.

## 3. The proposal

**A split or a merge leaves the model saved.** Each call does three things as one operation, under the
manager's structural lock:

1. **Save** what is unsaved, exactly as `save()` does: maintenance, then every changed partition.
2. **Change the cut** in memory, as today (`Repartitioner.apply`).
3. **Save** again: the partitions the change touched, the sidecars, then the deletes.

The cut therefore changes on a model that is saved and reconciled, and the call returns with the saved
rules (S1–S4 of `PartitionInvariants`) holding, as they hold after `save()`. `promoteToPartition`
returns a partition that has a stored copy. The pass that ends the operation may evict it at once, or
its parent, without a further save.

**Batch forms.** `promoteToPartitions(Collection<EObject>)` and
`inlinePartitions(Collection<Partition>)` make one plan and save once. `Repartition` already holds
lists, so this is the existing mechanism with more than one entry.

**Nothing else changes.** `save()`, the reconcile, the order inside a save, the deferred delete and the
conflict check all stay as they are.

## 4. The questions this has to answer

### 4.1 Unsaved edits at the call

**Decided: save them.**

The call writes to the store although the application did not call `save()`. Three ways to treat edits
that are unsaved when it is called:

- **Save them (recommended).** Step 1 above. A split or a merge becomes a commit point for everything
  unsaved, which the documentation must say.
- **Refuse.** Throw unless the model is saved. Strictest, and the application keeps every commit point,
  but each caller needs a `save()` first, and the controller and the guides would add one.
- **Save only the partitions the change touches.** This brings back a per-partition save path, which
  ADR 0011 removed because of the bugs it caused. Rejected.

Saving them is in line with 2.0 as it stands. Under the default `SAVE_THEN_EVICT` policy, the pass that
ends an operation already runs the whole `save()` when unchanged partitions cannot free the room
(ADR 0011). An application on that policy cannot assume today that nothing is stored until it calls
`save()`. An application with no eviction manager, or on `REFUSE_DIRTY`, can, and for it this is new:
its split and merge calls, and only those, now save.

An application that needs a commit point of its own before the split can call `save()` first. Step 1
then writes nothing.

### 4.2 Undo under EMF Transaction

No new case. A split and a merge are the manager's own writes: they are not commands and are not on the
undo stack (finding 20), and that stays. The history follows the objects through a repartition
(`onRepartitioned`, findings 25 and 29) and keeps working across a save (findings 24, 26, 31, 41). An
undo after the call is an undo after a save, which is supported and tested. Findings 29 and 42, the two
undo bugs that involve a manual merge or split, are of this kind, and their fixes stay needed.

There is no command that triggers a manual split. A fragment root that a command adds becomes a
partition in the save's reconcile, as today.

### 4.3 When a save fails

- **Step 1 fails** (a conflict, or a write error): the exception propagates and the cut is unchanged.
  This is an ordinary failed save.
- **Step 3 fails:** the cut is changed in memory and not stored, or not wholly. The exception
  propagates. This is the state a split or a merge leaves today, and it is treated the same way:
  `save()` again completes it, and `refresh` and `releaseModel` undo it as they do now (#65).

So the queue of deferred deletes, the guard that hides queued copies, and the undo paths of #65 all
stay. They are reached only after a failed save. I recommend this rule because it adds no code.

The alternative is to roll the cut back in memory when step 3 fails. The inverse of a merge is a split
that keeps the id, and the reverse. I do not recommend it now:

- It is exact only if step 3 wrote nothing. Once one partition is written, the store is part old cut
  and part new, and only rolling forward (saving again) repairs it.
- It is new code on a path that runs rarely, which is where the findings have come from.

It becomes exact, and worth doing, once a save is atomic ([section 7](#7-alternatives)).

### 4.4 Batches

A split rewrites its parent. A loop of n splits under one parent, each saving, writes the parent n
times: the bytes written grow with n². The
[streaming re-cut](../configuration-guide.md) in the configuration guide is such a loop (every book of
a branch, then one `save()`), so it must move to the batch call, one per branch. The batch forms are
part of the proposal for this reason, not an extra.

### 4.5 A model not saved yet

`partition(monolith)` makes every partition `NEW` and leaves the first save to the application. The
proposal does not change that: before the first save there is no stored model for memory to disagree
with. A split or a merge on such a model saves it, by step 1.

So `NEW` remains a state between operations for one case, a model never saved, and the code that
protects it (finding 30, and `refresh` refusing a partition never stored) stays.

### 4.6 Inside an open write transaction

**Decided: refuse.**

Under EMF Transaction, a transaction's changes reach Tessera's maintenance when it commits. A save
inside an open write transaction would write partitions whose changes maintenance has not seen.

I recommend that `promoteToPartition` and `inlinePartition` throw `IllegalStateException` when the
access strategy reports undelivered changes (`hasUndeliveredChanges()`). Today they run there as a child
transaction and save nothing. Whether `save()` itself should refuse there is the same question and is
not decided here ([open questions](#9-open-questions)).

## 5. What it costs

- **Breaking, in behaviour.** The calls write to the store, and save every unsaved change with them.
  Code that splits or merges and then decides not to save (by `refresh` or `releaseModel`) can no longer
  take the split or merge back that way.
- **Breaking, under EMF Transaction.** The calls are refused inside an open write transaction.
- **More I/O for loops** that are not moved to the batch calls (4.4).
- **Exceptions.** `promoteToPartition` and `inlinePartition` can now throw what `save()` throws:
  `ConflictException` and `UncheckedIOException`.
- **A merge can no longer be undone cheaply.** Once it returns, the merged file is gone. Taking it back
  is a split.

Code written as the documentation says today, the call and then `save()`, keeps working: the `save()`
finds nothing to write.

The timing experiments are not affected. Of the experiment sources, only the equivalence harness calls
either method.

## 6. What goes away, and what stays

**Goes away, while saves succeed:**

- the unsaved merge and the unsaved split as states between operations, and with them their product
  with every other operation, for an unbounded time;
- the same product with another session's commits and with a crash, which shrink to the duration of
  the call;
- a manual split or merge meeting pending maintenance (findings 5, 6, 18), since step 1 leaves none.

**Stays:**

- the state itself, inside a save and after a failed one, with the code that handles it: the deferred
  delete, the guard, the token check, and `refresh` and `releaseModel` undoing an uncommitted merge;
- everything the save's reconcile does, which was never in the window;
- undo after a repartition (4.2);
- partial saves (findings 32–36). A save that fails part-way still leaves the store part old and part
  new. This proposal does not touch that.

**No code is deleted by this proposal.** It adds two saves to two methods, and two batch methods. Its
effect is on what can be reached, and so on what the tests have to cover: with it, a sequence
`MERGE, X, Y, SAVE` and a sequence `MERGE, SAVE, X, Y, SAVE` are the same sequence.

A rule that could be checked from then on: between operations, unless the last save failed, a model
that has been saved has no `NEW` partition and no queued delete.

## 7. Alternatives

| Alternative | Why not |
|---|---|
| **Leave it.** The known bugs are fixed and depth 3 is clean. | Reasonable. The cost is that the window stays a place for the next bug, and every new operation has to be thought through in it. |
| **Refuse when unsaved** (4.1). | Stricter than needed, given that the default eviction policy already saves at the end of an operation. |
| **Defer the change to the next save**: the call records a request, and the save's reconcile carries it out. | No store write outside `save()`, which is its appeal. But `promoteToPartition` could not return its partition, `partitionOf` would not show the split until the save, and the request is a new pending state with its own cases (its object evicted, moved, removed or released before the save). It also puts the manual plan in the same plan as the reconcile's, which is where findings 5 and 18 came from. |
| **Roll back in memory on failure** (4.3). | Exact only if nothing was written; new code on a rare path. Revisit with the atomic save. |
| **Atomic save through the manifest** (ADR 0007's protocol; the manager's `save()` does not use it today). | Not instead of this, but after it. With an atomic save, a failed step 3 writes nothing, the in-memory rollback is exact, and the undo paths of #65 and most of the queue's cases could then be deleted. It is a larger design: every store needs the protocol under `save()`, and old versions need cleaning up. |

## 8. The change

**Core.** `DefaultPartitionManager.promote` and `inline` run the save before and after the plan, inside
the operation they already open; the two batch methods; the refusal of 4.6. An estimate, not a
measurement: under a hundred lines.

**Callers in the repository.** `DefaultGranularityController` keeps working as it is; its own `save()`
becomes redundant. `RepartitionWholeModel` and the configuration guide's snippet move to the batch
call.

**Tests.** About twenty test classes call the two methods. Most assert on the model after a save and
need no change. Those that assert on the unsaved state (`MergeDeleteTest`, `UnsavedMergeUndoTest`,
`RepartitionPendingEditsTest`, and parts of `FailedSaveTest`, `EvictionPersistenceTest` and
`PartitionLifecycleTest`) must reach it the only way it can still be reached, through an injected
failure of step 3, or be retired with the sequence they describe.

**Harness.** `SPLIT` and `MERGE` count as saves: the bookkeeping for unsaved merges in `EquivalenceRun`
(`deletedSinceSave`, and what the other session may commit to) reduces to the failed-save case, and the
crash check after a `SPLIT` or a `MERGE` can require the stored model to be the whole current model.
The regression cases stay valid as sequences. Depth 3 of the exhaustive sequences is rerun in all 16
cells before and after.

**Documentation.** Specification §14.8; the Javadoc of both methods; the "Upgrading to 2.0" note in the
README, where the bullet "a merge deletes the merged partition's file at the save, not at once" is
replaced; architecture flow 5; ADR 0012.

## 9. Open questions

1. **Should `save()` refuse inside an open write transaction** (4.6)? The proposal needs an answer only
   for the two calls, but the reasoning is the same.
2. **Should `partition(monolith)` save too** (4.5)? It would make "a registered partition between
   operations has a stored copy" true without exception, at the price of a write the application did
   not ask for on a model it may still be building.
3. **A split of an object that is already a partition** returns that partition today. Should it still
   save what is unsaved? I suggest not: nothing is repartitioned, so nothing is saved.
4. **Faults found while writing this: findings 43 to 46** of the experiment plan, fixed on the branch
   `claude/refresh-after-repartition` (`RefreshAfterRepartitionTest`), not yet on main. The two found first:
    - **A `refresh` between a split or a merge and the save.** The split or merge points references at
      the moved objects' new partition when it is called. A refresh after that reloads a stored copy
      whose references name the old one, and the save stores them as they are: naming a partition that
      no longer holds the object, or a file the save deletes. A session that has not loaded the
      partition holding the object cannot resolve such a reference. It needs no failed save and no
      second session. It is a fault of the window: under this proposal the sequence cannot be written
      while saves succeed.
    - **A `refresh` after a save that stored a merge and then failed.** The save wrote the parent, with
      the merged content, and failed at a sidecar. The queued delete is still marked uncommitted, so a
      refresh of the parent brings the merged partition back beside a parent whose stored copy already
      holds its content, and it stays, with its file and its catalog entry. This is a failed-save state:
      it remains under this proposal, and its fix stays needed.

## 10. Order of work

1. ~~Decide 4.1 (save, or refuse) and 4.6.~~ Decided: save, and refuse inside a write transaction.
2. Merge the fixes of question 4 (findings 43 to 46) and the equivalence property's refresh operation
   (#70 and #71).
3. The core change and the batch calls, as one reviewed change, with the tests moved.
4. The harness, then depth 3 again in all 16 cells.
5. The documentation and ADR 0012.
