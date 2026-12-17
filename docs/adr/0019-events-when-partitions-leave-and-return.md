# 0019 — Events when partitions leave memory and return

**Status:** Accepted (2026-12-17), for 2.4.0 · **Spec:** §7.3 · **Proposal:**
[eviction events](../research/proposal-eviction-events.md)

## Context

With an eviction manager installed, Tessera unloads partitions to keep a budget. An evicted partition's objects become
dead copies: proxies that keep their URI and the values they had, whose adapters are cleared, and which throw
`StaleObjectException` when written. An application that keeps an object across an eviction holds a dead copy and is
not told.

The proposal's step 1 found that EMF's own `Resource.RESOURCE__IS_LOADED` notification reaches an adapter on each
partition resource for every eviction and reload. Its step 2 ran the generated editor's use of EMF.Edit over a
partitioned model, and found two problems under an eviction budget, both from the editor keeping its selection while
the user browses elsewhere:

- **E1.** An edit to the selection through the command stack is lost without a sign: Tessera throws, and
  `BasicCommandStack` catches the exception and only logs it.
- **E2.** The selection's properties are read from its dead copy.

Resource notifications say that a partition went, but not in Tessera's terms, one at a time rather than per pass, and
give the application neither a way to keep what it uses nor a way back to the live object.

## Decision

Three additions, none changing existing behaviour:

1. **`PartitionLifecycleListener`**, registered with `DefaultPartitionManager.addLifecycleListener`:
   `evicted(List<Partition>)` once after each eviction pass that evicted something, and `reloaded(Partition)` once a
   partition evicted before is loaded again, after the outermost load on the thread is done. Listeners run on the
   thread that set the pass or the load off, inside the manager's call, with eviction suspended and no pass run when
   they return: a listener may read, and so load, without starting a pass of its own, or being told again of what it
   read back. A listener must not write the model.
2. **`EvictionAdvisor`**, set with `DefaultEvictionManager.setAdvisor`: `inUse(Partition)`. A pass evicts the
   partitions it reports in use only when nothing else can bring the load down. It is advice, not a veto: the budget
   holds. Pins and holds still keep a partition loaded whatever the budget.
3. **`PartitionManager.current(EObject)`**: the live object for a dead copy, resolving it through its proxy URI and
   loading its partition if need be; the object itself if it is live; `null` if it has been deleted since.

The eviction manager tells the partition manager what each pass evicted through `addEvictionListener`, which other
eviction-manager clients can use too, and offers `runWithoutPasses`, a suspension that runs no pass when it ends.

## Consequences

- **E1 and E2 are closed by any of the three,** as `EditorAdaptationTest` shows with EMF.Edit's reflective item
  providers: with an advisor that reports the selection's partition in use, with `current` before the command is
  built, or with a listener that replaces the selection when its partition goes, the properties are read from the live
  object and the edit is stored. Unadapted, both remain, as before.
- **An advisor needs headroom.** Advice yields when a pass has nothing else to evict. Under a budget of two
  partitions, the root and one branch, the selection's partition went in spite of it; under four, with six branches,
  it stayed.
  An application that relies on the advisor sizes its budget for what it shows plus what it browses.
- **A listener can push the load over the budget.** What it reads back stays loaded until the next pass. Running a
  pass when the listeners return would evict it again and tell them again, without end; the first version did, and
  overflowed the stack.
- **No change without registration.** With no listener and no advisor, passes evict what they did before; the added
  cost is a list of each pass's evictions and a count of nested loads per thread.
- **Not yet in the sample.** The sample also builds against the jar on Maven Central, so its editor harness can use
  these once 2.4.0 is there; until then the adaptations are tested in the framework's own tests.
