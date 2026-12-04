<!-- SPDX-License-Identifier: EPL-2.0 -->

# Proposal: Tessera's thread contract

**Status:** accepted and implemented ([ADR 0013](../adr/0013-one-thread-at-a-time.md)): under plain access
`operation()` is exclusive, and with it 50 of 50 concurrent runs pass in operations. The concurrent equivalence property of section 5 is built,
and its first results (section 6) show that today's promise does not hold, and that one operation at a time does.
Deterministic scheduling (section 7) makes each failure replayable and names its fault: F3 under eviction
pressure, and without it a change source that a load on one thread silences for all.

**The decision asked for:** what may an application do with one partition manager from several threads at once?

**Recommendation:** under plain access, one thread at a time per manager, with `manager.operation()` as the unit a
thread holds exclusively. Under EMF Transaction, the editing domain's own rule, which already serializes access.
Withdraw the promise that content edits to distinct partitions may run in parallel.

## 1. What is promised today

The documents promise two different things.

| Where | Promise |
|---|---|
| Specification §10.4 | The concurrency controller "coordinates eviction so a partition is never unloaded while another thread resolves into it". Concurrent content edits to distinct partitions record their maintenance deltas safely. |
| Specification §10.5, README | A re-entrant structural lock serializes partitioning, split and merge, save and proxy resolution, "so the manager is safe to call from many request threads without external coordination". |
| Configuration guide, "Manager thread-safety" | The same, and: "Concurrent content edits to distinct partitions are safe". |
| Configuration guide, "Threading"; README, workload harness | "A manager's `ResourceSet` is single-threaded-access (like a DB connection)". "Threads serialize per host, and parallelism comes from adding hosts." |

The first three describe a manager many threads share freely. The fourth describes one used by one thread at a
time. Neither says what an application holding an object across another thread's call may expect.

## 2. What the code does

**Takes the structural lock** (a re-entrant lock in `DefaultPartitionManager`):

- `partition`, `promoteToPartition(s)`, `inlinePartition(s)`;
- `save`, `refresh`, `releaseModel`, `attachModel`, `deleteModel`;
- `resolve(URI)`, `partitionOf`, `partitions`, `statistics`;
- the registration of a partition once it has loaded (`onPartitionLoaded`), and the eviction pass that follows;
- the eviction pass at the end of an operation.

**Takes no manager lock:**

- **Navigation.** Reading the model, and resolving a proxy by navigating (`book.getAuthor()`). EMF loads the
  target partition into the shared `ResourceSet` outside the lock; only its registration afterwards takes it.
- **Content edits.** Plain access's `read` runs its action as it is; `write` runs it inside an operation, which
  excludes nothing.
- **Holds** (`manager.hold`) take only the eviction manager's monitor.

**Shared across threads:**

- **Operation scopes are counted per manager, not per thread.** The pass between operations, which may save and
  evict changed partitions (ADR 0011), runs when the count returns to zero, whichever thread's operation that
  ends.
- **An eviction pass can unload any partition** that is not pinned, held, spared or changed. That includes one
  another thread is reading. Unloading turns its objects into dead copies in place; the next write through one
  throws `StaleObjectException`, and a read returns the values as they were loaded.

**Under EMF Transaction**, the editing domain runs one transaction at a time, read-only ones included, unless a
transaction is shared. No eviction pass runs while a write transaction is open. Since #72, a split or a merge is
refused inside one.

## 3. Suspected faults

These come from reading the code, not from a run. Section 5 tests them.

| | Fault | Under today's promise |
|---|---|---|
| F1 | When thread A's operation ends, the pass between operations can run a whole `save()`, which writes, and may then evict, thread B's half-made edits outside an operation. B's references become dead copies in the middle of its edit. | Any two threads, one in an operation |
| F2 | A save holds the structural lock, but a content edit takes none: another thread can change a partition while the save serializes it. "Distinct partitions" does not protect it, since a save writes every changed partition. | Content edits on one thread, a save on another |
| F3 | An eviction pass started by thread B's load can unload a partition thread A is navigating. Only the loading thread's own chain is spared. | Any navigation on two threads under a budget |
| F4 | Two threads that navigate into unloaded partitions at once both load into the shared `ResourceSet` outside the lock. Its resource list is not thread-safe. | Any navigation on two threads |

`ThreadSafetyTest` resolves only through `resolve(URI)`, and `ConcurrentEditTest` edits distinct models without
eviction, a save or navigation into unloaded partitions in parallel. Neither reaches F1–F4.

## 4. Proposed contract

**Plain access**

