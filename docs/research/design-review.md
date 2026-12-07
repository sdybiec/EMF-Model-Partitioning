<!-- SPDX-License-Identifier: EPL-2.0 -->

# Design review: partitions, proxies and eviction

The equivalence property ([workstream 5](experiment-plan.md#workstream-5-equivalence-test)) keeps finding
bugs in how Tessera manages partitions and the proxies between them, and each fix adds code. This review asks
why, and what would reduce the complexity rather than add to it. It covers:

- the evidence;
- an inventory of the state Tessera keeps;
- the lifecycle that state implies;
- the rules the state must keep, now executable;
- what checking those rules found;
- the redesigns worth making, and the decision they hang on.

Sections 1–6 are findings; sections 7 and 8 are recommendations.

## 1. Evidence

**The fixes concentrate in two classes.**

| | |
|---|---|
| Fix commits on `main` | 15 (3 in July, 2 in November, 10 in the first two days of December) |
| ...touching `DefaultPartitionManager` | 10 |
| ...touching `DefaultEvictionManager` | 7 |
| `DefaultPartitionManager`, lines | 749 (July 13) → 1,129 (October 5) → 1,674 (December 2, `main`) |
| `DefaultEvictionManager`, lines | 622 on `main` |

The partition manager does six jobs:

- the registry;
- loading;
- splitting and merging (`promoteToPartition`, `inlinePartition`);
- maintenance (`reconcile`);
- saving;
- deleting.

**The bugs fall into three groups.** Of the 26 findings so far, plus the 2 found by this review:

| Group | Findings | What went wrong |
|---|---|---|
| A. Eviction in the middle of another operation | 1, 3, 4, 7, 9, 15, 17, 22 | A pass ran inside a save, a load, a walk, a transaction or a command, and unloaded something that operation still used |
| B. Location records drifting apart | 2, 5, 6, 12, 13, 16, 18, 25, 26, 27 | A move, split, merge or undo updated some of the places that record where an object is, but not all, or not in the right order |
| C. Stale objects from EMF's `unload()` | 9, 14, 21, 24 | Unloading turns objects into dead copies in place; code still holding them carried on without an error |
| D. Model membership | 8, 19, 28 | A removal was judged by a test of "still in the model" that a particular state got wrong |

(Finding 9 is in both A and C.)

Group B is the largest, and both new findings are in groups B and D. Every fix in group A added a guard against one
interleaving. Every fix in group B added one more update to one more record, in one more code path.

## 2. The state Tessera keeps

Where an object is, and which partition it is in, is recorded in **nine** places:

| # | Record | Held in | Changed by |
|---|---|---|---|
| L1 | Containment | the objects (`eContainer`) | the application; promote, inline; EMF on unload and undo |
| L2 | Resource membership | the resources' contents | materialize, promote, inline, delete |
| L3 | ID maps | each `XMLResource` | `setId`, `reapplyIds`; EMF on attach and detach |
| L4 | Proxy URIs, in memory | references in loaded partitions | `CrossReferenceScanner` on moves; EMF on unload |
| L5 | `href`s, on disk | the partition files | save; the eviction saver |
| L6 | Partition registry | `PartitionRegistry`, three maps (by id, by resource, by root) | register, register on load, rekey on reload, remove |
| L7 | Reverse-reference index | sidecar, plus an in-memory reverse map | save; the eviction saver; merge; delete |
| L8 | Catalog (partition → model) | sidecar | save; the eviction saver; delete |
| L9 | Containing-partition hints | `DefaultPartitionManager.containingPartition` | load; unload |

Beside these, there's other state that decides **when** things may happen:

- the maintenance core's three pending sets (new roots, removals, reference updates), drained at the save;
- `evictionDeferred` and `decidedIds` in the manager;
- in the eviction manager:
    - the LRU set, pins, counted holds and structural holds;
    - suspensions and the eviction gate;
    - `lastAdmitted`, `admissionPassDeferred`, and the look-ahead per nesting depth;
- the undo history's holds (`HistoryCommandStack`).

**Ten mechanisms keep a partition from eviction**, each added for one case:

1. pins;
2. counted holds;
3. structural holds (`holdResident`);
4. suspension;
5. the transaction gate;
6. protected in-use roots;
7. subclass protection (fair and weighted managers);
8. the admission pass's spared set (the partition admitted, its ancestors, the one before, and one per nesting
   depth), with a pass put off when the parent is unknown;
9. `evictionDeferred` during a save;
10. the eviction saver's refusals: an open transaction, pending maintenance, removed from the model, a store
    conflict.

**Five places decide whether an object is still in the model**, and before this review they disagreed:

| Where | Test | An unlinked root (§3) counts as |
|---|---|---|
| `DefaultPartitionManager.inModel` (eviction saver) | containers lead to the model's root, or to a proxy | removed |
| `reconcile` (the save), before finding 28 | has a container | removed |
| `reconcile`, after finding 28 (`stillInModel`) | containers lead to a registered partition root that isn't itself removed, or to a proxy | in the model |
| `DefaultEvictionManager.addWithAncestors` | container chain to a resident partition | unknown (`UNLINKED`) |
| `PartitionInvariants` R5 | as `stillInModel`, then asks the parent | in the model, if its parent holds a proxy for it |

## 3. The lifecycle

A partition's state is never stored as one value. It is implied by:

- the registry;
- `resource.isLoaded()` and `isModified()`;
- the root's container;
- the maintenance sets;
- the eviction manager's sets;
- whether a file exists.

The states this review found the code relying on:

| State | How it is recognised |
|---|---|
| New | registered and loaded; no file yet; created by materialize or promote |
| Resident, clean or dirty | loaded; `isModified()` |
| Evicted | registered, not loaded; `root()` is a fresh stub proxy; the parent's list holds that stub |
| Known only on disk | cataloged, not registered (a cold `attachModel` registers on load) |
| **Unlinked** | loaded by its URI (a referrer being re-homed, `resolve(URI)`), not through its parent: the root has no container, and the parent, if loaded, holds a stub proxy for it. Navigation links it again. |
| **Linked through a dead copy** | the parent was evicted and reloaded while this partition stayed loaded: the root's container is the parent's dead copy, a proxy |
| Pending removal | the root, or an ancestor, is in the maintenance core's removals |
| Removed by a redo | held by EMF Transaction's change description (finding 28) |
| Deleted | unregistered; file, catalog entry and index entry removed |

Nothing in the code names the two states in bold. Both were found by writing the rules down and checking them
(section 5). Code written before they were understood treats an unlinked partition as removed:
`saveDirtyForEviction` refuses to save, and so to evict, a dirty unlinked partition until the next save. That
costs memory, not correctness, but it is the pattern behind group D.

## 4. The rules, made executable

[`PartitionInvariants`](../../src/main/java/com/humanfactor/emf/partitioning/core/PartitionInvariants.java)
states the rules the in-memory state keeps between operations, and checks them without resolving, loading or
changing anything. It ships in the library as a diagnostic: a long-lived server can call it.

**At rest**, between any two of the manager's operations:

| Rule | What it says |
|---|---|
| R1 registry | Each partition is found by its id and by its resource, at the URI its id names, in the resource set |
| R2 loaded shape | A loaded partition has one root, not a proxy, carrying its id, by which the registry finds it |
| R3 no unmanaged partition | Every loaded resource at a partition URI is registered |
| R4 one model | A partition is in its parent's model, and in the one the catalog records |
| R5 linked | The root leads to the model's root, a persisted parent, or a pending removal; an unlinked root's loaded parent holds a proxy for it |
| R6 eviction accounting | The eviction manager counts exactly the loaded partitions |
| R7 nothing left over | No structural hold, deferred eviction or half-made partition remains |
| R8 maintenance can run | No pending new root is evicted. An evicted moved object, which the save no longer re-homes, is named at its old partition by no loaded partition |
| R9 ID maps | A loaded partition's ID map names only objects it holds |

**After a save**, also:

| Rule | What it says |
|---|---|
| S1 nothing pending | No partition is dirty; no maintenance is pending |
| S2 references current | Every proxy in a loaded partition names the partition that holds its target now, one the model has |
| S3 cataloged | The catalog records every partition |

The harness already checked the persisted state after each save and reopen (`PersistedState`):

- every stored partition is in the model, and every partition in the model is stored;
- the catalog lists exactly the stored partitions;
- the index has every cross-partition reference.

**Where the rules are checked:**

- **Unit tests.** `PartitionInvariantsTest` breaks each rule behind the manager's back and expects it reported,
  and checks that a session used as documented keeps them all.
- **The equivalence property.** It checks the rules after every operation, after every comparison, and after
  the closing save.

## 5. What checking the rules found

**Five bugs**, each fixed as its own change:

27. **A new partition's ID map named another partition's objects** (R9). When the save made a new branch a
    partition, it recorded the ids of a book promoted inside it, and of the book's contents, in the branch's ID
    map. Nothing read them there yet. *Fix:* `fragmentChildren` skips a child that already roots a partition
    ([#43](https://github.com/sdybiec/EMF-Model-Partitioning/pull/43)).
28. **A removal undone and redone before the save left a nested partition on disk** (found by the property's
    persisted-state check; R5 reports it too). After an EMF Transaction redo, the change description holds the
    removed objects, so the removed branch had a container. The save took that to mean the branch had moved,
    not been removed. *Fix:* a removal counts as a move only if the object's containers lead into the model
    ([#44](https://github.com/sdybiec/EMF-Model-Partitioning/pull/44)).
29. **An undo after a merge put back a reference to the merged partition's deleted file** (S2, at the closing
    save). Removing a loan kept the loan whole for the undo, its reference to a book as it was: a proxy naming
    the book's partition. A merge then moved the book into its parent's partition and deleted that file,
    rewriting the proxies in loaded partitions, but not in the detached loan. The undo put the loan back, and the
    save wrote the stale reference. (A reopen still found the book, by looking its id up in the loaded
    partitions, but only while the book's new partition was loaded.) *Fix:* after a repartition, the undo
    history points the proxies in its recorded changes, and in the detached objects they would put back, at
    where their targets are now ([#45](https://github.com/sdybiec/EMF-Model-Partitioning/pull/45)).

30. **Under `FORCE`, eviction lost a partition made since the last save** (found by writing the lifecycle's
    transitions down, item 4). It unloaded the partition without saving, as `FORCE` says. But the partition had no
    stored copy, so it was gone, and the save wrote its parent's reference to it dangling. *Fix:*
    `Partition.isStored()`, and `FORCE` never discards a partition without a stored copy. Unloading or refreshing
    one throws ([#49](https://github.com/sdybiec/EMF-Model-Partitioning/pull/49)).

31. **An undo after the save lost a partition nested in the removed one, never loaded** (found by the property while
    item 6 was tested). Book B was its own partition inside branch B. In a later session the branch was read, but the
    book stayed a proxy in it. Removing the branch and saving deleted the book's file without loading it, and undoing
    the removal put the branch back with a proxy to that file. Finding 24's fix had kept a removed partition's content,
    but only a loaded one's. *Fix:* the save loads each such partition into its place in the removed subtree, with
    delivery off, before deleting it ([#51](https://github.com/sdybiec/EMF-Model-Partitioning/pull/51)).

**Three rules had to be corrected** against real sessions. Each correction is a design rule the code relies on
but never stated:

- **R5.** A partition loaded by its URI is unlinked until navigation reaches it, by design (section 3).
- **R8.** An evicted moved object matters only where a loaded partition still names its old place. If it was
  loaded again since, the dead copy still listed as pending says nothing about where it is.
- **S2.** An object's partition is the resource holding it, not every ID map that names it (finding 27 was the
  reverse case).

**After the fixes, and items 1 and 2 of section 7:**

- all 33 regression sequences pass with the rules checked;
- the property passed 3,000 sequences with the profile on, across every dimension, including undo and redo on
  EMF Transaction cells.

## 6. The decision: evict only between operations?

Group A has the most findings, and most of the ten eviction guards exist because a pass can run in the middle of an
operation. Evicting only between operations would make that whole group impossible, and would let most of those
guards go. The cost is memory: within one operation, loaded partitions are no longer bounded by the budget.

**What "between operations" can mean.** Tessera does not see most loads coming: they happen inside the
application's own navigation, when EMF resolves a proxy. So the boundary has to be one of these:

- **A Tessera call:** `save`, `resolve`, `promoteToPartition`, `inlinePartition`. Navigation never evicts, and an
  application that only navigates grows without bound until it calls one. Not enough on its own.
- **A transaction:** the access strategy's `read` and `write` brackets, and EMF Transaction's transactions and
  commands. The gate (finding 17) already treats an open write transaction as a boundary.
- **An explicit scope:** `try (var op = manager.operation()) { ... }`, as `suspend()` is today, with eviction
  running when it closes.

**Measured.** `SafePointProbe` runs the property's random sequences twice per cell:

- once as Tessera is;
- once with eviction suspended for each edit, and run when the edit ends.

It records, per edit, the most partitions loaded at once, counted from outside Tessera by the resources' load and
unload notifications. Each sequence must still pass the comparisons and the invariants.

Setup:

- PLAIN access, files, the default eviction manager;
- 30 sequences of 50 operations per cell;
- B counts partitions, the root included.

Results:

| Model | Hub | B | Eviction | Edits | Most over B | p99 | p95 |
|---|---|---|---|---|---|---|---|
| 2,000 objects, 23–25 partitions | ROOT | 4 | as now | 1,175 | 6 | 3 | 2 |
| | | | between operations | 1,175 | 17 | 10 | 2 |
| | | 16 | as now | 1,174 | 1 | 1 | 1 |
| | | | between operations | 1,174 | 9 | 4 | 1 |
| | SHARDED | 4 | as now | 1,175 | 5 | 4 | 2 |
| | | | between operations | 1,175 | 15 | 7 | 2 |
| | | 16 | as now | 1,174 | 1 | 1 | 1 |
| | | | between operations | 1,174 | 11 | 4 | 1 |
| 10,000 objects, 113–119 partitions | ROOT | 4 | as now | 1,180 | 6 | 3 | 2 |
| | | | between operations | 1,180 | 83 | 37 | 4 |
| | | 16 | as now | 1,186 | 1 | 1 | 1 |
| | | | between operations | 1,186 | 96 | 31 | 2 |
| | | 64 | as now | 1,174 | 2 | 1 | 1 |
| | | | between operations | 1,174 | 49 | 27 | 2 |
| | SHARDED | 4 | as now | 1,178 | 7 | 4 | 2 |
| | | | between operations | 1,178 | 22 | 8 | 3 |
| | | 16 | as now | 1,187 | 1 | 1 | 1 |
| | | | between operations | 1,187 | 20 | 8 | 2 |
| | | 64 | as now | 1,173 | 1 | 1 | 1 |
| | | | between operations | 1,173 | 22 | 5 | 2 |

(At B = 64 the 2,000-object models never reach the budget. The probe's Javadoc gives the command that
reproduces this table and writes every edit's peak to a CSV.)

**What it shows:**

- **Correctness.** Every sequence passed the comparisons and the invariants with eviction between operations.
  That is the simplicity it promises: none of group A can happen.
- **Typical edits cost the same.** At the 95th percentile the two designs are within one or two partitions.
  Both run over B about as often, because the reactive pass leaves a few partitions over the budget between
  operations under either design.
- **The tail is an order of magnitude worse.** Three edits make it:
    - removing a book (up to 83 over B);
    - removing a branch (96);
    - changing a book's author (71).

    Each updates the opposite references in every partition that refers to the object. With eviction between
    operations, all of those stay loaded until the edit ends. On the ROOT model, one removal held 96 of 113
    partitions over a budget of 16: 85% of the model. Today's design saves and evicts those referrers as it goes,
    and stays within 7.

- **A whole-model walk in one operation** (the comparisons, an export, a validation) would hold the whole model
  between operations, by construction. Today the look-ahead sparing bounds it.
- **Under EMF Transaction, writes already work between operations.** The gate (finding 17) puts off eviction
  until a write transaction commits, so those edits already reach these peaks there. Saving a referrer half
  way through a transaction would break its atomicity.

**The decision.** Evicting only between operations is not acceptable as Tessera's only rule. One ordinary edit
can load most of the model, which breaks the claim that cost tracks the working set. But the measurements locate
where the in-operation eviction actually earns its keep: **clean partitions read in passing**. That is, a walk's
finished branches, and the referrers an edit only reads. The rest of group A comes from evicting partitions the
operation has changed or is about to change. Of the eight group A findings:

| Findings | What went wrong | Still possible if mid-operation eviction takes only clean partitions? |
|---|---|---|
| 1, 3, 7, 17, 22 | Saving or unloading a partition with changes an operation, a save or maintenance still needed | No |
| 4, 9, 15 | A walk's own partitions were unloaded under it | Yes: these need the walk's position (§7, item 3) |

So the recommendation is:

- **Changed partitions are evicted only between operations.** Under EMF Transaction, between transactions,
  which it already does for writes.
- **Clean partitions may be evicted inside an operation**, sparing what the operation is walking.

The bound becomes **B, plus what the current operation has changed, plus its walk's spine**. That is the most
an atomic operation must hold anyway, and it is the same bound for plain access and EMF Transaction.

**Built and measured.** Item 3 adds operation scopes:

- `DefaultEvictionManager.operation()`;
- `DefaultPartitionManager.operation()`;
- `PlainModelAccessStrategy.write` runs as one;
- so do the save, splits and merges.

Inside a scope, eviction passes take clean partitions only; the end of the scope runs a pass. Outside any scope,
eviction works as before. The harness makes its edits through `write`, so with item 3 in, every edit in the probe
is an operation. The same probe, rerun:

| 10,000 objects | B | Most over B: before item 3 | Most over B: between operations only | Most over B: operations |
|---|---|---|---|---|
| ROOT | 4 | 6 | 83 | 10 |
| ROOT | 16 | 1 | 96 | 7 |
| ROOT | 64 | 2 | 49 | 2 |
| SHARDED | 4 | 7 | 22 | 16 |
| SHARDED | 16 | 1 | 20 | 5 |
| SHARDED | 64 | 1 | 22 | 1 |

What this shows:

- **Same typical cost.** At the 95th percentile all three designs are within a partition or two.
- **A higher worst case, for a reason.** It rises by what an edit changes: the worst, a branch removal, changes
  every partition that refers to the branch, and those now stay until the edit ends.
- **Ten times better than evicting only between operations,** which held up to 96 over budget.
- **Correctness.** Every sequence passed, and the property passed 3,000 sequences with the invariants checked.

## 7. Recommendations

In order. Each item is its own reviewed change (guardrail 1), and the property must pass after each.

**Progress:** all six items are done. The re-measurement section 7 asks for is [section 9](#9-re-measurement-after-the-six-items-2026-12-03).

- **Item 1 is done:** `ModelMembership`, [#46](https://github.com/sdybiec/EMF-Model-Partitioning/pull/46).
- **Item 2 is done:** `Repartition` and `apply`, [#47](https://github.com/sdybiec/EMF-Model-Partitioning/pull/47).
- **Item 6 is done:** [#52](https://github.com/sdybiec/EMF-Model-Partitioning/pull/52). `DefaultPartitionManager` went from 1,892 lines to 1,196, with
  three package-private classes beside it:
    - `PartitionResource`: a partition's resource on load and unload, and the dead-copy guard;
    - `Repartitioner`: reconcile, the plan and `apply`;
    - `PartitionPersistence`: the save, store writes, the eviction saver and deletion.

    No behaviour changed; the property found finding 31 while it was tested.

- **Item 5 is done:** [#50](https://github.com/sdybiec/EMF-Model-Partitioning/pull/50). A write to an attribute or a containment of a dead copy
  throws `StaleObjectException` instead of being lost; `StaleWritePolicy.IGNORE` restores the silent loss. Two
  changes EMF itself makes to dead copies pass:
    - updating a two-way reference's far end;
    - moving a live child off the dead container it still names, when `eContainer()` resolves it.

    The property found the second; it is now a regression case.

- **Item 4 is done:** `PartitionState`, [#49](https://github.com/sdybiec/EMF-Model-Partitioning/pull/49). Each partition's state is held as
  one value (new, loaded, evicted, deleted, released) and changed only through checked transitions. The
  invariants gain R10 (the state agrees with the resource) and S4 (after a save, nothing is new). Writing the
  transitions down found finding 30.
- **Item 3 is done:** operation scopes, [#48](https://github.com/sdybiec/EMF-Model-Partitioning/pull/48).
    - Unbracketed edits keep the old behaviour in 1.x.
    - **Retired for 2.0** ([ADR 0011](../adr/0011-changed-partitions-leave-memory-between-operations.md)): only
      the pass that ends an operation evicts a changed partition, through the manager's `save()`, and EMF
      Transaction's commands are operations. The eviction saver and its refusals are gone. Deferral during the
      save and the gate stay: a clean-only pass inside either can still unload what the save is rewriting, or
      record an unload with a command.
    - **Tessera's own traversal is built** ([ADR 0014](../adr/0014-a-walk-that-evicts-behind-itself.md)):
      `manager.walk(root)` visits what `eAllContents()` visits, holds the partitions it is inside, resolves nothing
      ahead, and lets each partition go when it leaves it. Its own loads skip the heuristics. On a model of
      partitions nested two deep it peaked at 3 partitions at B = 2, where `eAllContents()` peaked at 5. The walk
      heuristics stay, for applications that walk with EMF's iterators; retiring them would be breaking. Section 13
      measures what it would break.

1. **One answer to "is this object in the model?"** A single function, used by the save, the eviction saver,
   the eviction manager and the invariants, that names the unlinked and dead-copy states (section 3). It closes
   group D and costs little.
2. **One place that moves objects between partitions.** A split, a merge, a reconcile and a redo each compute a
   plan (objects moved, partitions created, partitions deleted) and apply it to the nine location records in one
   fixed order. Findings 6, 13, 18, 25 and 27 were each one record or one order missed. This also gives the
   access-strategy SPI a single "repartitioned" event instead of a hook per fix.
3. **Evict changed partitions only between operations**, as section 6 decides; mid-operation passes take clean
   partitions only. That removes:
    - deferral during the save;
    - the gate;
    - the eviction saver's refusals;
    - most of the saver itself.

    Pins and holds stay: they are the application's own requests. The walk heuristics (the spared set and the
    look-ahead per depth) would go too if Tessera offered its own traversal that evicts behind itself, since it
    knows where it is in the tree. EMF's iterators make the eviction manager guess.

4. **An explicit lifecycle per partition.** Store the state of section 3 as one value with checked transitions,
   once 1–3 have shrunk the set of states.
5. **Fail fast on dead copies.** Report a write to an object of an evicted partition, instead of losing it
   (group C).
6. **Split `DefaultPartitionManager`** along the lines 1–4 draw: the registry and lifecycle, repartitioning,
   persistence, and reference maintenance. Done first, it would only spread the same complexity over more files.

**Keep the safety net in front.** The invariants stay on in the property. A redesigned component runs as a
second Tessera arm in the equivalence harness, beside the current one, until it has passed the long run.
Re-measure the size of the largest class, the number of location records, the eviction guards, and fix commits
per month, so "less complex" is a number. The re-measurement covers the EMF Transaction module (`src/emf-transaction`,
the `access` package) as well as `core` and `eviction`: its undo history kept a location record (L11, retired since:
section 11) and the gate is an eviction guard.

## 8. Not recommended

- **A rewrite.** It would throw away the 28 edge cases the current code encodes, each now a regression
  sequence.
- **Rebuilding the index and catalog from the files at each save.** It is simple, but its cost grows with the
  model. A verify mode in tests (the persisted-state check) gives most of the benefit.

## 9. Re-measurement after the six items (2026-12-03)

Section 7 asked for this, so that "less complex" is a number. It is measured on `30c31ea`, the head of #72 (a split
or a merge is a save), which includes #70 and #71: the code planned for 2.0. The baseline is the review's own
commit, `56d07d3`.

**In short:** the six items did what each set out to do, but the code is not simpler overall. Splits, merges and
the save's reconcile move objects through one plan; whether an object is in the model has one answer; a
partition's state is one value. But no location record was removed, two were added, and eight operations now
write them, of which the plan is one. Of the 18 findings since the review, 8 were location records drifting apart,
and 7 of those 8 were on a path outside the plan.

### Size

| | Review (`56d07d3`) | After item 6 (#52) | After ADR 0011 (#54) | Now (`30c31ea`) |
|---|--:|--:|--:|--:|
| `DefaultPartitionManager`, lines | 1,712 | 1,196 | 1,210 | 1,455 |
| `DefaultEvictionManager`, lines | 640 | 709 | 756 | 756 |
| `core` package, lines | 3,355 | 3,920 | 3,838 | 4,570 |
| `eviction` package, lines | 973 | 1,042 | 1,074 | 1,074 |
| `HistoryCommandStack`, lines | 251 | 343 | 385 | 421 |

The split took the largest class from 1,712 lines to 1,196. Since then it has grown again by 259 lines, mostly in
`refresh` (#65, #70) and the save of a split or a merge (#72). The `core` package is 36% larger than at the review.

### Location records

Section 2 counted nine. There are now eleven:

- **L10, queued deletes.** The stored copies of deleted partitions, deleted at the next save, with what each delete
  took out of the sidecars, and the URI handler that hides them from this session (#61, #63, #65, #70).
- **L11, the undo history's references.** The proxies in its recorded changes and in the detached objects an undo
  puts back, pointed at where their targets are after each repartition (#45, #68).

Which operations write each record, as the code stands (✓ writes it). The unloads that `refresh` and
`releaseModel` make are in the Unload column; their own columns show what they write besides.

| Record | Split, merge, reconcile (`apply`) | Save | Load | Unload | `refresh` | `releaseModel` | `deleteModel` | Undo history |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| L1 containment | ✓ | | | ✓ | | | ✓ | |
| L2 resource contents | ✓ | | ✓ | ✓ | ✓ | ✓ | ✓ | |
| L3 ID maps | ✓ | | ✓ | | ✓ | | | |
| L4 proxy URIs, in memory | ✓ | | | ✓ | ✓ | | | |
| L5 `href`s, on disk | | ✓ | | | | | | |
| L6 registry | ✓ | | ✓ | | ✓ | ✓ | ✓ | |
| L7 reverse-reference index | ✓ | ✓ | | | ✓ | ✓ | ✓ | |
| L8 catalog | ✓ | ✓ | | | ✓ | ✓ | ✓ | |
| L9 containing-partition hints | | | ✓ | ✓ | | | | |
| L10 queued deletes | ✓ | ✓ | | | ✓ | ✓ | ✓ | |
| L11 undo history's references | | | | | | | | ✓ |

- **One record is derived:** L5, written only by the save, from what each partition holds.
- **Two are derived and patched:** L7 and L8 are recomputed for each partition the save writes, but a merge, a
  delete, a refresh and a release patch them in memory between saves.
- **The rest are maintained by hand.** L4 is written in two operations other than the plan, the unload and
  `refresh`. `refresh` alone writes seven records.
- **Three places derive a location instead of reading one:** a proxy that no longer resolves is looked up by its
  object ID in the loaded partitions (`PartitionResource.getEObject`, `relocated`), and `refresh` follows a merged
  partition to the one that took in its content (`takerOf`). They repair L4 when it has drifted.

### Eviction guards

Section 2 counted ten. Nine remain:

- pins;
- counted holds, which the undo history also uses;
- structural holds;
- suspension;
- the transaction gate;
- in-use roots;
- subclass protection;
- the admission pass's spared set, with the look-ahead per nesting depth;
- the save's deferral.

The eviction saver's refusals are gone (ADR 0011). In their place, one rule: a changed partition leaves memory
only between operations, through a save, and one never saved is never discarded.

### Model membership

Section 2 found five places deciding whether an object is in the model. Two remain:

- `ModelMembership`, which the save's reconcile and the invariants use;
- the eviction manager's walk to a partition's resident ancestors, which asks a different question, which
  partitions to spare.

The eviction saver's test went with the saver.

### Findings since the review

Findings 29 to 46, all fixed, by where the fault was:

| Where | Findings | Location records drifting (group B) |
|---|---|---|
| The plan (`apply`, `reconcile`) | 31, 40 | 40 |
| Persistence: failed writes and deletes, queued deletes, sidecars | 32, 33, 34, 35, 36, 38, 39, 46 | 46 |
| `refresh` | 43, 44, 45 | 43, 44, 45 |
| The undo history | 29, 41, 42 | 29, 42 |
| The reverse-reference index's scan | 37 | 37 |
| Eviction | 30 | |

The review counted 28 findings in the property's first two days, and these 18 came in the next two. That is not
a slowdown: the search changed in between, from samples to injected failures, a second session, exhaustive
sequences and a refresh operation. Counting fix commits by their subject, as section 1 did, now undercounts: most
recent fixes do not start with "fix".

### What this says

- **Items 1, 3, 4 and 5 removed what they targeted.** Model membership has one answer, the eviction saver is
  gone, a partition's state is checked, and writes to dead copies throw.
- **Item 2 put one operation's moves in order, not all of them.** The plan covers a split, a merge and a
  reconcile. The paths added since (`refresh`, `releaseModel`, queued deletes, the undo history) each write the
  records their own way, and those are where the drift has been.
- **Two levers would reduce the records themselves:**
    - **Route `refresh`, `releaseModel` and the undo of a merge through plans** (done: [section 10](#10-lever-1-refresh-and-release-through-plans-2026-12-03)). A refresh would compute the
      difference between the reloaded copy and memory as a `Repartition`, and `apply` would make it. That moves
      L4, L6, L7, L8 and L10's side writes into the plan.
    - **Derive in-memory proxy locations instead of maintaining them** (in part: [section 11](#11-lever-2-derived-locations-as-far-as-they-go-2026-12-03)). A proxy would name its target by ID; a
      lookup from object ID to its current partition would resolve it; and `href`s would be written from that at
      the save. L4 would stop being a record, and the three repairs above would become the only way of resolving.
      This needs a forward location index for unloaded objects, which is derived, not maintained.

    Each would run as a separate change, under the property, with this table measured again after it.

## 10. Lever 1: refresh and release through plans (2026-12-03)

The first lever of section 9. `refresh` and `releaseModel` each build a `Repartition` plan (`refreshPlan`,
`releasePlan`), and `Repartitioner.apply` makes it in the same fixed order as a split, a merge or the reconcile. New
steps run ahead of theirs:

1. undo queued deletes: their stored copies stay, and their catalog and index entries return;
2. release: unload, out of the resource set and the registry;
3. reload: unload, and load from the stored copy;
4. restore the partitions whose merge is undone, and point what refers to them back at them;
5. undo the splits a reloaded copy shows were made since it was stored.

After the steps of a split, a merge and the reconcile come re-pointing the reloaded copies' proxies, the deletes, and
last, telling the access strategy which partitions' objects were replaced (finding 47). The undo of a queued delete is
split in two: the plan names which (`undoableMergesInto`, `undoableOf`), and `apply` undoes them (`undoDeletes`).
`whereNow`, `restoreUnmerged` and `undoSplitsOutOf` moved from the manager into `Repartitioner`.

**Location records.** The `refresh` and `releaseModel` columns of section 9's table are now part of the plan's:

| Record | Plan (`apply`): split, merge, reconcile, refresh, release | Save | Load | Unload | `deleteModel` | Undo history |
|---|:-:|:-:|:-:|:-:|:-:|:-:|
| L1 containment | ✓ | | | ✓ | ✓ | |
| L2 resource contents | ✓ | | ✓ | ✓ | ✓ | |
| L3 ID maps | ✓ | | ✓ | | | |
| L4 proxy URIs, in memory | ✓ | | | ✓ | | |
| L5 `href`s, on disk | | ✓ | | | | |
| L6 registry | ✓ | | ✓ | | ✓ | |
| L7 reverse-reference index | ✓ | ✓ | | | ✓ | |
| L8 catalog | ✓ | ✓ | | | ✓ | |
| L9 containing-partition hints | | | ✓ | ✓ | | |
| L10 queued deletes | ✓ | ✓ | | | ✓ | |
| L11 undo history's references | | | | | | ✓ |

Outside the plan, only the save, loads and unloads, `deleteModel` and the undo history write a record. `deleteModel`
takes a whole model out of the store at once and was not part of the lever.

**`deleteModel` through the plan, since (2026-12-04).** It builds a plan too (`deletePlan`), and `apply` makes it
in a step after the deletes: the stored copies the model's merges left for the save, then its partitions with
their stored copies, then those known only from the catalog, then the sidecars, as no save follows. That is what
it did before, in the same order, so a delete that fails stops where it did. Its column in the table above is now
part of the plan's: outside the plan, only the save, loads and unloads, and the undo history write a record. No
behaviour changed; the full suites pass, and a new test deletes a model with a partition of each kind beside
another model the delete must leave whole.

**Size**, against the finding-47 fix it builds on:

| | Before | After |
|---|--:|--:|
| `DefaultPartitionManager`, lines | 1,462 | 1,320 |
| `Repartitioner`, lines | 443 | 646 |
| `PartitionPersistence`, lines | 404 | 416 |
| `core` package, lines | 4,577 | 4,650 |

The code moved more than it shrank: the package grew by 73 lines, most of them the documentation of the new steps.
What changed is where the writes are. `refresh` was the one operation that wrote seven records by itself, and now
writes none.

**Tests.** No behaviour changes, and none was intended:

- the full suites pass, plain access (503 tests) and EMF Transaction (536 tests);
- so do the regression sequences, including those of findings 43–47;
- the exhaustive sequences to depth 3, with every storage write failed in turn to depth 3, in the default cells
  (sharded files, root on S3, sharded files under EMF Transaction): 39,915 sequences and 127,509 runs with a failed
  write, none diverged.

## 11. Lever 2: derived locations, as far as they go (2026-12-03)

The second lever of section 9 asked that in-memory proxy locations be derived instead of maintained: a proxy would
name its target by ID, a lookup would say where the target is now, and the save would write the `href` from that.
L4 would stop being a record.

**What was built:**

1. **A location index, L12.** A sidecar that names, for each partition, the objects its stored copy holds
   (`LocationIndex`). It is derived, not maintained: the save writes a partition's entry from what it writes, and a
   load from what it reads. A delete takes the entry out and an undone delete puts it back, as for the catalog. The
   reverse map, by object, is built on the first lookup. A new after-save invariant, S5, checks that it names
   exactly the objects each loaded partition holds.
2. **`href`s derived at the save.** Each partition is saved with every `href` written where its target is now
   (`DefaultPartitionManager.currentLocation`), whatever URI the proxy in memory carries. The common case stays
   cheap: the named partition's ID map if it is loaded, or its one index entry if it is not.
3. **Resolution derives the location** when a proxy is out of date. The manager's resource set asks
   `currentLocation` before EMF resolves a proxy, and `relocated` falls back to the index for a partition not loaded.
   `relocated` now also returns only an object its partition still holds.

**What was not:** retiring L4. With proxies no longer rewritten on a move, the full suites under EMF Transaction
failed one regression case (`redo-of-a-removal-keeps-a-nested-partition`). A merge leaves proxies in the root's
partition naming the merged partition; a removal clears references through them; and the undo puts back two books
detached from the model, so the save after it finds a dangling `href`. Rewriting the proxies in loaded partitions
alone mended it, and turning derived resolution off did not.

So proxies in loaded partitions are rewritten on a move, as before, and S2 and R8 judge them strictly. What lever 2
changed is that nothing stored depends on that bookkeeping: the save writes `href`s from where objects are, and a
proxy that is out of date all the same resolves.

**Why the undo needed current URIs (2026-12-04).** The dependency is in Tessera's own code, not in EMF. It was found
by restoring step 3 on `main` and tracing the regression case through EMF's change recorder:

1. After the merge, a writer's `books` list in the root's partition holds the merged branch's books as proxies that
   name the merged partition.
2. The removal clears each book's `author`. EMF updates the opposite end by removing the book from the writer's
   list. It finds the book by resolving the proxies in the list, but removes the proxy itself, and its notification
   carries the proxy.
3. Recorded as it is, that proxy is what the undo puts back. The undo also restores `author`, whose opposite adds
   the live book: the list holds the book twice. EMF Transaction's undo then fails with "The 'no duplicates'
   constraint is violated", part-way. The branch is left detached, and its books are still referenced, which is the
   dangling `href`.
4. Tessera already guards against step 3: `EmfTransactionModelAccessStrategy`'s recorder
   (`PartitionAwareRecorder`) records the loaded object a removed proxy stands for. But it finds that object by
   reading the proxy's URI literally: the resource the URI names, then the object in it. A URI naming a merged
   partition names no resource, so the guard records the proxy. With L4, every proxy names where its object is, and
   the guard finds it.

**Retiring L4 is then within reach.** The guard should ask the resource set for the object without loading anything
(`getEObject(uri, false)`), which derives where the object is now, as resolution does. With step 3 restored and that
one change:

- all 59 regression cases pass under EMF Transaction, this one included;
- the full suites fail only two tests, plain (2 of 515) and under EMF Transaction (2 of 548). Both test L4 itself:
    - `EvictionPersistenceTest.aMergeLeavesNoHrefToItsDeletedFileForAnObjectMovedOutOfIt` checks the proxy's URI in
      memory. What it protects against is resolving that URI and creating an empty resource for the deleted file. That
      would be checked directly instead.
    - `PartitionInvariantsTest.s2AReferenceNamingThePartitionItsTargetLeft` plants a proxy naming the wrong partition,
      which S2, judging by where a proxy resolves, no longer reports. It needs a proxy that resolves nowhere.

That would be its own change, under the property and the exhaustive sequences: L4 would leave the location records,
and with it the rewriting in `CrossReferenceScanner` and the repointing after a refresh.

**L4 retired, since (2026-12-04).** A proxy keeps the URI it was made with. What rewrote the proxies in loaded
partitions, on a move, a refresh or an undone merge, now marks those partitions for saving. The save writes each
`href` where its target is, and resolution finds the target there. The recorder asks the resource set, as above.
S2 and R8 judge a proxy by where it resolves, and the two tests that checked L4 itself are restated as what L4
protected: a proxy that resolves nowhere is reported, and resolving a proxy to a merged partition creates no resource
for its deleted file.

- The regression cases pass, plain and under EMF Transaction.
- The full suites pass: 521 tests plain, 555 under EMF Transaction.
- The exhaustive sequences to depth 3, every storage write failed in turn to depth 3, in the default cells (sharded
  files, root on the object store, sharded files under EMF Transaction): 39,915 sequences and 170,849 runs with a
  failed write, none diverged. Section 10's run of the same cells had 127,509 such runs; lever 2's location index has
  added its sidecar's writes since, each a failure point.

L4 is no longer a location record anyone writes: an unload still turns objects into proxies, which is EMF's doing,
not a record of where they are. The code shrank a little: `CrossReferenceScanner` from 351 lines to 333, the `core`
package from 5,013 to 4,998.

**L11 retired too (2026-12-04).** The undo history pointed the proxies in its recorded changes, and in the detached
objects an undo puts back, at where their targets were after each repartition (`HistoryCommandStack.relocateProxies`).
With L4 retired it repairs a record nothing reads: the save writes each `href` where its target is, and a stale proxy
resolves where its target is now. Tested with the relocation switched off, before removing it:

- The full suite under EMF Transaction passed: 563 tests.
- It still did work: a trip that failed any test where it would rewrite a proxy fired 52 times, in five tests. One
  was `TransactionUndoTest`'s own case for it, an undo after a merge that puts back a reference to the merged
  partition's deleted file. All five pass without it.
- The exhaustive sequences to depth 3, every storage write failed in turn to depth 3, in six EMF Transaction cells
  (`ROOT` and `SHARDED`; files and the object store at B = 4; files at B = 1): 74,880 sequences and 428,548 runs with a
  failed write, none diverged. The 59 regression cases pass.

`relocateProxies`, `relocateWithin` and `PartitionHolds.relocated` are gone, a 2.0 API removal: `HistoryCommandStack`
went from 474 lines to 418. The undo history still holds the partitions its commands need, and
`TransactionUndoTest`'s case stays, as a check that an undo after a merge leaves no reference to the deleted file.

**A gap it exposed, fixed on its own** (#80): sidecar shards were written whole, so two sessions saving partitions
whose entries share a shard could each drop the other's. The existing sidecars got away with it in the two-session
harness, whose other session only narrows the reverse index; the location index grows with every new object, and
showed it. Shards now merge on write, the location index's among them. Correctness does not hang on its stored copy
all the same: an entry that is missing costs a lookup that finds nothing, and the proxy is followed where it points.

**Location records.** One new row, and L5 now derived from where objects are rather than from L4:

| Record | Plan (`apply`) | Save | Load | Unload | `deleteModel` | Undo history |
|---|:-:|:-:|:-:|:-:|:-:|:-:|
| L4 proxy URIs, in memory | ✓ (none since L4 was retired) | | | ✓ | | |
| L5 `href`s, on disk | | ✓ (derived) | | | | |
| L11 undo history's references | | | | | | (none since L11 was retired) |
| L12 location index | ✓ (delete, undone delete) | ✓ (derived) | ✓ (derived) | | ✓ | |

**Size**, against main with lever 1:

| | Before | After |
|---|--:|--:|
| `DefaultPartitionManager`, lines | 1,343 | 1,422 |
| `LocationIndex`, lines | | 138 |
| `core` package, lines | 4,673 | 4,932 |

Lever 2 added code rather than removing it: the record it was to retire stays, and the index and the derivation
are new. What it buys is robustness, not size: the stored model no longer depends on every proxy in memory having
been rewritten.


## 12. Depth 4 with the refresh operation (2026-12-04)

The exhaustive sequences ([how to run them](README.md#exhaustive-short-sequences)) were run to depth 4 in the
eight B = 4 cells:

- seed 1 and 66 objects;
- hub policy `ROOT` or `SHARDED`;
- files or the object store (`s3`);
- plain access or EMF Transaction (`tx`).

Every storage write was failed in turn in the sequences of up to 3 operations. The sequences include the
`REFRESH` operation, and a split or a merge saves ([ADR 0012](../adr/0012-split-and-merge-save.md)). Each cell
ran as three shards, three or four at a time on the 4 cores of the same VM, on `748f559`. That is #75, the fix
of finding 47, before the changes listed at the end of this section.

**Nothing diverged.**

| Cell | Sequences | Runs with a failed write | Diverged | Run time |
|---|--:|--:|--:|--:|
| `plain-root-files` | 244,840 | 36,460 | 0 | 1.8 h |
| `plain-root-s3` | 342,010 | 41,968 | 0 | 1.2 h |
| `plain-sharded-files` | 244,840 | 41,060 | 0 | 2.9 h |
| `plain-sharded-s3` | 342,010 | 46,769 | 0 | 1.2 h |
| `tx-root-files` | 269,783 | 39,977 | 0 | 2.1 h |
| `tx-root-s3` | 269,783 | 39,977 | 0 | 1.2 h |
| `tx-sharded-files` | 268,943 | 44,481 | 0 | 2.1 h |
| `tx-sharded-s3` | 268,943 | 44,481 | 0 | 1.5 h |
| **Total** | **2,251,152** | **335,173** | **0** | **14.0 h** |

- A plain cell on the object store starts from 27 operations, not 25. The other cells have 25.
- Run time is the sum of a cell's three shards. Three or four shards shared the 4 cores at a time, so the
  times are not comparable between cells.

**Finding 47 came from this run.** The first runs of four EMF Transaction file shards were on `main` before #75
(`da4f715`): `tx-root-files` shards 0, 1 and 2, and `tx-sharded-files` shard 0. Each stopped at its cap of 10
divergences. All 40 had finding 47's shape: an edit; then a save, a split or a merge; then a refresh of a
partition; then an undo ([experiment plan, eleventh round](experiment-plan.md#findings)). Depth 3 cannot hold all
four steps. Run again on `748f559`, those four shards are among the clean ones above. An earlier depth-4 run, from
before the `REFRESH` operation existed, was clean too: 1,728,046 sequences.

**On `main` too.** `748f559` comes before everything since it:

- the thread contract (#76, #77);
- lever 1 (#79, section 10);
- shard merging (#80);
- lever 2 (#81, section 11).

So depth 4 was run again on `main` at `fad5413`, which has all of them, with the same cells and shards. **Nothing
diverged.**

| Cell | Sequences | Runs with a failed write | Diverged | Run time |
|---|--:|--:|--:|--:|
| `plain-root-files` | 244,840 | 49,581 | 0 | 2.2 h |
| `plain-root-s3` | 342,010 | 56,982 | 0 | 1.7 h |
| `plain-sharded-files` | 244,840 | 54,736 | 0 | 2.4 h |
| `plain-sharded-s3` | 342,010 | 62,386 | 0 | 1.7 h |
| `tx-root-files` | 269,783 | 54,169 | 0 | 2.4 h |
| `tx-root-s3` | 269,783 | 54,169 | 0 | 1.6 h |
| `tx-sharded-files` | 268,943 | 59,114 | 0 | 2.7 h |
| `tx-sharded-s3` | 268,943 | 59,114 | 0 | 1.7 h |
| **Total** | **2,251,152** | **450,251** | **0** | **16.3 h** |

The sequences are the same as on `748f559`. The runs with a failed write are a third more, 450,251 against 335,173.
The likeliest reason, not measured on its own, is lever 2's location index: a sidecar written at the saves, each of
whose writes is another point to fail.

## 13. Retiring the walk heuristics? (2026-12-04)

Section 7, item 3 said the walk heuristics would go if Tessera had its own traversal. It does now
([ADR 0014](../adr/0014-a-walk-that-evicts-behind-itself.md)). Its own loads already skip the heuristics, and they stay
only for applications that walk with EMF's iterators. This section measures what retiring them would break.

**Method.** `DefaultEvictionManager.onAdmission`, the pass that follows each load, was switched by a system property in
two ways. The full suite was run with each, plain and under `-Pemf-transaction`, on `main` at `3dd4bb5`.

| Variant | What a load's pass spares | Failures, plain | Failures, EMF Transaction |
|---|---|--:|--:|
| A: all off | the partition loaded, nothing else | 13 of 528 | 13 of 563 |
| B: the guesses off | the partition loaded and the partitions containing it (with the `parent` hint for one not yet linked) | 7 of 528 | 7 of 563 |

The same tests failed under both access strategies. None failed under EMF Transaction alone; `TransactionWalkTest`
passes because it uses `walk()`.

**Ancestor sparing is not a walk heuristic.** Variant A also evicts the partitions containing the one loaded, and that
breaks ordinary navigation, not just walks:

- **Navigation two partitions deep.** `PartitionInvariantsTest.aSessionUsedAsDocumentedKeepsEveryRule` navigates
  `branch.getShelves().get(0)` at B = 2. Loading the shelf's partition evicted the branch's, and the shelf it read was
  a dead copy. `partitionOf` then named the root's partition, and inlining it threw.
- **A regression case returns.** `walk-evicts-its-own-parent`, a resolving in-memory comparison that read a dead tree
  after a split, fails again.

Variant B keeps ancestor sparing, and both pass. Ancestor sparing is structural: a load is how code reaches a child
from its parent, so the parent is in use. It stays whatever is decided about the rest.

**What variant B removes, and what then fails.** It retires the guesses:

- the partition admitted before;
- the last partition admitted at each nesting depth;
- the pass put off for a partition not yet linked.

Seven tests fail, the same under both access strategies:

| Test | What it reads under a budget |
|---|---|
| `ContractCharacterizationTest.eAllContentsUnderABudget` (matrix row 4) | at B = 2, 377 of 466 objects as proxies |
| `HandSplitModelTest.aWalkAtABudgetOfTwoVisitsNoEvictedObject` | 721 objects of evicted branches |
| `LookAheadWalkTest`, three tests (`eAllContents()`, nested partitions, a resolving `getAllContents`) | 16, 18 and 16 proxies of evicted partitions |
| `NestedPartitionWalkTest.eAllContentsAtABudgetOfTwoVisitsNoEvictedObject` | 15 proxies of evicted partitions |
| `HandSplitModelTest.atABudgetOfOneTheReadPartitionStaysForItsReader` | at B = 1, the branch just read is not kept while a reference loads another |

- **Six are whole-model walks** with EMF's iterators, each reading dead copies: stale values, and no error. That is
  findings 4, 9 and 15 again, and row 4 as it was before #32 and #33.
- **One is not a walk.** Sparing the partition admitted before also serves a reader that follows a reference into
  another partition. At B = 1 without it, the first partition goes as the second loads, and an object the reader took
  from the first is a dead copy.

**What passed.** In variant B, everything else passed, under both access strategies:

- the equivalence property and its regression cases;
- exhaustive depth 2;
- `walk()`'s own tests;
- every test of Tessera's own operations.

No failure came from Tessera's internal `eAllContents` users:

- `CrossReferenceScanner`;
- `Repartitioner`;
- `DefaultGranularityController`;
- `ResolvingDiagnostician` outside `validate()`.

They were not audited one by one: the suite found nothing there.

**What retiring them would mean.**

- **Breaking, for applications.**
    - Matrix row 4 would read "No under a budget".
    - The documented answer for a whole-model pass would be `manager.walk(root)`, or lifting the budget for the pass
      with a suspension scope.
    - An `eAllContents()` walk left as it is would read stale values without an error.
    - At B = 1, a read that follows a reference into another partition keeps one partition, not two.
- **Code removed.** About 70 lines of `DefaultEvictionManager`, Javadoc included:
    - `lastAdmitted` and `admissionPassDeferred`;
    - the look-ahead per depth and `readAhead`;
    - the deferral in `onAdmission`;
    - `walkLoad()` and its counter, as every load would take the walk's path.
- **Tests rewritten to the new contract:** the six walk tests and the B = 1 case.
- **What stays:**
    - ancestor sparing;
    - the other guards of section 9: pins, holds, suspension, the gate, in-use roots, subclass protection, the save's
      deferral.

**Recommendation.** Keep the heuristics for now. Retiring them saves about 70 lines and no known correctness problem.
In exchange, applications that walk with EMF's iterators under a budget would get silent stale reads, which is what
three findings were. If they are retired, do it as a breaking change of its own, as
[ADR 0011](../adr/0011-changed-partitions-leave-memory-between-operations.md) was:

- keep ancestor sparing;
- make `walk()` the bounded whole-model pass;
- update matrix row 4 and the configuration guide.

## 14. Where the bookkeeping is hot (2026-12-04)

[ADR 0015](../adr/0015-bookkeeping-as-an-emf-model.md) proposes modelling Tessera's bookkeeping in EMF. What
matters for its performance is what changes often, on the paths an application waits for. This section counts, per
use case, the reads and writes of each record, and profiles where the time goes.

**Method.** [`BookkeepingHotPaths`](../../src/experiments/java/com/humanfactor/emf/partitioning/benchmark/BookkeepingHotPaths.java)
runs one session over a model of 10⁵ objects: 1,107 branches, a partition each, hub policy `SHARDED`, a budget
of 64 partitions. The phases:

1. a cold open;
2. 10,000 reads over a working set of half the budget;
3. 10,000 reads over four times the budget;
4. 1,000 attribute edits, 200 reference edits and 200 structural adds;
5. a save;
6. 20 rounds of 10 attribute edits and a save.

The same session was run twice:

- on a build with a counter on every read and write of each record, a scratch patch, not committed;
- under Java Flight Recorder, sampling every millisecond, analysed by
  [`bookkeeping_profile.py`](../../tools/research/bookkeeping_profile.py).

The raw output, and the list of what was counted, are in
[`results/raw/2026-12-04-3405d3b-hot-paths/`](results/raw/2026-12-04-3405d3b-hot-paths/README.md).

### The use cases

| Use case | Cost in the session | Bookkeeping it reads and writes |
|---|--:|---|
| Reading inside loaded partitions | — | **None:** plain EMF navigation |
| **Loading a partition, and the eviction it triggers** | 0.65 ms a cycle | registry, lifecycle state, LRU, location index (in memory), containing-partition hints, eviction pass |
| Editing an attribute | ~20 µs | **None:** EMF marks the resource modified |
| Editing a reference or a containment | 2 to 7 µs | the maintenance queues: 1 to 3 entries an edit; cross-references are passed over |
| **Saving** | 9.5 ms after 10 attribute edits; 372 ms after the reference and structural edits | per changed partition: catalog, reverse index, location index; sidecar shards, only where a value changed |
| Splitting, merging, deleting, refreshing, releasing | — | all of it; rare, not in this session |

How often a load happens depends on whether the working set fits the budget: 0.2 a read within it, 0.97 a read at
four times it, where nearly every read loads a partition and evicts another.

### What a load-and-evict cycle touches

Per cycle, at four times the budget:

| Record | Per cycle |
|---|---|
| Location index, in memory | 1 set, re-registering the partition's ~82 objects; 2 reads |
| Registry | 2 lookups by ID, 2 by resource, 1 root rekey |
| Lifecycle state | 2 transitions (`LOADED`, `EVICTED`), 3 reads |
| LRU order | 1 touch, 1 removal |
| Containing-partition hints | 1 get, 1 put, 1 walk of the partition's contents |
| Eviction | 1 pass, 1 partition evicted |
| Catalog | 0.05: a partition's first load in the session only |
| Sidecar shard files | 0.01 reads: a shard once read is kept |

There are also about 590 EMF notifications per cycle, from the load and the unload. The maintenance adapter
receives them and passes over them at once.

### What a save touches

- **Per changed partition:**
    - a catalog put;
    - the reverse index's targets, computed by scanning the partition;
    - the location index's objects, recomputed.
- **The sidecar files are written only where a value changed.** The 20 saves after attribute edits wrote **no
  shard**. The save after the reference and structural edits changed 32 partitions, and rewrote 27 shards of the
  location index and 28 of the reverse index, each read, merged and written back.

### Where the time goes

**Reads**, with the loads and evictions they cause (2,441 samples):

| Work | Share |
|---|--:|
| EMF: parsing loaded partitions | 45% |
| EMF: unloading evicted partitions | 30% |
| Tessera's after-load bookkeeping, without those unloads | 14% |
| of which the registry's root rekey | 4.3% |
| of which the location index | 5.4% |
| The maintenance adapter's notifications | 9% |

The rest of the after-load bookkeeping is the containing-partition hints, the catalog and sidecar shards, the
lifecycle state and the LRU, each at 1.3% or less.

**Saves** (240 samples, nearly all of them the save after the reference and structural edits):

| Work | Share |
|---|--:|
| Scanning loaded partitions for references to added objects | 86% |
| EMF: serializing partitions | 9% |
| The location index, the reverse index's targets and the sidecar shards | under 4% together |

### Two costs that grow with the model, on the paths an application waits for

1. **Every reload scans the whole registry.** `PartitionRegistry.rekeyRoot` removes a partition's old root key
   with `byRoot.values().removeIf(each -> each == partition)`, a pass over the weak map of every registered
   partition. At 1,107 partitions that is 4.3% of read time. It grows with the partition count: at 45,458
   partitions, a model of 10⁵ objects with a partition per book, it would be about 40 times as much a load.
   Removing the old root's key directly makes it constant.
2. **A save scans every loaded object once per added object.** Every containment add goes into the save plan's
   reparented list, a brand-new object's too. `CrossReferenceScanner.markInboundReferencesDirty` then scans every
   loaded partition for references into each one. The 200 new loans were 200 full scans, 86% of the save. Two
   ways to make it smaller:
    - one pass over the loaded partitions for all the added objects at once, about 200 times less here;
    - no scan at all for a new object, which no stored partition can refer to. That needs checking against the
      reason the scan exists: a reparent through a non-fragmenting reference, whose ID EMF reassigns.

Each is a change to the framework's behaviour, to be made and reviewed on its own.

### What this means for ADR 0015

- **The hot records live in memory and change at load-and-evict frequency:**
    - registry lookups and the root rekey;
    - the lifecycle state;
    - the LRU order;
    - the containing-partition hints;
    - the location index's in-memory map.

    A cycle costs 0.65 ms, and the record writes in it number about a dozen, against which a generated EMF access,
    at tens of nanoseconds, is small. The LRU order and the lookups by resource and by root are better kept as plain
    Java indexes beside the model: the LRU order moves on every touch, and moving an element of an `EList` is linear
    in the list.

- **The persisted records are written only by a save, and only where structure or references changed.** The
  catalog is nearly cold.
- **The largest bookkeeping write per load is the location index's re-registration** of every object of the loaded
  partition. It is worth a look of its own: the stored copy just read changes nothing a save has not already
  recorded, unless another session wrote it.

## 15. Failed reads (2026-12-04)

Until now the harness failed writes and deletes, never reads. Failing every read in turn, a partition's bytes or a
sidecar shard, in every sequence of up to two operations, found eight Tessera bugs
([findings 48–55](experiment-plan.md#findings)). They share one cause: **EMF hides a failed read.** A resource whose
input stream fails is marked loaded, and empty. Proxy resolution swallows the exception and gives back the proxy, so
navigation goes on through it, and an edit made there is lost. Tessera's own code then met the failure part way
through a change, with half of it made.

The design that came out of it:

- **A failed read is reported, and the operation can be made again.** It is a `PartitionReadException`, an
  `UncheckedIOException` naming the partition. Where EMF swallows it, the manager records it, and the outermost
  operation reports it as it closes. The partition goes back to unloaded, as an evicted one does, so the next access
  reads it again.
- **Read first, then change.** Registration, the save and plans read every record they need before they change any.
  A plan also loads and holds the partitions that refer to what it moves, and reads a reload's bytes before
  unloading anything. A failed read then leaves nothing half made.
- **Under EMF Transaction, the command rolls back.** A pre-commit listener vetoes a transaction in which a read
  failed. For the rollback to be exact, a proxy whose resolution failed stays unresolved until the failure is
  reported, and the change recorder records a replaced proxy as its loaded object only if the edit reached that
  object.
- **Not under plain access.** A plain edit is not atomic. A read that fails part way leaves what was made before
  it, as in plain EMF: the application sees the report, but no rollback.

What it costs:

- a plan that re-homes objects reads the whole reverse-reference and location indexes once per session;
- the referrers a plan holds can take the load past the budget while it runs;
- a stack walk on each failed proxy resolution, to tell EMF's resolution from other callers. It runs only when a
  read fails.

The rule that came out of it applies beyond reads. **A change made in steps should do everything that can fail first,
and only then change anything.** Writes and deletes already ran last; now reads run first.

## 16. What the EMF bookkeeping costs (2026-12-05)

[ADR 0015](../adr/0015-bookkeeping-as-an-emf-model.md) asks for the time and heap its EMF bookkeeping adds before
more state moves into it. This section measures them in the cold-start and update-save scenarios, plain and under
EMF Transaction. The prototype is the slower form: dynamic EMF. It holds part of the state: the registry (L6), the
containing-partition hints (L9) and the queued deletes (L10).

**Method.** The runner's `--bookkeeping map --bookkeeping emf` runs each Tessera cell twice in one run, once under
today's maps and once under the EMF model. The two share one prepared model, and their forks are shuffled together.
[`bookkeeping_cost.py`](../../tools/research/bookkeeping_cost.py) pairs them. A fork's value is the median of its
iterations, and each side's value is the median over its forks. The ratio is EMF over maps, with a 95% bootstrap
interval. Pooled over cells, it is the geometric mean of the cells' ratios. Both runs are on commit `bfc9b5d`, at the
equal heap of 1 GiB, on the 4-vCPU cloud VM. That VM failed the plan's timing gate in the
[first pilot](README.md#pilot), so the time ratios are less certain than the heap ones.

| Run | Cells | Forks a side | Took |
|---|---|---|---|
| [cold start](results/derived/2026-12-05-bfc9b5d/bookkeeping-cost.md) | 22: both hub policies, 10⁴ to 10⁶ objects (3·10⁶ sharded), both access modes | 20 (5 at 3·10⁶) | 31 min, 820 forks |
| [update and save](results/derived/2026-12-05-bfc9b5d-2/bookkeeping-cost.md) | 40: both hub policies, 10⁴ to 10⁶ objects, changes A and S, both access modes | 5, of 20 iterations each | 2 h 42 min, 400 forks |

Pooled over cells:

| Scenario | Metric | Plain | EMF Transaction |
|---|---|--:|--:|
| cold start | heap retained | 1.072 (1.069–1.074) | 1.071 (1.070–1.073) |
| cold start | open and first access | 1.002 (0.978–1.033) | 1.021 (0.995–1.044) |
| update and save | update and save | 0.996 (0.964–1.040) | 1.001 (0.968–1.042) |
| update and save | save | 0.997 (0.965–1.043) | 1.003 (0.967–1.041) |

What it shows:

- **The cost is heap: 120–130 bytes per partition.** After a cold open, the EMF model retains 7% more than
  the maps do, with very tight intervals. The difference grows with the number of partitions, of 89 objects each
  here: +1.3 MiB at 10⁶ objects (about 11,200 partitions) with the root hub, +1.4 MiB sharded, and +4.3 MiB at
  3·10⁶ sharded. At 10⁶ objects that is 5% with the root hub and 14% with the sharded one, because Tessera retains less
  in total there. It is the same plain and under EMF Transaction.
- **Opening takes at most a few microseconds per partition longer.** Pooled, the difference is within ±4%. Up to
  10⁵ objects no cell takes longer. Five of the 22 cells take significantly longer, all at 3·10⁵ objects or more:
    - sharded at 10⁶ objects: +29 ms (+11%) plain, +24 ms (+8%) under EMF Transaction, about 2–3 µs per
      partition;
    - sharded at 3·10⁶ under EMF Transaction: +102 ms (+19%), on 5 forks;
    - root at 3·10⁵ objects: about +28 ms (+8–9%) in both modes.

  With the root hub, 10⁶ objects does not differ, and one small cell is faster under the EMF model. So the cost
  shows only in the largest models, and not in all of them; it is not a steady rate.
- **The update and the save do not see it.** Pooled, both are within ±4% of the maps. Per metric, one or two of
  the 40 cells differ either way, as chance gives at 95%. Each cell's own interval is wide on 5 forks, ±10–25%. The
  bytes and files written and deleted, partitions and sidecar alike, are identical in all 240 pairs. This fits
  [section 14](#14-where-the-bookkeeping-is-hot-2026-12-04): what a save touches per changed partition is the
  catalog and the sidecar indexes, none of which the prototype holds.

What it does not show:

- **The rest of the state.** The lifecycle state, the eviction counts and the LRU, and the catalog (L8) are still
  outside the model. Moving them in adds records of their own. The LRU and the eviction counts change on reads,
  which neither scenario here exercises much.
- **Generated classes.** A generated object holds its features in fields, not in a settings array beside them:
  58 bytes against 82 for the same object, and faster reads
  ([measured](bookkeeping-formats.md#dynamic-emf-against-generated-classes)). The heap per record would be lower.
  That is not measured here.
- **The reads.** Cold random reads, the read mix and eviction under a budget touch the registry and hints on
  every access ([section 14](#14-where-the-bookkeeping-is-hot-2026-12-04): 0.4–0.9 registry lookups per read).
  The runner's `--bookkeeping` applies to them too, but they were not run here.

## 17. Persisting the bookkeeping in an EMF format (2026-12-05)

With the partition-level state in an EMF model ([ADR 0015](../adr/0015-bookkeeping-as-an-emf-model.md)), the
question its option 3 left open comes back: should what Tessera stores beside the partitions be stored as EMF too?
This section describes what is stored today, the alternatives, and what any of them must keep. It builds on the
measurements in [bookkeeping formats](bookkeeping-formats.md).

### What is stored today, and what is not

**Stored: three sidecars beside the partition files**, each a map keyed by partition ID:

| Sidecar | Value |
|---|---|
| Catalog (L8) | the partition's model |
| Reverse-reference index (L7) | the IDs of the objects it refers to in other partitions, comma-separated |
| Location index (L12) | the IDs of the objects it holds, comma-separated |

- **Sharded** 256 ways by the low byte of the key's `String.hashCode()`, as `.properties` files
  ([ADR 0009](../adr/0009-sharded-sidecars.md)). A lookup reads one shard; a save writes only the shards that
  changed, none when nothing did.
- **Merged on write:** a save reads each changed shard as the store holds it, applies its changes by key, and writes
  it back with a conditional write, so two sessions do not lose each other's entries.
- **Two lookups go the other way**, partitions by model and referrers by target, and read all 256 shards. They run
  when a model is deleted or an object re-homed, not on a save.
- **Not committed with the partitions.** A save writes the partition files and the sidecar shards as conditional
  writes of their own. The manifest commit of [ADR 0007](../adr/0007-manifest-single-cas-commit.md) is in the store
  layer, but the save does not route the sidecars through it.

**Not stored: the rest of the bookkeeping**, which ADR 0015's EMF model now holds under
`-Dtessera.bookkeeping=emf`:

- the registry, with each partition's state, root, store token and version, and the models;
- the containing-partition hints;
- the queued deletes;
- the eviction manager's pins, holds and open scopes.

Each session rebuilds it as partitions load, from the partition files, the catalog and the store's tokens, or it is
the session's own. It should stay that way:

- **Pins, holds and open scopes** belong to the session that made them. Carried over a restart, they would only be
  stale.
- **A hint is a hint.** It is recomputed when a partition loads.
- **A queued delete lives until the save that commits it.** Storing it would only matter for recovering an
  uncommitted delete after a crash, which the design does not attempt.

So the question is about the three sidecars. Persisting the bookkeeping in an EMF format means storing them as EMF.

### What the formats cost

Measured on the same records ([bookkeeping formats](bookkeeping-formats.md)), at 10⁶ objects and a partition per
branch (11,767 partitions):

| Format | On disk | Point read | Point write | Heap, all read |
|---|--:|--:|--:|--:|
| Today's `.properties`, 256 shards | 10.0 MB | 0.11 ms | 0.46 ms | 14 MB |
| XMI, one resource | 38.3 MB | 376 ms | 618 ms | 69 MB |
| EMF binary, one resource | 9.9 MB | 217 ms | 405 ms | 67 MB |
| XMI, 256 shards | 38.3 MB | 1.6 ms | 2.8 ms | 69 MB |
| EMF binary, 256 shards | 10.0 MB | 0.87 ms | 1.9 ms | 67 MB |
| XMI, 256 shards, a partition's object IDs as one string | 10.4 MB | 0.18 ms | 0.51 ms | 13 MB |

**Sharding decides the order of magnitude, and modelling decides the size.** Sharded, every EMF format is within a
few milliseconds a point operation. A `String` per object ID costs up to five times the heap, and in XMI 3.8 times
the bytes; one string per partition costs what today's values do.

### The alternatives

1. **Keep the `.properties` sidecars.** The baseline: the fastest point operations, no migration. The model in
   memory and the files on disk are two schemas, and the stored one is a hand-written format with no version of its
   own.
2. **A `Resource` of Tessera's own over today's files** (ADR 0015's "middle way"). Loading a shard reads today's
   `.properties` and gives a resource of records; saving it writes the same bytes.
    - **No migration:** nothing on disk changes.
    - **One record for one fact.** The catalog is the stored form of a model's membership, which the EMF model now
      also holds as `Model.partitions`: two records of one fact, kept in step by hand. With the catalog's shards as
      resources of records, the model in memory can be built from them, and the pair is one.
    - **Costs:** a serializer of Tessera's own, and merge on write redone by record ID in the resource's save.
    - **Any later format is a change of resource factory**, not of the code that uses the records.
3. **Sharded EMF resources, as XMI or EMF's binary format.** The stored format becomes EMF's. The choices within it:
    - **One resource per sidecar per shard**, not one record per partition holding all three. A combined record means
      a point write rewrites all three sidecars' data in its shard; today, an edit that only moves objects writes the
      location index alone.
    - **XMI or binary.** XMI with one string per partition is today's size, 1.1 to 3.3 times today's point
      operations, and readable and comparable in EMF's tools. Binary is as compact, 1.7 to 8 times today's point
      operations, and not readable.
    - **A partition's object IDs as one string**, as today's values are, not as a many-valued attribute.
    - **The shard of a key stays `String.hashCode() & 255`**, which the Java Language Specification fixes, so a
      store stays readable by another JVM and a later release.

    It costs a migration of the stored format, merge on write by record ID, and a version boundary: a store written
    in the new format cannot be opened by 2.0. Conditional writes are per file and available for a shard, but
    today's shard writes do not use them: a shard is read again, merged and overwritten, and the moment between the
    read and the write is still open ([section 20](#20-the-sidecars-as-sharded-emf-resources-proposal-2026-12-06)).
4. **One resource for all of it.** Out: 0.2 to 0.6 s a point operation at 10⁶ objects, the cost ADR 0009 removed.
5. **Tessera partitions its own bookkeeping** (ADR 0015's option 5). An inner manager holds the record shards as
   partitions: records placed by key and never moved, so it needs no location or reverse index of its own, with
   references between records as self-describing proxy URIs ([ADR 0005](../adr/0005-self-describing-proxy-uris.md)).
    - **What it would gain:** memory bounded by the working set (today a sidecar keeps every shard it has read, which
      is why Tessera's metadata grows with the model once warm, workstream 4); the same store and conditional writes
      as the partitions; and a way to commit sidecars and partitions together.
    - **What it needs worked out:** the inner manager's loads must not re-enter the outer manager; a budget of its
      own; the order of the two managers' writes in one commit; and merge by record ID.

    It builds on 3, and is worth a prototype of its own.

### What any of them must keep

- **Per-record dirtiness.** Today an edit that leaves a partition's cross-references as they were writes no shard:
  the reverse index returns early on unchanged targets (ADR 0009). An EMF resource must not mark its shard changed on
  any touch.
- **The one large row.** The root partition's reverse-index entry names every target: 586,271 characters in ADR
  0009's model. No format makes it smaller; only splitting the row would.
- **Reverse lookups stay whole reads,** unless the inverse is stored too, which doubles the writes on the common path
  to speed up the rare one.
- **IDs, not references, in the stored form.** A stored record names its model by ID. References between records
  belong in memory, where EMF keeps the opposites; across shards on disk they would be proxies, resolved on read.
- **The commit does not change with the format.** In 1 to 4, partition files and sidecar shards are written apart,
  and a crash between them is seen as it is today. Only 5, or routing the sidecar shards through the manifest commit,
  changes that.
- **Validation can move to the read.** Stored as EMF records, a shard can be checked as it is read by the
  bookkeeping's `EValidator`, so the catalog's side of R4 is checked where the data comes in, not only at rest.
- **Generated code.** Whichever alternative, the generated classes ADR 0015 plans for are what would hold the
  records: 58 bytes against dynamic EMF's 82 for the same object in an earlier measurement.

### Recommendation

1. **Next, if any: 2.** It makes the catalog and the models in memory one record, at no migration, and makes a later
   change of format a change of resource factory.
2. **Then 3 only with a reason of its own:** a versioned schema, tooling over the stored records, or as the ground
   for 5. As one resource per sidecar per shard, with a partition's object IDs as one string; XMI to read them,
   binary to keep them small.
3. **5 as a separate prototype**, if the bookkeeping's warm memory turns out to matter.

## 18. Documenting how partitions are managed (proposal, 2026-12-05)

**Built on 2026-12-07** as recommended below, options 1, 2 and 3:
[how Tessera manages partitions](../partitions.md), its lifecycle and class diagrams generated from the code and
checked by `PartitionsPageDiagramsTest`, and `core`'s `package-info` pointing to it.

Developers and maintainers need a conceptual picture of how Tessera manages partitions: its data model, its state
model and its sidecars. This section is the plan for providing one. It is to be built once
[ADR 0015](../adr/0015-bookkeeping-as-an-emf-model.md) is decided, so that the page describes the bookkeeping as it
will stay: the ADR's last step calls it up.

### What exists, and the gap

| Where | What it covers | What it does not |
|---|---|---|
| [Architecture](../architecture.md) | the components, and five runtime flows with diagrams | the records, the states, the files |
| [Code tour](../code-tour.md) | where things are in the code, package by package | a model of the records and their rules |
| [Specification](../emf-model-partitioning-spec.md) | the requirements, by section | one picture: the state model is spread across sections |
| ADRs 0005, 0007, 0009, 0010 and 0015 | why each design was chosen | what the parts are together |
| This review: [sections 2–4](#2-the-state-tessera-keeps), and the location records after them | the state Tessera keeps, the lifecycle, the rules (R1–R10, S1–S5), and the location records (L1–L12) | it is a dated log, and the inventory has changed since |

The material exists; what is missing is one maintained conceptual picture.

### Options

1. **A conceptual reference page,** "How Tessera manages partitions", under Reference beside Architecture, which
   keeps the flows. Four sections, each with a diagram:
    - **Data model:** a model and its partitions; a partition's identity (ID, model ID, resource) and what changes
      over its life; the bookkeeping's records, and what keeps each one.
    - **State model:** the lifecycle (new, loaded, evicted, deleted, released), each transition with the event that
      makes it; and, beside it, what keeps a partition resident: pins, holds, a structural move's hold, an open
      operation, a suspension.
    - **Storage:** the partition files and their case-safe names; the three sidecars, what each holds, how they are
      sharded and merged on write; on the object store, the manifest commit; and a small example of the files on
      disk.
    - **Rules:** R1–R10 and S1–S5, a line each, with how they are checked (`PartitionInvariants`, and the
      bookkeeping's `EValidator`).
2. **Diagrams generated from the code, checked in the build,** as the tutorial's snippets are checked against their
   source: the lifecycle from `PartitionState.mayBecome`, and the class diagram from `tessera-bookkeeping.ecore`,
   which the code is generated from. A test fails when a diagram and the code disagree.
3. **A `package-info.java` for `core`,** carrying the same concepts at the level of the classes (`DefaultPartition`
   as a facade over its cell, `Bookkeeping`, the sidecar classes), for maintainers in the IDE. Internal: most of these
   classes are not public.
4. **A runnable walk-through:** a small demo or test that partitions a tiny model and prints, at each step, each
   partition's state, the sidecar entries written and the files on disk. As a checked snippet, the page can quote
   its output.
5. **An inspection view of a live session.** The bookkeeping is an EMF model under ADR 0015, so a session could
   export a snapshot of it, with the sidecars, as XMI, to open in EMF's tree editor or Ecore Tools. A debugging aid
   more than teaching material.
6. **A visual explainer outside the docs site,** stepping through a partition's life. Good for onboarding or a
   talk, but a second place to keep current.

### Considerations

- **Two audiences.** Application developers need what they can observe: what a partition is, when it loads and is
  evicted, what pins and holds do, which files to back up. Maintainers also need the records, the rules and the
  locks. One page serves both if the internal sections say they are.
- **Concepts, not one representation.** The page describes the bookkeeping behind its interface. Until ADR 0015 is
  decided it has two representations, Java maps and the EMF model; after, one. That is why the page waits for the
  decision.
- **Drift is the main risk.** This review shows how fast the inventory moved: twelve records, several since
  derived or removed. Generated diagrams (2), and each rule linked to the code that checks it, keep the page true.
- **The ADRs say why.** The page says what the parts are, and links each to its decision record rather than
  repeating it.

### Recommendation

1 and 2: one reference page in four sections, its lifecycle and class diagrams generated from the code and checked
in the build. Then 3, a short `package-info` for maintainers that points to the page. 4 later, if onboarding shows
that people need to run it to see it.

## 19. The generated bookkeeping, with all its state, measured (2026-12-05)

[Section 16](#16-what-the-emf-bookkeeping-costs-2026-12-05) measured the prototype: dynamic EMF holding the
registry, the hints and the queued deletes. Since then, the rest of the state has moved into the model: each
partition's lifecycle state, root, store token and version, `Model`, and the eviction marks
([ADR 0015](../adr/0015-bookkeeping-as-an-emf-model.md), "Then the rest of the state"). Its code is now generated by
ModelForge ("Then generated"). This section measures that version, which is what would ship, in all five
performance scenarios. It is on commit `08f9c62`, which also has the fix for finding 56.

**Method.** The method is that of section 16, with two differences:

- **Fewer forks.** The question was whether the EMF bookkeeping costs too much to accept, not the size of the
  cost to a few percent. So each scenario ran with fewer forks than the full profile's: cold start with 5 a side,
  update and save with 2, cold random read and eviction budget with 3, and the read mix with 1. The pooled ratios
  are as reliable as before; a single cell's interval is wide, and at 2 forks a side it is little more than the
  range of the two.
- **The read scenarios.** [`bookkeeping_cost.py`](../../tools/research/bookkeeping_cost.py) now pairs cold random
  read, eviction budget and the read mix too. A cell there is also told apart by its budget, working set, access
  distribution and locality. A read-mix cell has one fork a side, so it has no interval of its own, and the pooled
  interval resamples the cells instead of their forks. For the eviction budget it compares the heap after the
  reads, not the heap they retained: see below.

The runs were made one at a time, on the 4-vCPU cloud VM with nothing else running on it, at the equal heap of 1 GiB.
The caveat of section 16 stands: that VM failed the plan's timing gate, so the time ratios are less certain than the
heap ones.

| Run | Cells a side | Forks a side | Took |
|---|--:|--:|---|
| [cold start](results/derived/2026-12-05-08f9c62/bookkeeping-cost.md) | 22 | 5 | 11 min |
| [update and save](results/derived/2026-12-05-08f9c62-2/bookkeeping-cost.md) | 40 | 2, of 20 iterations each | 62 min |
| [cold random read](results/derived/2026-12-05-08f9c62-3/bookkeeping-cost.md) | 52 | 3 | 20 min |
| [eviction budget](results/derived/2026-12-05-08f9c62-4/bookkeeping-cost.md) | 56 | 3 | 23 min |
| [read mix](results/derived/2026-12-05-08f9c62-5/bookkeeping-cost.md) | 76 | 1, of 20 iterations | 2 h 14 min |

No fork failed. Pooled over cells, EMF over maps, with 95% intervals:

| Scenario | Metric | Plain | EMF Transaction | The prototype, plain (section 16) |
|---|---|--:|--:|--:|
| cold start | heap retained | 1.056 (1.054–1.058) | 1.053 (1.052–1.057) | 1.072 (1.069–1.074) |
| cold start | open and first access | 1.028 (0.956–1.122) | 1.018 (0.952–1.101) | 1.002 (0.978–1.033) |
| update and save | update and save | 1.011 (0.978–1.042) | 1.005 (0.981–1.030) | 0.996 (0.964–1.040) |
| update and save | save | 1.011 (0.980–1.043) | 1.002 (0.978–1.026) | 0.997 (0.965–1.043) |
| cold random read | heap retained | 1.036 (1.034–1.037) | 1.034 (1.033–1.037) | not measured |
| cold random read | open and reads | 1.029 (0.986–1.060) | 1.014 (0.968–1.057) | not measured |
| eviction budget | heap after the reads | 1.001 (1.001–1.003) | 1.002 (1.001–1.003) | not measured |
| eviction budget | reads | 1.020 (0.992–1.047) | 1.013 (0.995–1.051) | not measured |
| read mix | heap retained | 1.039 (1.029–1.049) | 1.039 (1.029–1.049) | not measured |
| read mix | the mix | 1.007 (0.979–1.035) | 1.004 (0.972–1.033) | not measured |

What it shows:

- **No measurable time cost, anywhere.** Every pooled time ratio is between 1.00 and 1.03, and every interval
  includes 1. That holds for opening, reading, evicting under a budget, the read mix, and the update and save,
  plain and under EMF Transaction. Some single cells differ, but they differ both ways in about equal numbers, as
  chance gives:
    - 1 of 22 in cold start;
    - in update and save, 8 higher and 6 lower in save time, on 2 forks a side;
    - 3 higher and 2 lower in cold random read;
    - 5 higher and 2 lower in eviction budget;
    - none in the read mix.

  So the reads, which touch the registry and the hints on every access
  ([section 14](#14-where-the-bookkeeping-is-hot-2026-12-04)), do not see the model.
- **Less heap than the prototype, though it holds more.** After a cold open, the generated model retains 5.6% more
  than the maps, down from 7.2% for the dynamic prototype. At 10⁶ objects, about 11,200 partitions of 89 objects
  each, it retains:
    - with the root hub, +890 KiB, about 80 bytes a partition, down from +1,312 KiB;
    - with the sharded hub, +1,042 KiB, about 95 bytes a partition, down from +1,445 KiB.

  Generated classes keep a record's features in fields instead of a settings array
  ([measured](bookkeeping-formats.md#dynamic-emf-against-generated-classes)), and that saves more than the moved
  state adds. After cold random reads the difference is 3.5%, and after the read mix 3.9%: the same few bytes a
  partition, against a larger total.
- **Under a budget, the same heap.** After the reads, the EMF bookkeeping holds 0.1–0.2% more than the maps:
  +37 KiB in the median cell, from −105 to +161 KiB, on 15–55 MiB. The heap they *retained* had suggested the
  opposite: 1% less, in 32 of 56 cells, by up to 293 KiB. That was the scenario's measuring window, not the
  bookkeeping:
    - **Where the window opens.** The eviction-budget scenario takes its first reading after the cold open,
      because it times the reads alone. The other scenarios take it before the open.
    - **What the open builds.** Loading the root partition records a containing-partition hint for every partition
      its contents name, about 1,100 here. The EMF model keeps a hint as the reference `containedIn` between two
      records, so it makes a record for each partition then: it starts the reads 190 KiB higher with the root hub,
      and 133 KiB higher sharded, 120–170 bytes a partition. The maps keep a hint as one map entry.
    - **What the reads build.** As each partition first loads, the maps add its registry entries: by resource, by
      ID, by root. The EMF model fills in the record it already has. So the maps grow more during the reads, and
      the retained heap, which counts only the reads, favoured the model by what it had spent before them.

  The bookkeeping costs here, then, what it costs everywhere else: a little more heap, made at open.
- **The same plain and under EMF Transaction**, as in section 16.

**The code.** As built, both bookkeepings exist side by side, behind the `Bookkeeping` seam, so nothing has been
removed yet. Accepting ADR 0015 would remove the maps' side and keep the model's:

| | Lines of code |
|---|--:|
| The maps' side, which would go: `MapBookkeeping` and `PartitionRegistry` | 180 |
| The model's side, hand-written: `EmfBookkeeping`, its validator (94 lines) included | 765 |
| The model's side, generated by ModelForge (`internal.bookkeeping`), never edited | 1,635 |

The counts leave out comments and blank lines. Two more pieces serve the maps but would stay: a partition's plain
`PartitionCell.Fields` (39 lines), its cell until it is registered, and `EvictionMarks.InMemory` (84), an eviction
manager's marks until a partition manager gives it the model's. So the EMF bookkeeping is about 585 more
hand-written lines than the maps it replaces, and 1,635 generated ones. In return, the rules about the bookkeeping alone (R10, R6, R7's open scopes and the
catalog's side of R4) become EMF constraints, checked by EMF's `Diagnostician`, in place of hand-written checks in
`PartitionInvariants`. Those checks stay while the maps remain the default.

What it does not show:

- **The precision a paper needs.** With 1 to 5 forks a side, a single cell's interval is wide, and the read mix has
  none. The pooled results are firm enough to say that nothing costs time and how much heap the model adds. The
  full profile's forks, on the workstation, would pin each cell down.
- **The remaining state.** The LRU order, the lookups by resource and by root, the catalog (a sidecar) and the
  per-object indexes are still outside the model.

**Reading.** On cost, nothing measured here argues against ADR 0015. Time does not change, and the heap cost is
smaller than the prototype's: under 100 bytes a partition, 3–6% of what Tessera retains after opening and reading,
0.1–0.2% of its whole heap under an eviction budget. What remains to weigh is
the code: more of it, partly generated, against rules that EMF checks itself.

## 20. The sidecars as sharded EMF resources (proposal, 2026-12-06)

[Section 17](#17-persisting-the-bookkeeping-in-an-emf-format-2026-12-05) found that storing the sidecars as EMF is
feasible at about today's cost: sharded by key as today, one record per partition, binary or with a partition's
object IDs as one string, and loaded a shard at a time. What it would still cost is a migration of the stored format,
and today's merge on write redone by record ID. This section works out the design and how to test it.
[ADR 0017](../adr/0017-sidecars-as-sharded-emf-resources.md) is the proposal.

### What today's shard write does

`ShardedSidecar.save()` writes only the shards that changed. For each one, it reads the shard again from the store,
applies this session's changes over it key by key, and writes the result. The write is a plain overwrite: the store's
URI handler maps EMF's `createOutputStream` to `openOutput`. Partition files, by contrast, use the store's conditional
`openConditionalOutput(uri, expectedToken)`. So the moment between a shard's read and its write is open, as the
class's own documentation says: two sessions saving one shard at that moment can lose one's entries. The store
offers conditional writes per file, on S3 and on local files alike; the shards did not use them.

**Since 2026-12-06 they do**, as the first change of step 1 below. A shard in a store is read with its token, and
written on condition of it, through a new option of the store's URI handler. A shard that changed while it was read,
or before it was written, is read again, merged again and written again, up to five times; then the save fails with a
conflict, and the shard is saved by the next one. A shard on a plain file URI, with no store installed, has no token
and is overwritten as before; and an emptied shard is still deleted unconditionally, as the store has no conditional
delete. `ConditionalShardWriteTest` races a second session into each moment, and, against the code before the
change, finds entries lost.

### Options and considerations

**1. What is stored.** The three sidecars, each keyed by partition ID: the catalog (L8, the partition's model), the
reverse-reference index (L7, the objects it refers to in other partitions) and the location index (L12, the objects
it holds). The session's own bookkeeping (pins, holds, open scopes, hints, queued deletes) stays unstored, for the
reasons in section 17.

**2. The same records as the in-memory bookkeeping, or a stored schema of its own.**

- **The same `PartitionRecord`**, with stored features beside the session's transient ones. One record for one
  fact. But a record would then exist only once its shard had been read, the bookkeeping's resource would become 256
  shard resources a sidecar, and every change to the session's metamodel would become a change of the stored format.
- **A small stored metamodel of its own:** a catalog entry, a reference entry and a location entry, each with the
  partition's ID. The in-memory `Model.partitions` is built from the catalog entries as they are read. Two schemas
  again, but both EMF, and the stored one can stay small and stable, and be versioned on its own.

The second is the one to start from.

**3. Records in a shard.**

- **One resource per sidecar per shard,** as today: a move that changes no cross-reference writes the location index
  alone, and a partition load reads the catalog's shard only.
- **One combined record per partition,** holding all three: one file to read where all three are wanted, but every
  point write rewrites all three sidecars' data in its shard.

Either way a record's partition ID is EMF's ID attribute, so a lookup is the resource's intrinsic-ID map, never a
scan of the resource. The shard of a key stays `String.hashCode() & 255`.

**4. Encoding.**

- **XMI:** readable and comparable in EMF's tools; 1.1 to 3.3 times today's point operations, at today's size with
  one string per partition.
- **EMF's binary format:** as compact, 1.7 to 8 times today's point operations, and not readable. How it reads a
  record written under an older version of the metamodel is to be checked in the prototype.
- **A partition's object IDs as one value**, through an `EDataType` of Tessera's own, an ID list: typed in memory,
  one string on disk. Not a many-valued attribute, which costs up to five times the heap.
- **Deterministic output:** records in a fixed order, so an unchanged shard writes the same bytes.
- **The one large row,** the root partition's reverse-index entry (586,271 characters in ADR 0009's model), stays
  large in any format unless the row itself is split.

**5. Dirtiness.** A shard is written only when a stored value in it changed, as today. Tessera tracks that itself:
EMF's `isModified` is set by any change, and EMF's `OPTION_SAVE_ONLY_IF_CHANGED` compares by serializing the shard,
which costs on every save what it saves.

**6. Merge on write, by record ID.** Each shard keeps a log of this session's changes since its last save: the
records set, by ID, and the IDs removed. A save loads the store's copy into a scratch resource set, replays the log
over it by ID, and writes it. Replaying an EMF `ChangeDescription` instead would mean applying changes recorded on
one set of objects to another, loaded afresh. Where both sessions changed one key, the one that saves last wins, as
today; the key is a partition, whose own file the store's conditional write guards.

**7. Conditional shard writes.** Read the shard with its token, merge, and write it conditionally on that token. On
a conflict, read it again, merge again and retry, a bounded number of times. That closes the moment today's write
leaves open. It is independent of the format, and could be done in today's `.properties` sidecar first.

**8. Loading, and memory.** Shards are read one at a time into a resource set of their own, never the managed one.
A shard resource can be unloaded, which today's sidecar never does: it keeps every shard it has read, which is why
Tessera's metadata grows with the model once warm (workstream 4). A bounded cache of shard resources would bound it,
and is a step toward section 17's option 5.

**9. The commit.** Shards are written apart from the partition files, as today, and a crash between them is seen as
it is today. Routing the shards through the manifest commit of [ADR 0007](../adr/0007-manifest-single-cas-commit.md)
is a decision of its own.

**10. Migration, and the version boundary.** The riskiest part.

- **Lazily, a shard at a time,** as today's sidecar migrated its single file: where a shard has no new file, its
  `.properties` file is read, the shard is marked changed, the next save writes it in the new format, and the old file
  is deleted after that save. An interrupted migration reads the old file again.
- **An older Tessera is the hazard.** 2.0 would find no `.properties` shards and read every sidecar as empty: a
  model delete would find none of its partitions. So a store needs a marker of its format, and one of:
    - a major version, the migration documented as one way;
    - writing both formats for a release, so that the older reader still finds its files;
    - an explicit migration command, instead of migrating as a side effect of a save.
- **The stored metamodel's own versions:** a versioned namespace URI, and an upgrade on load from each older one.

**11. Validation on read.** Each shard can be checked as it is read, by an `EValidator` for the stored package: the
catalog's side of R4, well-formed IDs. A shard that fails to read, or fails the check, fails loudly and can be read
again, as partition reads do since findings 48 to 55.

### How to get there

1. **A `Resource` over today's `.properties` files** (section 17's option 2). It builds the seam: shard resources,
   merge by record ID, per-record dirtiness, and conditional writes. Nothing on disk changes, so it needs no
   migration. The conditional writes alone are worth it.
2. **XMI and binary resource factories behind that seam,** chosen by a store setting, with the format marker and the
   lazy migration.
3. **A bounded cache of shard resources;** then section 17's option 5, Tessera partitioning its own bookkeeping, only
   if warm memory turns out to matter.

### How to test it

- **Unit tests:**
    - a round trip of each sidecar in each format, the bytes the same each time;
    - no write when no stored value changed, and an emptied shard deleted;
    - the large row;
    - a merge with a second session writing the same shard;
    - a conditional write that conflicts, and its retry.
- **Migration tests:**
    - a store written by 2.x, opened by the new version;
    - a store with shards in both formats;
    - a write failed at each step of a migration, then the store opened again.
- **The equivalence harness:** the sidecar format as a dimension of its cells: `properties`, `xmi`, `binary`. Its
  checks of the stored state and its other-session arm already read and write shards. The exhaustive sequences then
  fail each shard read and write in turn, at tier 2, and at tier 3 before a release.
- **Performance:**
    - the [bookkeeping formats](bookkeeping-formats.md) harness for point reads and writes;
    - a sidecar-format dimension in the runner, in cold start, update and save, and the read mix, paired and pooled
      as `bookkeeping_cost.py` pairs the bookkeepings;
    - the I/O counter, for the bytes and files a save writes;
    - the warm heap, with and without a bound on cached shards.

### Step 1, as built (2026-12-06)

Step 1 is built, in two changes: the conditional shard writes above, then the resource seam.

- **The stored model,** `tessera-sidecar.ecore`, generated with ModelForge into `internal.sidecar` and checked against
  a fresh generation as the bookkeeping's code is. An abstract `SidecarEntry` holds the partition's ID, EMF's ID
  attribute. `CatalogEntry` adds the model's ID; `ReferenceEntry` and `LocationEntry` add an `IdList`. That is a data
  type of Tessera's own, held as the one comma-separated string it is stored as, so a record does not cost a list.
- **`SidecarResource`,** one a shard: its contents are the shard's entries, of one class. It reads and writes the
  `.properties` bytes of before: the same keys and values, in key order and without the date line, so the same
  entries write the same bytes, and either version reads what the other wrote. It finds an entry by ID through a map
  of its own: EMF's ID lookup scans the whole resource on a miss, and a lookup of a partition a shard does not hold is
  the common case.
- **`ShardedSidecar`** holds shard resources, and logs this session's changes by record ID. A save reads the store's
  copy into a resource of its own, replays the log over it, writes it on condition of its token, and keeps it.
- **Validated on read** by `SidecarValidator`, an `EValidator` for the stored package: well-formed IDs, ID lists with
  no empty ID, and each entry in its own shard. A shard that fails is not kept, and its read fails as a read that
  cannot be done does, to be tried again. A shard that passes builds no diagnostics: each entry is asked only whether
  it is valid.

**What it costs,** measured once each on 200,000 entries in memory and on local files, against the code before
(rough, not the runner's measurements):

| | Before | Now | |
|---|--:|--:|--:|
| Heap per catalog entry held | 181 B | 218 B | +37 B |
| Heap per location entry held | 213 B | 266 B | +53 B |
| Reading all 256 shards | about 75 ms | about 110 ms | 1.45× |
| Reading one shard | 553 µs | 639 µs | 1.16× |
| Saving one changed shard | 1,037 µs | 1,662 µs | 1.6× |

The heap is the entry object, its place in the resource's contents, and for an index the `IdList` that wraps its
string: about 140 bytes a partition once all three sidecars are held. Step 3's bounded cache of shards is what would
bound it. Validating through EMF's `Diagnostician` for every entry first cost three times the time of reading every
shard; asking the validator alone, as above, brought it to the figure in the table.

### Step 2, part 1, as built (2026-12-06)

The first part of step 2 puts XMI and EMF's binary format behind the seam, with the marker and the lazy migration,
behind a switch. The default is unchanged: a store is written as before, byte for byte, and has no marker.

- **The switch,** `-Dtessera.sidecars=properties|xmi|binary`, as `-Dtessera.bookkeeping` chooses the bookkeeping:
  internal, kept until the default format and the version boundary are decided. It chooses the format of a store
  that has no marker yet.
- **The formats.** `SidecarResource` reads and writes XMI and binary through EMF's own `XMIResourceImpl` and
  `BinaryResourceImpl`, over a resource set of its own that knows the stored model's package and no other. The entries
  are written in the order of their IDs, so the same entries write the same bytes in every format. An `IdList` is the
  string its data type converts it to, through the generated factory. A file holding entries of another class fails
  its read. The shards' files end `.sxmi` and `.sbin`, not `.xmi`: tools, Tessera's own benchmarks, and a store laid out
  as Tessera 1.1.1 and earlier laid it out, with partitions as `<id>.xmi` beside the sidecars, take an `.xmi` file for a
  partition. The first run of the suite under the XMI switch found it, counting the shards as partitions.
- **The marker,** `sidecar-format.properties` beside the shards (`SidecarStore`), names the store's format and the
  stored model's namespace. A store without one is a `.properties` store. A session writing another format writes the
  marker first, on condition that there is none yet. A store with a marker is written in the marker's format,
  whatever a session's setting, so two sessions on one store write one format. A session that loses the race to mark
  a new store goes on if the winner's marker names its format, and otherwise follows it from its next save. A marker
  of another version of the stored model is refused.
- **The migration,** a shard at a time. A shard with no file in the store's format is read from its `.properties`
  file, if it has one, and logged as changed whole; the next save writes it in the store's format, and then deletes
  its `.properties` file. Shards never read stay as they are. A shard with files in both formats is read from the
  store's.
- **Failures in a migration,** each tested (`SidecarFormatTest`): a failed write of the marker leaves the store as it
  was, and the next save writes it; a failed write of a shard leaves its `.properties` file to read, and the next save
  migrates it; a failed delete of the old file leaves the new one read, and the shard dirty, so that the next save
  deletes the old one.
- **The whole suite under each format.** With the switch set to `xmi`, then `binary`, every test that does not
  depend on the `.properties` layout passes: the manager's tests, the regression cases and the equivalence
  properties, over the new formats. The tests of the `.properties` layout itself build their sidecars in it.
- **Not yet:** the harness's cells and the runner do not have the format as a dimension; those are the next parts of
  step 2 (the harness's, below). Neither is the version boundary crossed: a Tessera before step 2 ignores the marker and reads a migrated
  shard as empty, so the switch is for stores that only this version opens.

### Step 2, part 2, as built (2026-12-06)

The second part puts the sidecar format into the equivalence harness, as a dimension of its cells, so that the
exhaustive sequences fail each shard read and write in turn in XMI and binary as they do in `.properties`.

- **The dimension,** `EquivalenceRun.Sidecars`: `PROPERTIES_SIDECARS`, the default, which a cell's name leaves out;
  `XMI_SIDECARS`; and `BINARY_SIDECARS`. Like the bookkeeping, it is set through the switch around making each of
  a cell's managers, its other session's among them. A cell's store is marked at its first save, so every manager
  of the cell writes its format. The harness's checks of the stored state compare shards by their entries in
  `.properties` and by their bytes otherwise, which the formats' identical bytes for identical entries make sound.
- **Where it is drawn:**
    - the jqwik property draws it with the other dimensions, and `-Dequivalence.sidecars` fixes it;
    - the regression cases replay in another format with `-Dequivalence.sidecars=xmi` or `binary`;
    - the runner's `exhaustive` experiment runs `.properties` alone unless `EXHAUSTIVE_SIDECARS` names more, so that
      a tier-3 run costs what it did; another format adds `/xmi` or `/binary` to the variant;
    - `tools/exhaustive.py` has a tier for a change to the formats, `2-sidecars`: tier 2's two cells, and each again,
      the files cell in XMI and the object-store cell under EMF Transaction in binary. The workflow spreads it over
      two runners.
- **What it found so far:** nothing. Every regression case, 62, replays clean in XMI and in binary, plain and under
  EMF Transaction, and depth 1 with every write and read failed in turn runs clean in both formats.

### Step 2, part 3: the measurement (2026-12-06)

The last part of step 2 measures each format against `.properties`, as the decision on the default format needs.
The runner has the format as a dimension of its performance scenarios:

- **`--sidecars properties|xmi|binary`,** repeatable, as `--bookkeeping` is. A Tessera cell runs once in each format
  named, in one run, its forks shuffled with the others. A cell in XMI or binary has the variant `xmi_sidecars` or
  `binary_sidecars`, after any bookkeeping's, joined by `+`.
- **A prepared store for each format.** The two bookkeepings share one prepared model, as the bookkeeping is not
  stored. The format is, so it stays in the cache key, and the prepare phase runs under the format's switch: each
  format is measured at rest, not as a store migrating.
- **What a save writes.** `update-save` already counts the files and bytes a save writes, and the sidecars' share
  apart, and counts every file that is not a partition's `.xmi` as a sidecar's, so `.sxmi` and `.sbin` with them.
  `paired_cost.py` now reports those counts beside the times, and pairs a format against `.properties` with
  `--by variant --baseline ""`.

A smoke run in all three formats wrote one partition and one shard a save in each, and no other: each format is saved
at rest.

**The runs.** Two, in the cloud container, Tessera under plain access, each cell in all three formats with its forks
shuffled together; no configuration failed:

| Experiment | Cells | Forks a format | Time |
|---|--:|---|--:|
| [cold start](results/derived/2026-12-06-5b1cf7a/variant-xmi_sidecars-cost.md) | 11 | 5 | 11 min |
| [update and save](results/derived/2026-12-06-5b1cf7a-2/variant-xmi_sidecars-cost.md) | 20 | 2, of 20 iterations each | 44 min |

Each run has a report for XMI and one for binary against `.properties` (`variant-xmi_sidecars-cost.md`,
`variant-binary_sidecars-cost.md`). Pooled over the cells, the geometric mean of the ratios, with its 95% interval:

| Metric | XMI | Binary |
|---|--:|--:|
| cold start: open and first access | 1.127 (1.014–1.222) | 1.033 (0.933–1.109) |
| cold start: retained heap | 1.005 (1.004–1.009) | 1.020 (1.018–1.023) |
| update and save: the save | **2.645 (2.567–2.709)** | **1.879 (1.840–1.917)** |
| update and save: bytes written | 1.016 | 1.005 |
| update and save: sidecar bytes written (change S) | 1.139 | 1.067 |
| update and save: files written | 1.000 | 1.000 |

- **Opening costs little.** Binary's open is within noise of `.properties`, XMI's up to a fifth slower; neither's
  slope against model size differs. The heap retained is 0.5 % more in XMI and 2 % more in binary, a constant: its
  ratio falls as the model grows.
- **Writing costs little.** A save writes the same files in every format, one partition and, for a change that adds
  a loan (S), one shard; the shard is 7 to 24 % larger in XMI, 1 to 16 % in binary, a few hundred bytes to 2 KB.
- **Saving costs two to three times as long,** and that is not the writing. Adding a loan in XMI took 2.4 to 6.2
  times as long, 57 ms against 170 ms at 10⁶ objects, and 247 ms in binary; and a save that writes no sidecar at all,
  changing an attribute (A), still 1.6 to 2.4 times as long in XMI. Binary's cost grows with the model: its save's
  slope against model size is 0.59 to 0.60 for S, against 0.33 to 0.34 for `.properties`.

**Why: the save reads both indexes whole.** A flight recording of the small cell (9,989 objects, S, 300 iterations a
format) puts 35 of the 44 samples taken inside an XMI save in `Repartitioner.readSidecars`, the reconcile before the
save writing anything: a plan that re-homes or re-points reads the whole reverse index and the whole location index
(`readAll`), up to 256 shard files each, so that a failed read stops the plan with nothing changed. It is
once a session, and this experiment's every save is a session's first. A `.properties` shard reads in one
`Properties.load`; an XMI shard builds a parser first (9 of those 35 samples) and then parses, and a binary shard
decodes value by value, which is why binary's cost grows with the bytes the indexes hold. The cost is in reading
many small files in the new formats, not in writing one.

**For the default format,** then: XMI and binary cost nothing that matters at rest or written, and a session's first
whole-index read two to three times as much as `.properties`: at 10⁶ objects, about 115 ms more a session in XMI and
180 to 190 ms more in binary. Three things could narrow that before the decision: EMF's parser pool for XMI
(`XMLResource.OPTION_USE_PARSER_POOL`), which takes the parser's setup off each shard, tried below; reading only the
shards a plan's re-homes need, rather than both indexes whole; and fewer, larger shards in the stored formats. The
read mix, which the plan names too, has not been run: it is two hours or more, and its sessions are long, where the
whole-index read is paid once. The decision on the default format and the version boundary is left with these
numbers.

**The parser pool.** XMI shards are now read with parsers from one `XMLParserPoolImpl`, shared by every manager in the
JVM (346fb2d). Update and save, run again in `.properties` and XMI, 20 cells, 2 forks each, 25 minutes:
[`2026-12-06-346fb2d`](results/derived/2026-12-06-346fb2d/variant-xmi_sidecars-cost.md). Binary is untouched by the
pool, and not run again. XMI against `.properties`, the geometric mean of the cells' ratios, before the pool and with
it:

| Save time | Before | With the pool |
|---|--:|--:|
| all 20 cells | 2.645 (2.567–2.709) | **1.993 (1.926–2.054)** |
| adding a loan (S), 10 cells | 3.47 | 2.31 |
| changing an attribute (A), 10 cells | 2.01 | 1.72 |
| XMI's extra time a save, S, median of the cells | 44 ms | 22 ms |

The pool halves what XMI adds where shards are small, and does least where they are large: at 10⁴ to 3·10⁴ objects,
adding a loan in XMI went from 42 to 52 ms to 20 to 27 ms, against 8 to 13 ms in `.properties`; at 10⁶ objects,
from 170 and 178 ms to 162 and 147 ms, against 58 and 65 ms. What is left is the parse itself, which grows with what
the indexes hold, and what each of up to 512 files still costs to open and read. Each run pairs its cells within
itself; the two runs' `.properties` times agree to within about 3 ms, so the before and after compare. The two
levers left, reading fewer shards and fewer, larger shards, act on what the pool does not.

**The read mix.** `.properties` against XMI with the parser pool, every read-mix cell, 1 fork of 20 iterations
each, 63 minutes: [`2026-12-06-3af339a`](results/derived/2026-12-06-3af339a/variant-xmi_sidecars-cost.md).
Pooled over the 38 cells, the interval resampling the cells, as each has one fork:

| Metric | XMI against `.properties` |
|---|--:|
| the mix's time | 1.070 (1.027–1.117) |
| an operation's 95th percentile | 1.086 (1.026–1.149) |
| retained heap | 0.999 (0.998–1.000) |

A long session pays the whole-index read once, so the save's factor of two does not show: the mix costs XMI 7 %
more, and holds the same heap. A cell's ratio, from one fork, runs from 0.80 to 1.48, and the slopes against model
size, from one fork too, differ by 0.12 at most, either way. By working set, the geometric mean is 1.05 at W = 1, 1.01 at W = 8, 1.15 at W = 64 and 1.07 at
W = 256: most where the working set is the budget, 64, and partitions leave memory and are read again. That is not
profiled; a partition read again looks up its catalog entry, and a shard first read in a session costs more in XMI.

**The decision (2026-12-06).** XMI is the stored format from 2.0, and binary is dropped: it saved no time, grew
slower than XMI with the model, and cannot be read. The migration from 1.x is one way, and not weighed further.
Tier 2 of the exhaustive sequences, and CI's, run with XMI sidecars. Recorded in
[ADR 0017](../adr/0017-sidecars-as-sharded-emf-resources.md).

### Step 3, as built (2026-12-07)

**What the sidecars hold, first.** Step 3 was to bound the sidecars' memory if it turned out to matter, so it was
measured before anything was built, on `main` at 0a9ef99, at 10⁶ objects, with the EMF bookkeeping and XMI sidecars:

- **A read-mostly session holds little.** The heap breakdown
  ([`2026-12-07-0a9ef99`](results/raw/2026-12-07-0a9ef99/summary.csv)), after its reads and an eviction, puts
  54 KB in the shards and 1.1 to 1.3 MB in the sets of object IDs the location index keeps for the partitions it
  has read, against 15 to 130 MB resident and 2 to 10 MB of metadata, most of it the partition records.
- **A re-home keeps both indexes whole.** A probe that adds a loan and saves, as update and save's change S does,
  then forces a full collection, found the reverse index's 256 shards holding 3.9 MB and the location index's
  10.6 MB, for the rest of the session.
- **A missed location lookup keeps a map of every object.** When a reference is not where its proxy names and not
  in a loaded partition, the location index builds a map from every object to its partition, and keeps it:
  92.7 MB at 10⁶ objects, 93 bytes an object. The reverse index's map from targets to referrers is the same kind of
  thing, built by a re-home that asks for referrers.

**The budget.** `DefaultPartitionManager.setSidecarMemoryBudget(bytes)`, 16 MiB by default, or the internal switch
`-Dtessera.sidecarMemoryBudget`, as the tests use. `SidecarBudget.trim` runs as the outermost operation closes,
after the eviction pass and its save:

- if what the three sidecars and the two derived maps hold is over the budget, by estimate, it drops the derived
  maps, which each index builds again from its shards when next asked;
- if still over, it drops shards, the least recently used first across all three sidecars, on a clock their shared
  `SidecarStore` keeps;
- it drops only a shard that is a copy of the store's: none with a change of this session's waiting, nor one whose
  last write failed. Read again, a shard has any other session's writes since, where before a session kept its
  first read for good;
- never while a plan is applied (`Repartitioner.applying`): a plan reads the entries it needs before it changes
  anything, and an operation can open and close inside one, as a load in a release does.

The estimate is about 220 bytes an entry and its strings' characters, 96 bytes an object in the location map, and
200 a target in the referrers map, each worked out from the heap measured above.

**With and without the bound.** The probe again, at 10⁶ objects, the root hub, the heap the sidecars hold after a
full collection, with the estimate in brackets:

| Budget | After the re-homing save | Then after a missed location lookup |
|---|--:|--:|
| none (`Long.MAX_VALUE`) | 14.2 MB (15.8 MB) | 106.8 MB (111.8 MB) |
| 16 MiB, the default | 14.2 MB (15.8 MB) | **14.2 MB** (15.8 MB) |
| 0 | 0 | 0 |

The estimate runs 5 to 12 % over what is held. Within the default, a model of 10⁶ objects keeps both indexes, so
its next re-home reads nothing again; the object map, which would have taken the session to 107 MB, goes as the
operation closes, and the next missed lookup builds it again, reading every location shard not held. At a budget
of 0 every shard goes, and the next re-home reads each index again, 75 to 110 ms at 10⁶ objects.

**Tests.** `SidecarBudgetTest`: within the budget nothing goes; over it the derived maps first, then the least
recently used shards; a shard with a change of the session's stays whatever the budget, and goes once saved; a
shard read again has another session's write; the manager trims as the outermost operation closes and not an
inner one. Both suites pass at the default and at a budget of 0, where every operation drops all it can: 700 tests
plain and 739 under EMF Transaction, with none failing.
