<!-- SPDX-License-Identifier: EPL-2.0 -->
# Proposal: an EMF-generated editor that works with Tessera

**Status:** proposed, 2026-12-17. Steps 1 to 3 of the plan are done: the bundle manifest, undo across an eviction,
and `TesseraEditorSupport` with the store descriptor. The template overrides and the guide's section are not built
yet.

EMF generates an editor for a model from its genmodel: a tree, a properties view, an outline, undo and redo, copy
and paste, validation and save. Most EMF applications start from that editor. The
[EMF.Edit adoption guide](../emf-edit-guide.md) lists what such an application changes to use Tessera, and from 2.5.0
Tessera has helpers for most of it (`TesseraEditingDomain`, `ReportingCommandStack`, `ShownPartitions`,
`EvictionRefresher`, `ObjectIdComparer`). This proposal is for the step after: a generated editor that uses them
without hand edits, so a project regenerates its editor to adopt Tessera.

It rests on what steps 2 to 6 of the [eviction-events plan](proposal-eviction-events.md) found, with EMF.Edit
headless and with a small SWT editor in the sample. The generated editor itself has not been built or run against
Tessera yet: that needs a build against Eclipse's p2 update sites (§6).

## 1. What the generated editor does today, and what breaks

The editor class EMF generates (from `Editor.javajet`) does these things in ways that a partitioned, evicting model
breaks:

| Where | What it does | Under Tessera |
|---|---|---|
| `createModel` | Loads the editor's input file as one resource | A Tessera store is a directory of partitions, sidecars and a journal; there is no one file to load |
| `createPages` | Gives each viewer the `ResourceSet` as input | Every partition resource, and the sidecar resources, show as top-level nodes |
| `initializeEditingDomain` | An `AdapterFactoryEditingDomain` with a `BasicCommandStack` | A command built on a dead copy fails, and `BasicCommandStack` only logs it: the edit is lost without a sign (finding E1) |
| `doSave` | Saves each resource that changed, in turn | Bypasses Tessera's save: no journal, no conflict check, sidecars not written |
| `resourceChangeListener`, `handleChangedResources` | Offers to reload each resource that changed on disk | Fires for every partition, journal and sidecar file Tessera's own save writes; reloading partition resources one by one leaves Tessera's bookkeeping out of step |
| The six viewers and the outline | Find elements by Java identity | After an eviction they hold dead copies and cannot select, reveal or update the live objects |
| The properties page | Reads the selection | Reads a dead copy's old values (finding E2) |
| Validate (`EditorActionBarContributor`) | `Diagnostician` over each resource | Reports containment proxies as unresolved; under a budget, loading one target can evict the one before |
| Problem markers (`resourceToDiagnosticMap`) | Kept per resource | Cleared when a partition's resource is unloaded |
| `ModelWizard` | Creates one XMI file | Creates no store |
| Undo and redo | `BasicCommandStack` | See §3: an undo after the command's objects were evicted throws |
| `dispose` | Unloads the resources | Leaves the manager, and any lease it holds, open |

Without an eviction budget, the rows on opening, viewer input, saving, changes on disk, validation, the wizard and
closing still apply; the step 2 harness found the others unchanged.

## 2. What the editor should do instead

| Where | Change |
|---|---|
| Opening | Open a **store descriptor**: a small file (`model.tessera`) that names the store's directory and its root partition, as properties. `createModel` builds a `DefaultPartitionManager` over the directory, with the strategy read from the model's fragmenting annotations (`PartitioningAnnotations`, already in core), registers the generated package, installs an eviction manager if the descriptor gives a budget, and calls `attachModel`. An `.xmi` input opens as today, with no Tessera. |
| Viewer input | The model's root, not the resource set. |
| Editing domain | `TesseraEditingDomain`, with a `ReportingCommandStack` that shows a failed command in the status line and an error dialog. |
| Saving | `manager.save()`, then `saveIsDone()`. A conflict with another session is shown, with a choice to refresh. Save As writes the model to one XMI file, or copies the store. |
| Changes on disk | Ignore the store's own writes. For a change made by another process, offer to refresh through the manager (`refresh` of the affected partitions), not to reload resources. |
| Viewers | `setComparer(new ObjectIdComparer())` on each, and on the outline. |
| What is shown | A `ShownPartitions` advisor, fed from the selection and from tree expansion and collapse. |
| After evictions | An `EvictionRefresher` on `display::asyncExec` that refreshes the visible viewers and the properties page. |
| Validate | Tessera's validation, which resolves as it walks, with eviction suspended for the pass. |
| Problem markers | Kept per object URI, so a partition's eviction does not clear them. |
| New model | The wizard creates a store and its descriptor. |
| Closing | Close the manager. |