1. **A manager is used by one thread at a time.** To share a manager, each thread runs its unit of work inside
   `manager.operation()`. An operation becomes exclusive: it takes the structural lock for its duration
   (re-entrantly, so the manager's own calls inside it work), and another thread's operation waits.
2. **Objects are valid inside the operation that obtained them.** After it ends, another thread's operation may
   evict their partition: re-navigate, or hold them (`manager.hold`) across operations.
3. **Safe from any thread at any time, without an operation:** `statistics()`, `partitions()`,
   `partitionById()`, `hasPendingMaintenance()`. They read under the lock and return copies.
4. **Withdrawn:** concurrent content edits, to distinct partitions or not. `DefaultMaintenanceCore` keeps its
   monitor, which costs nothing, but parallel editing is no longer promised.

**EMF Transaction**

5. **All model access runs in the editing domain's transactions**, as EMF Transaction requires, and Tessera's
   calls outside write transactions. The domain serializes them; Tessera promises nothing beyond that.

**Across hosts:** unchanged. Each host runs its own manager over the shared store, and the store's
compare-and-set decides.

**Why not keep the fine-grained promise?** It would need:

- operation counts per thread;
- a lock around every navigation that can load, which means wrapping EMF's generated getters, which Tessera
  cannot do for an application's model;
- a save that does not read partitions another thread may be changing.

That is a different product. The workload harness and the README's own scaling story already assume one thread
per manager and many hosts.

**What changes in the code:** `operation()` under plain access takes the structural lock until it closes. Under
EMF Transaction, nothing. The documents in section 1 say one thing.

**Cost:** an application that today calls the manager from many threads without operations, relying on the
structural lock alone, has to bracket each unit of work. One that edits from several threads at once without
coordination already risks F1–F4.

## 5. Testing it

**A concurrent equivalence property.**

- N threads share one manager. Each owns a distinct model in it, as in a model server (§10.5), and runs a
  generated sequence of the property's operations on its model: edits, saves, splits, merges and refreshes.
- Each model has its own monolith arm. Because the models are disjoint, the expected result for each is its
  thread's sequence applied alone.
- After the threads finish, the property compares each model with its monolith, checks Tessera's invariants,
  and reopens the store cold.
- Any exception on a thread is a failure.

It runs in two modes:

- **As promised today:** no operations around edits. This is where F1–F4 would show.
- **As proposed:** each step runs inside `manager.operation()`. This is expected to pass once operations are
  exclusive.

The property is stress testing: a pass says only that the schedules it happened to run were safe. A failure is
recorded with each thread's sequence. If it fails, deterministic scheduling (yield points at the lock and
eviction boundaries, enumerated like the exhaustive sequences) is the way to make failures replayable.

## 6. First results (2026-12-03)

`ConcurrentRun`, in the equivalence harness (`src/experiments`):

- three threads (four in the longest run), each with a model of 66 objects;
- one manager on local files with plain access, resident budget B = 4;
- 30 operations per thread;
- one run per seed, on `da4f715`.

| Mode | Runs | Failed |
|---|--:|--:|
| One thread (control: the harness itself) | 20 | 0 |
| As promised today | 10 | 10 |
| As promised, no eviction pressure (B = 100,000) | 10 | 5 |
| As promised, no eviction pressure, edits only: no save, split, merge or refresh until the end | 10 | 6 |
| Each operation in `manager.operation()`, as today | 10 | 9 |
| One operation at a time, in `manager.operation()` (the proposed contract, the lock in the harness) | 50 | 0 |

**What failed:**

- **Dead copies.** `StaleObjectException`, where a thread's write reached a dead copy of its own partition, unloaded
  by a pass another thread started. This fits F1 and F3.
- **Lookups that found the model in a state no thread made.** An object not under its container, a list empty, a
  `ConcurrentModificationException`.
- **A save that could not serialize.**
- **Broken bookkeeping and lost data after the run.**
    - A partition detached from its model (R5).
    - A loaded partition the manager does not manage (R3).
    - A reference lost after a cold reopen.

**The edits-only row** has no eviction, and no save or repartitioning until the end, yet 6 of 10 runs fail. So the
promise of spec §10.4 and the configuration guide, that concurrent content edits to distinct partitions are safe,
fails without F1, F2 or F3. Navigation loading partitions on several threads into the shared `ResourceSet` (F4), and
with it the change source attaching itself to what loads, is the suspect. `ConcurrentEditTest` does not reach it:
its edits touch only partitions already resident.

**The serialized rows** show one operation at a time is enough. Each operation looks its objects up afresh from the
root, as the contract's second rule asks.

**Not yet done:**

- **Attributing each failure to F1–F4.** Done in section 7.
- **Implementing the contract in Tessera.** Done: [ADR 0013](../adr/0013-one-thread-at-a-time.md).
- **Running the property under EMF Transaction.**

`ConcurrentEquivalenceTest` runs ten serialized runs in every build. `explore` runs any mode on demand:

```bash
mvn test -Dtest='ConcurrentEquivalenceTest#explore' -Dconcurrent.runs=10 -Dconcurrent.mode=AS_PROMISED \
    [-Dconcurrent.threads=3 -Dconcurrent.budget=4 -Dconcurrent.ops=30 -Dconcurrent.seed=1 -Dconcurrent.editsOnly=true]
```

