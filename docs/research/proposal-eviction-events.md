<!-- SPDX-License-Identifier: EPL-2.0 -->
# Proposal: eviction events, and a test application for EMF applications

**Status:** proposed, 2026-12-17. Steps 1, 2, 3, 5 and 6 of the plan are done, and step 4 is drafted (§7, §9).

Tessera's eviction has been opt-in throughout 2.x. Lazy loading keeps opening a model cheap, and Tessera always does
it. Eviction limits how many partitions stay in memory as an application keeps using the model, and only an
application that installs an eviction manager gets it. That is an EMF compatibility decision more than a memory
setting:

| | Without eviction | With eviction |
|---|---|---|
| Partition loading | Lazy | Lazy |
| Partitions in memory | Grow with what is touched | Kept to a budget |
| Java object identity | Kept while loaded | Changes when a partition is reloaded |
| Adapters on model objects | Stay attached | Lost when the partition is evicted |
| References the application holds | Stay live | Can become stale |
| Saving | When the application saves | Also at the end of an operation, under a dirty policy that saves |
| Conflicts | Found at the application's saves | Can also be found then |
| Memory | The application's job | Shared by Tessera and the application |

An application that turns eviction on cannot tell, today, when any of the right-hand column happens to it. This
proposal compares ways to let it react ([§3](#3-options-for-eviction-events)), and ways to build a test application
that finds out what an EMF application has to change to use Tessera, starting with what EMF's generated editor does
([§5](#5-options-for-a-test-application)). It recommends building the test first ([§7](#7-plan)): what breaks in it
should decide the events' API.

## 1. What an eviction does to an application

`PartitionResource.doUnload`, for each partition evicted:

- **Every object in the partition becomes a dead copy.** EMF's unload turns each into a proxy whose URI names it,
  and clears its adapters. With the default `StaleWritePolicy.REJECT`, Tessera adds `StaleWriteGuard`, so writing
  to a dead copy throws `StaleObjectException`; reading it reads the old values.
- **The partition's root is replaced in its container by a new stub,** a proxy of the same class. A reference the
  application holds to the old root, or to anything under it, is a reference to a dead copy.
- **Its objects let go of their containers,** so a dead copy the application still holds keeps only its own
  subtree in memory, not the model.
- **The unload is not recorded.** It runs outside any EMF Transaction's notification recording
  (`manager.unrecorded`), so that a long read transaction does not keep the evicted tree alive. The objects' own
  adapters see no notification.

A later access reloads the partition: new objects, with no adapters but those EMF and Tessera attach. The
`Partition` stays the same object across the two; its state goes from `LOADED` to `EVICTED` and back.

**One thing makes repair possible:** a dead copy is a proxy with its URI, so `EcoreUtil.resolve(dead, resourceSet)`
loads the partition and returns its replacement, or the dead copy again if the object is gone.

## 2. What an application has today

- **To prevent an eviction:** the budget; `pin`/`unpin` and `hold`/`release` (`EvictionMarks`); and operation
  scopes, inside which a partition the operation touched is not evicted.
- **To see evictions afterwards:** `PartitioningStatistics` counts them.
- **To be told:** probably the resource-level notification. `ResourceImpl.unload` sends
  `Resource.RESOURCE__IS_LOADED` to the resource's own adapters after `doUnload`, and Tessera does not stop it,
  because only `doUnload` runs unrecorded. If so, an adapter on each `PartitionResource` (added through an adapter
  on the resource set, as partitions are created) already sees each eviction and reload. **This is not checked or
  documented**, and checking it is the first step of the plan.

## 3. Options for eviction events

| Option | What the application gets | Considerations |
|---|---|---|
| **1. Resource-level EMF notifications,** checked, tested and documented | Notice of each eviction and reload, through EMF's own API: code that already listens to resources keeps working | Costs nothing new. One notification per partition, not per pass. An application must manage an adapter per resource, and gets no batching and no way to say which partitions it needs. Object-level notifications must stay off (§1). |
| **2. A lifecycle listener** on the manager: `evicted(partitions)`, `reloaded(partition)` | Notice, batched per eviction pass, in Tessera's terms | **When:** at a safe point (the end of an eviction pass or an operation), never during an unload. **Restrictions:** a listener may read the model but not write it; under EMF Transaction it runs inside the transaction. Eviction is suspended while listeners run (`DefaultEvictionManager.Suspension`), so a listener that loads partitions does not set off another pass. **Cost:** nothing with no listener registered. |
| **3. An eviction advisor:** a predicate, "is this partition in use?", that eviction consults | A say in *which* partitions go: an editor keeps the ones on screen | Advisory, not a veto: partitions in use are evicted last, and evicted if the budget cannot be kept otherwise, so the budget still holds. A softer `hold` that needs no release. Called once a pass for each candidate, so it must be cheap. |
| **4. `current(EObject)`:** resolve a possibly dead copy to its live replacement | A way to repair a reference | Cheap to build on the proxy URI (§1). Puts the work on every caller, so it helps but does not suffice. Returns `null` for an object deleted since. May load a partition. |
| **5. Adapter re-attachment:** adapter factories registered once, re-applied on reload | Adapters that survive an eviction | Only for adapters that can be made again from the model. EMF.Edit's item providers are already made on demand, so they need it least. Adapters that hold state, an undo history's say, still need option 2. |

**Considerations that apply to all of them:**

- **Threads.** Eviction runs on the thread whose access set it off. Events would be delivered there, inside the
  manager's call; an application with a UI thread must hand them over itself.
- **EMF Transaction.** An eviction at the end of a command happens inside its transaction. Events delivered then can
  read but not write, as a pre-commit listener can; delivering them after the commit instead is an option, at the cost
  of a gap in which the application holds dead copies unaware.
- **Saving.** An eviction of a changed partition saves it first under a dirty policy that saves (ADR 0011). That save
  can fail or lose a conflict; the event must say whether the partition was saved, kept, or failed.
- **Undo.** An undo history that holds dead copies is the hardest case. Under EMF Transaction, Tessera already holds
  partitions for the history, with a limit (option c, the undo work); a plain `BasicCommandStack` gets nothing.
- **Compatibility.** Additions only: no existing API changes, and an application that registers nothing sees no
  difference.

## 4. Recommendation for eviction events

1. **Option 1 first:** check that resource-level notifications reach an adapter on a partition resource, on eviction
   and on reload, under plain access and under EMF Transaction. If they do, document it and test it. It costs nothing
   and works with code written for EMF.
2. **Then options 2, 3 and 4 together, shaped by the test application.** A sketch, to be revised by what §6 finds:

```java
public interface PartitionLifecycleListener {
    /** Partitions this pass evicted: each saved first, kept changed, or failed to save. */
    default void evicted(List<EvictionEvent> events) { }
    /** A partition loaded again after an eviction: its objects are new. */
    default void reloaded(Partition partition) { }
}

public interface EvictionAdvisor {
    /** Whether the application is using the partition now; partitions in use are evicted last. */
    boolean inUse(Partition partition);
}

// PartitionManager
void addLifecycleListener(PartitionLifecycleListener listener);
void removeLifecycleListener(PartitionLifecycleListener listener);
EObject current(EObject object); // the live object, loading its partition if need be; null if it is gone

// EvictionManager
void setAdvisor(EvictionAdvisor advisor);
```

3. **Option 5 only if the test shows a need** that options 1 to 4 do not meet.

## 5. Options for a test application

EMF's generated editor is a good first target, because it leans on exactly what an eviction changes:

- **Its tree viewer holds model objects,** and asks their item providers, which are adapters, for children, labels
  and icons.
- **Its properties view** holds the selected object, and changes it through commands.
- **Its command stack holds objects,** for undo and redo.
- **`DeleteCommand` finds what refers to an object with a cross-referencer** over the resource set, so it sees only
  loaded partitions: a reference from an evicted one is left dangling.
- **Copy, paste and Validate walk whole subtrees,** loading every partition under them.
- **Its `doSave` calls `save` on each resource itself,** past Tessera's journal, conditional writes and sidecars: it
  must go through `manager.save()` instead.
- **Its "Control" action** puts a subtree in a resource of its own, EMF's own fragmentation, which overlaps with what
  Tessera's strategy decides.

| Option | Pros | Cons |
|---|---|---|
| **A. The full generated editor** (model, edit and editor code) for `samples/project-tracker`, driven by hand or by SWTBot | The most realistic, and doubles as a demo | Needs an Eclipse build (PDE or Tycho), a display in CI (Xvfb), and UI tests, which are slow and flaky; slow to find the cause of a failure |
| **B. A headless EMF.Edit harness:** the *generated edit code* driven from JUnit: `AdapterFactoryEditingDomain`, item providers, `AdapterFactoryContentProvider` and label provider, property descriptors, and EMF.Edit's commands | Most of what matters here lives in EMF.Edit, which needs no SWT. Fast, runs in CI, and needs only `org.eclipse.emf.edit` from Maven Central | Misses what lives in SWT and the editor's own code: viewer caches, selection, the editor's save. Those have to be copied into the harness as scripted steps. |
| **C. Editor scenarios in the equivalence harness:** EMF.Edit commands as operations, run on a whole model and a partitioned one and compared | Finds and shrinks failures to a minimal sequence, as the harness has done for 60-odd findings; covers both access modes, hub policies and budgets | Needs B first: its operations are B's scripted steps |
| **D. Other kinds of EMF application:** Sirius or GMF diagrams, Xtext, EMF Compare, OCL | Each relies on something else: notation models, index-based lookup, whole-model comparison | Each is a project of its own; better chosen once B shows which adaptations are common |

## 6. Recommendation for the test application

**Build B, so that it becomes C.** In detail:

1. **Generate the edit code for `samples/project-tracker`.** Its `.genmodel` generates the model code only; give it an
   edit directory, and generate with EMF's generator, or with ModelForge if it supports the edit layer (to check).
   The edit code depends on `org.eclipse.emf.edit`, a plain Java jar; it stays in the sample and the tests, never in
   Tessera's own dependencies.
2. **Script what a user does in the editor,** as EMF.Edit calls:
    - open the model, expand the tree, read labels and icons;
    - select an object and read and set its properties;
    - create, set, add, move, remove and delete through commands, then undo and redo them;
    - copy and paste, and drag and drop;
    - validate, and save.

   Each step also records what a user would see: the tree's text, the labels, property values, diagnostics, whether
   undo and save are enabled.
3. **Run each script in several cells:** without eviction, with a small budget and with a budget of one partition,
   under plain access and under EMF Transaction, with and without the editor's adaptations.
4. **Judge each run against the same script on a model in one resource,** with no Tessera: the final model, by the
   harness's comparison, and the recorded views, step by step.
5. **Record each difference as a finding:** a fix in Tessera, a gap the events of §4 should fill, or an adaptation an
   application has to make. The adaptations become a guide, "Adopting Tessera in an EMF.Edit application".

**Then C:** the scripted steps become operations of the equivalence harness, so random sequences of them, with faults,
are checked the same way.

**A afterwards,** as a demo and a short SWTBot smoke test, once B has found most of what breaks.

## 7. Plan

The test comes before the events' API, so that the API answers what the test finds rather than what this proposal
guesses. Each step has its own done-criterion.

1. **Check resource-level notifications** (option 1). Done when a test shows an adapter on a partition resource
   seeing each eviction and reload, under both access modes, and the partitions reference says so; or shows they do
   not arrive, and says why. *Done, 2026-12-17:* they arrive, for every eviction and reload and nothing else, under
   plain access and in EMF Transaction read transactions (`EvictionNotificationTest`,
   `TransactionEvictionNotificationTest`), and the partitions reference says so.
2. **The edit code and the harness** (B). Done when every scripted step runs in every cell of §6.3, and each
   difference from the one-resource run is recorded as a finding, with a minimal script.
3. **Eviction events** (options 2 to 4, revised by step 2's findings). An ADR, then the code, then the harness run
   again with the editor's adaptations using the events. Done when no finding of step 2 that the events address is
   left open.
4. **The adoption guide,** from steps 2 and 3.
5. **Scenarios in the equivalence harness** (C).
6. **Optional: the full editor** (A), as a demo with a smoke test.

## 8. Open questions

- **Do resource-level notifications arrive under EMF Transaction,** and inside or after the transaction?
- **Where does the edit code come from:** EMF's generator in the build, ModelForge, or checked in?
- **Should a plain `BasicCommandStack` get what EMF Transaction gets:** partitions held for the undo history, up to a
  limit?
- **What should `DeleteCommand` do about references from evicted partitions?** Tessera's reverse-reference index knows
  them; an editing domain could be given a cross-referencer that asks it.
- **Is the advisor needed,** or do holds, released when a view closes, do the job?
- **How much should an event carry?** A list of dead roots is cheap; a map from every dead copy to its replacement is
  not, and `current` makes it unnecessary.

## 9. Findings from step 2

**The harness, first slice (2026-12-17).** The edit code for `samples/project-tracker` is generated by ModelForge
(the sample's `codegen` profile) into `com.example.tracker.provider`, with its `plugin.properties` and icons in
`src/main/resources`. `EditorHarnessTest` runs one script, `EditorScript`, as the generated editor would call
EMF.Edit: an `AdapterFactoryEditingDomain` with a `BasicCommandStack` and the generated item providers. Its steps:

1. expand the tree;
2. select a task, browse the other projects, and read the selection's properties again;
3. set its title through the command stack, and the same write made directly;
4. create a task, undo and redo twice;
5. delete a task another project's task depends on;
6. copy a task and paste it into another project;
7. create a project, which a save makes a new partition;
8. validate, then save, as the editor's `doSave` saves (every resource on its own) and as `manager.save()` saves;
9. open the stored model afresh and read all of it, and inspect the store (`StoreInspection`).

It runs on a model in one resource, the reference, and under Tessera with no eviction, a budget of three partitions
and a budget of two (the root and one project), each with both saves. Every step is compared with the reference.

**What matched, in every cell:** the tree and its labels, creating, undoing and redoing, deleting a task another
partition refers to (the reference is gone after the save in every cell), copy and paste, a new project becoming a
partition, validation, and the stored model with either save. The editor's own `doSave`, past `manager.save()`, left
a store the inspection finds consistent. With no eviction, every step matched.

**E1. An edit to an evicted selection is lost without a sign.** Under either budget, browsing other projects evicts
the selected task's partition, and the editor still holds the task: a dead copy. Setting its title through the command
stack is executable and runs; Tessera throws `StaleObjectException`, as it should, but `BasicCommandStack.execute`
catches it and only logs it. The model is unchanged, the command is not on the undo stack, nothing reaches the user,
and the stored model lacks the edit. The same write made directly throws, as Tessera means it to.

**E2. The properties of an evicted selection are read from the dead copy.** They show the values the task had when
its partition was evicted, from a proxy, with no sign that they may be out of date. In this script they are not, as
nothing else changed them.

**What they ask of the plan.** Both come from the editor holding an object across an eviction. The options of §3 meet
them: an advisor (option 3) keeps the selection's partition loaded; `current` (option 4) lets the editor re-resolve
its selection before it builds a command; a lifecycle listener (option 2) lets it refresh its selection and views
when a partition goes. For E1 an application can also, today, hold the partitions of what it shows
(`manager.hold`), or give its command stack a `handleError` that reports the failure. These go into the adoption
guide (step 4).

**Step 3 (2026-12-17).** [ADR 0019](../adr/0019-events-when-partitions-leave-and-return.md) adds a lifecycle
listener, an eviction advisor and `current`, as §4 sketched, in 2.4.0. `EditorAdaptationTest` reproduces E1 and E2
with EMF.Edit's reflective item providers over the library test model, and closes both with each of the three. The
advisor yields when a pass has nothing else to evict, so it needs headroom in the budget. The sample's harness can use
them once 2.4.0 is on Maven Central, as its build against Central needs; until then they are tested in the framework.

**Step 5 (2026-12-17).** The equivalence harness has two editor operations, drawn only by runs made
`withEditor()`, so existing seeds draw the same sequences:

- `SELECT` keeps a book as an editor's selection. A `REOPEN` clears it.
- `SET_SELECTED` sets the selected book's title with an EMF.Edit `SetCommand` on a `BasicCommandStack` whose
  `handleError` rethrows, after re-resolving the selection with `current`.

`EditorEquivalenceTest` runs them in eight cells (hubs `ROOT` and `SHARDED`, budgets 4 and 64, each storage) under
plain access, comparing the stored model with the same operations on a model in one resource. It found two things:

1. **A bug in `current`, fixed in 2.4.0.** It resolved a dead copy through the partition its proxy names. When a merge
   or split had since moved the object, and a save deleted that partition's file, it threw a failed read instead of
   finding the object; when the partition had been removed, it threw instead of returning `null`. It now follows the
   object to where it is now, as proxy resolution does, and returns `null` only when that partition is deleted or no
   longer stored. `EvictionEventsTest` has a case for each.
2. **A harness rule.** An injected read failure can interrupt a `SELECT`, since selecting loads the book's partition.
   An editor's user would select again, so the harness retries it once.

With both, 192 sequences (24 a cell) ran with no divergence. The EMF Transaction cells are not run yet: the harness's
editing domain is a plain one, and a transactional one needs its own command stack.

**Step 6 (2026-12-17).** The sample has a demo editor, `com.example.tracker.editor.TrackerEditor`, on SWT and JFace
over the generated item providers, with Tessera under an eviction budget and the adaptations of the guide. It is not
the editor EMF generates: EMF.Edit UI, which connects item providers to the workbench's viewers, is published only to
Eclipse's p2 update sites, not to Maven Central, which the sample builds from. Generating and building that editor
needs a Tycho build against p2. `EditorSmokeTest` drives the demo through its widgets under a virtual display, and CI
runs it under `xvfb-run`. It found three things the harness without a UI could not:

1. **A viewer cannot find a live object by a dead copy.** JFace finds elements by Java identity; after an eviction the
   tree holds dead copies, so selecting or revealing the live object did nothing, and every case failed. An element
   comparer that compares by object ID fixes it; the guide now says so.
2. **The advisor needs two partitions of headroom, not one.** With the selection's project in use and the user
   expanding the others in turn, the selection's project went under a budget of three and stayed under four: a pass
   also spares the partitions loaded just before the one it makes room for.
3. **A tree that shows a containment across partitions loads all of it.** To label a portfolio's projects, the item
   providers resolve each one: opening a portfolio of eight projects unloaded 22 partitions before the user did
   anything. Labels stay right, since dead copies keep their values; the guide describes the ways to avoid the loads.

**Not yet run (step 2).** The EMF Transaction cells: the sample depends on the released jar, which does not include
Tessera's EMF Transaction access strategy (it is built only under the framework's `emf-transaction` profile). They
need either that strategy in the jar, or the harness run from the framework's own EMF Transaction tests.