## 3. Undo and redo across an eviction

`TesseraEditingDomain` replaces dead copies when a command is **created**. A command holds the objects it was
created with, and a command undone after their partition was evicted acts on dead copies. A check on 2.5.0's code:

1. set a branch's name with `SetCommand` through `TesseraEditingDomain`, and save;
2. read two other branches under a budget of two, which evicts the first;
3. undo.

The undo threw `StaleObjectException`, which `ReportingCommandStack` reported; the stack still offered undo, and the
stored name stayed the new one. With a plain `BasicCommandStack` the failure is only logged, and the user believes
the edit was undone. This is not specific to the generated editor: any EMF.Edit application under an eviction budget
has it. The options:

| Option | How | Considerations |
|---|---|---|
| **U1. Hold what the history references** | A command stack listener holds the partitions of each undoable command's affected objects (`manager.hold`), and releases them as the history moves past the command (a limit, a flush, a save point) | Simple, and every command type works unchanged. Memory grows with the history's reach, not the budget: a long history over many partitions defeats eviction. Needs a history limit, as Tessera's EMF Transaction undo already has. |
| **U2. Re-resolve at undo** | Commands keep object IDs, not objects, and resolve them with `current` when undone or redone | Bounded memory. Needs every command type re-resolvable: EMF.Edit's commands keep objects in many fields (`SetCommand`'s owner and old value, `AddCommand`'s collection, `DeleteCommand`'s nested commands); wrapping them all is large and fragile. |
| **U3. Drop the history on eviction** | When an evicted partition holds an object a command references, flush the history | Never wrong, but the user loses undo after browsing. |
| **U4. Hold with a limit, and drop past it** | U1 with a cap: when holding would pass the budget, the oldest commands that need an evicted partition are dropped from the history, and the user is told | Bounded memory, undo kept for recent work, a clear rule. |

**Recommendation: U4.** It keeps memory within a set bound, keeps undo for the recent edits users expect to undo,
and needs no change to EMF.Edit's commands. It goes in `…partitioning.edit` as a command stack (`HoldingCommandStack`,
say) that the generated editor uses, and that any EMF.Edit application can.

## 4. How to ship it