## 7. Deterministic scheduling (2026-12-03)

**What it does.** `Scheduler`, in the equivalence harness, runs the property's threads one at a time and switches
only at yield points:

- the start of each operation, and each step of a lookup;
- before taking, and after releasing, the structural lock, which the scheduler replaces with its own: a thread
  that finds it taken hands over instead of blocking, and runs again once it is released;
- each partition file's open, each 512 bytes read or written, its close, and each delete.

A switch is named by the thread that yields and its own count of yields, which another thread's path does not
shift. So a failing run replays exactly, and its schedule can be reduced: each switch is dropped in turn and kept
out if the run still fails the same way, until none can go. The reduced schedule is replayed once more with a
trace of every yield, every partition load and unload, and every file written.

**Attribution.** From that trace, each time the failing thread (or, for a failure found after the run, any
thread) was suspended, the test lists what the other threads did to its model meanwhile:

| Tag | Meaning |
|---|---|
| F1 | Another thread's operation ended, and its pass wrote, deleted or unloaded a partition of this thread's model |
| F2 | Another thread's save wrote or deleted a partition file of this thread's model |
| F3 | Another thread unloaded a partition of this thread's model |
| F4 | This thread was part way through loading a partition, and another thread loaded or unloaded partitions |
| S | This thread started an operation while another was inside a load (see below) |
| L | Another thread loaded a partition of this thread's model |

A tag says what happened in a window the reduced schedule needs, not that it alone caused the failure.

**Results.** Three threads, 66 objects each, 30 operations per thread, a switch at each yield with chance 0.02
(0.1 in the last row), on `claude/deterministic-scheduling`:

| Mode | Runs | Failed | Switches after reducing | Tags |
|---|--:|--:|---|---|
| As promised, B = 4 | 30 | 30 | 1–11, median 4; six need one | F3 in all 30, F2 in 26, F4 in 6, L in 4 |
| As promised, no eviction pressure, edits only | 20 | 4 | 1–3 | S alone, in all 4 |
| As promised, no eviction pressure | 20 | 3 | 1–8 | F2, F4 and S in each |
| In operations, `operation()` not exclusive (before ADR 0013; experiment only) | 10 | 10 | 1–14 | F3 in all 10; F2, F4, S, L |
| In operations, exclusive (ADR 0013) | 50 | **0** | | |

Every failure replayed the same way three times out of three, and no run needed a switch the scheduler did not
choose. (The first row ran before the S tag existed.)

**What it shows:**

- **F3 is the fault under eviction pressure.** Six of the thirty need a single switch: a thread is part way
  through a lookup, another thread loads a partition of its own, and the pass that load starts unloads the first
  thread's partitions. In one case the next write was a reorder on the unloaded copy's emptied list, which fails
  with `IndexOutOfBoundsException`: EMF checks the index before the dead-copy guard sees the write, so item 5 of
  the design review does not report it as a `StaleObjectException`.
- **F2 accompanies F3** in most failures: a save on one thread writes every changed partition, other threads'
  included. In the case examined (seed 1) the partition was written whole, so F2 there was a save of another
  thread's unsaved edit, not a corrupt file.
- **The edits-only failures are S, a form of F4 that section 6 suspected and did not name.** `PartitionResource`
  suspends the manager's change source for the length of a load, so the loader's churn is not taken for edits.
  But the manager has one change source (`NotificationDeltaSource`, a plain counter), not one per thread: while
  any thread is inside a load, no thread's edits are recorded. Seed 16 needs a single switch. Thread 0, holding
  the lock to register a partition it loaded, hands over; threads 1 and 2 each load their own root and wait for
  the lock, inside their loads. Thread 0 then runs all its operations, and thread 1 all of its, while another
  thread is still inside a load: thread 1's removal of a partition's root is never recorded, and the invariants
  find the partition detached from its model (R5).
- **F1 does not show.** In operations, every edit is inside one, and the pass that ends an operation runs only
  when none is open. F1 needs a thread editing outside an operation while another's ends, a mix the property does
  not generate.
- **The contract holds under every schedule tried.** With `operation()` exclusive, 50 runs at a switch chance of
  0.1 pass: a thread can be suspended inside an operation, but no other thread can enter one until it ends.

**What this means for the contract.** Each fault found needs two threads in the manager at once: one loading,
unloading or saving, the other navigating or editing. One operation at a time excludes all of them. Fixing them
for the fine-grained promise would need a change source per thread, and eviction that knows every thread's
position, on top of what section 4 lists. That strengthens the case for the contract as accepted.

**Running it:**

```bash
mvn test -Dtest='ConcurrentEquivalenceTest#scheduled' -Dconcurrent.runs=10 -Dconcurrent.mode=AS_PROMISED \
    [-Dconcurrent.chance=0.02 -Dconcurrent.budget=4 -Dconcurrent.editsOnly=true -Dconcurrent.noReduce=true \
     -Dconcurrent.fullTrace=true]
```
