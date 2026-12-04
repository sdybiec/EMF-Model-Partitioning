# 0013 — One thread at a time per manager, in operations (2.0)

**Status:** Accepted, for 2.0 · **Spec:** §10.4, §10.5

## Context

The documents promised two things. The specification (§10.4, §10.5), the README and the configuration guide said a
structural lock made the manager safe to call from many threads, and that content edits to distinct partitions could
run in parallel. The configuration guide and the README's workload section also said a manager is
"single-threaded-access, like a DB connection".

The code took the structural lock around the manager's own calls, but not around navigation, which loads partitions
into the shared `ResourceSet`, or around edits. Operation scopes were counted per manager, not per thread, and an
eviction pass started on one thread could unload a partition another thread was using.

A concurrent equivalence property, with threads sharing one manager and each owning a model of its own, failed in
every one of ten runs as the documents promised. It failed in six of ten with edits only and no eviction. With one
operation at a time, it passed every run. The full case and the results are in the
[thread-contract proposal](../research/proposal-thread-contract.md).

## Decision

**Under plain access, an operation is a thread's exclusive use of the manager.** `manager.operation()` takes the
structural lock and holds it until the scope closes:

- another thread's operation waits for it;
- the manager's own calls on other threads wait for it too: save, split, merge, refresh, and the registration of
  what loads.

Operations nest on one thread. Open and close one on the same thread.

**Objects are valid in the operation that obtained them.** In the next one, re-navigate from a root, or keep them
across operations with `manager.hold(...)`.

**Under EMF Transaction, nothing changes.** The editing domain runs one transaction at a time, so operations add no
lock. A strategy says which applies through `ModelAccessStrategy.serializesAccess()`; plain says no, EMF Transaction
says yes.

**Withdrawn:** concurrent content edits outside operations, to distinct partitions or not.

## Consequences

- **Breaking.** An application that calls one manager from several threads without operations, relying on the
  structural lock alone, must run each unit of work in an operation. Those that edited from several threads at once
  already risked:
    - writes to dead copies;
    - models left in states no thread made;
    - lost references after a reopen.
- **Throughput.** One manager serves one operation at a time. Parallelism comes from more managers or hosts over a
  shared store, as the workload harness already does with a lock per host.
- **Read-only calls block.** `statistics()`, `partitions()` and `partitionById()` take the structural lock, so they
  wait for an operation in progress, as they waited for a save before.
- **No lock-order inversion.** The eviction manager calls the manager's save outside its own monitor, so an
  operation holding the structural lock, which then takes the eviction manager's monitor, cannot deadlock against it.
- **What tests it.** `ConcurrentEquivalenceTest` runs ten runs of three threads in operations in every build.
  Operations outside an exclusive scope are explored on demand, and fail.