| Option | What a project does | Considerations |
|---|---|---|
| **A. Hand edits, in a recipe** | Applies a documented diff to its generated editor | Nothing to build. Lost at the next regeneration, unless kept with `@generated NOT`; each project repeats it. |
| **B. A support class and small template overrides** | Sets `dynamicTemplates="true"` and a `templateDirectory` in its genmodel, pointing at Tessera's templates, and regenerates | The templates call a `TesseraEditorSupport` class at a few points; the logic lives in Java, tested in Tessera's build. The overrides must follow EMF's templates as they change. ModelForge, which this project generates code with, compiles a genmodel's dynamic templates itself, its
`templateDirectory` first (`ignoreDynamicTemplates` defaults to false). |
| **C. A generator adapter** | Registers a Tessera generator adapter factory (ModelForge's `generatorAdapterFactories`), which emits a Tessera editor in place of the default | No templates to copy. Ties the project to a generator extension, and is the most work. |

**Recommendation: B.** `TesseraEditorSupport`, in `…partitioning.edit`, holds what each row of §2 needs: open a
descriptor, build the editing domain and command stack, set up a viewer, save, handle changes on disk, validate,
close. The template overrides become a few lines at each of §2's points. The same class serves a project that keeps
hand-written changes instead (A).

## 5. Packaging for Eclipse

Tessera's jar is already an OSGi bundle (bnd writes its manifest), so an editor plug-in can depend on it. The 2.5.0
helpers need two changes to that manifest first, found while writing this proposal:

- `…partitioning.edit`, `…partitioning.jface` and `…partitioning.testkit` must be **exported**; the manifest lists its
  exports, and these are not on it.
- bnd computes imports from the bytecode, so EMF.Edit and JFace became **required** imports. They must be
  `resolution:=optional`, or Tessera's bundle will not resolve where they are not installed.

Both are fixed on the 2.5.0 branch: the three packages are exported, the EMF.Edit and JFace packages are imported with
`resolution:=optional`, and `BundleManifestTest` reads the manifest bnd writes and checks both.

## 6. How to test it

The generated editor needs the Eclipse workbench, and EMF.Edit UI, which are published only to Eclipse's p2 update
sites, not to Maven Central. So it needs its own build, beside the sample's:

1. **A Tycho build** (`samples/project-tracker-editor`) that generates the tracker's editor with the overrides and
   builds it as plug-ins against a p2 target platform.
2. **An SWTBot test under Xvfb**, as the demo editor's smoke test: open a store with a budget, expand and browse,
   rename the selection, undo, save, reopen, and check the stored model; and the same with an `.xmi` input.
3. **CI:** a separate job, so the main build stays on Maven Central. Its runner must reach `download.eclipse.org`.

The eviction test kit can check `TesseraEditorSupport` headless, as with the other helpers; the Tycho build checks
that the generated code compiles and that the workbench pieces work.

## 7. Plan

1. **The manifest fix** (§5), on the 2.5.0 branch. Done: the bundle exports the three packages and imports EMF.Edit
   and JFace optionally, and `BundleManifestTest` checks it.
2. **Undo across an eviction** (§3, U4): `HoldingCommandStack`, with a test of the case above and of the limit. Done:
   `HoldingCommandStackTest` undoes and redoes a rename after its branch's partition would have been evicted, and
   the stored model follows; past the limit, the oldest edit is dropped, its partition released, and the
   application told.
3. **`TesseraEditorSupport`**, with the store descriptor, tested headless. Done: `TesseraEditorSupportTest` creates
   a store and its descriptor from a model, partitioned along the package's annotations; opens it, edits, saves and
   finds the edit stored; undoes an edit after an eviction under the descriptor's budget; recognises the store's own
   files; validates; and closes.
4. **The template overrides**, and the Tycho build with its UI test. Done: `templates/emf-editor` overrides
   `Editor.javajet` and `manifest.mfjet`; `samples/project-tracker-editor` generates the tracker's plug-ins with them
   (ModelForge), builds them with Tycho against Eclipse 2026-09, and runs `TrackerEditorTest` in a workbench under
   Xvfb: a `.tessera` store under a budget of 3 opens in the generated editor, an edit is saved, an edit is undone
   after browsing evicted its partition, and the stored model has the one and not the other. A CI job of its own
   runs it, after checking that the checked-in code is what the templates make. The test is a plain JUnit test on
   the UI thread rather than SWTBot: it drives the editor's API, which was enough to find the bug below. The `.xmi`
   input case is not tested yet.

   **What it found:** under a budget smaller than the number of partitions a tree shows, the editor livelocked.
   Reloading a partition resolves its objects; EMF.Edit's content provider refreshes the tree for each resolve; the
   refresh loads the other partitions, evicting the ones just loaded, and so on. The templates' content providers
   now ignore resolve notifications for a store, and `EvictionRefresher` no longer schedules a refresh for evictions
   its own refresh causes (with a test). This is the lazy-tree-content question of §8 showing up as a hang rather
   than a cost.
5. **The guide:** a section on the generated editor, and the recipe for projects that keep hand edits. Done: the
   [EMF.Edit guide](../emf-edit-guide.md) says how to generate an editor with the templates, what it does at each
   point where EMF's differs, and how a project with hand edits makes the same changes; it describes the resolve
   livelock and the content provider that avoids it, adds it to the checklist, and narrows what is not covered yet.

## 8. Open questions

- **The descriptor's format and name.** A properties file is the least to read and write; a project may prefer the
  store's directory itself as the editor input, with the root partition found from the store.
- **Lazy tree content.** The generated item providers resolve every child to label it, so showing a node whose
  children are each a partition loads them all. Avoiding that needs placeholders until a node is expanded, or labels
  kept outside the partitions (a per-partition summary in core). Not in this proposal's first steps.
- **EMF Transaction.** A transactional editing domain has its own command stack and undo history, and Tessera's
  EMF Transaction support already holds what undo needs, with a limit. Whether the generated editor should offer it
  as an option is open.
- **Which EMF versions the overrides follow.** Template overrides copy EMF's templates; they must be checked against
  each EMF release the project supports.
