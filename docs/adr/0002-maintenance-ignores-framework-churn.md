# 0002 — Maintenance observes user edits only, not framework churn

**Status:** Accepted · **Spec:** §6.1

## Context

EMF fires `ADD`/`SET`/`REMOVE` notifications not only for user edits but whenever the framework
itself mutates the object graph:

- an XMI loader **deserializing** a partition reconstructs its whole containment tree and
  cross-references;
- **eviction** unloads a resource, replacing objects with proxies;
- a structural **re-partition** (`promoteToPartition` / `inlinePartition`, §14) moves a subtree
  between resources.

Feeding these back into maintenance is wrong twice over: they are not user intent, and a
re-partition move *is already partitioning*, so reconciling it is circular. Under an eviction budget
the harm compounds — every lazy reload re-emits its whole tree, and reconciliation never converges.
This was observed as a **31-minute runaway whole-model scan** during a bulk re-cut.

## Decision

The change source emits deltas for genuine user edits only, suppressing two classes of notification:

1. **(De)serialization** — `NotificationDeltaSource.normalize` drops any notification whose notifier
   belongs to a resource that is not yet `isLoaded()`. A real edit always lands on a fully-loaded
   resource.
2. **Framework-initiated moves** — the manager brackets its own `load`, eviction, and
   `promoteToPartition` / `inlinePartition` operations with `DeltaSource.suspend()` / `resume()`
   (a nesting-safe counter), so no delta is emitted for their duration. Both change sources — plain
   (`NotificationDeltaSource`) and batched (`TransactionChangeSource`) — honor the bracket, so the
   strategy-equivalence guarantee (§11.4) holds.

## Consequences

- Lazy loads and evictions cost no maintenance work; reconciliation converges under any budget.
- A new framework operation that mutates the graph structurally **must** bracket itself with
  `suspend()`/`resume()`, or it will feed its own moves back into maintenance. Adding a new
  `DeltaSource` implementation means implementing the suspend counter too.
- Do not remove the `isLoaded()` guard as "redundant" — it is the belt to the suspend suspenders,
  and it alone covers deserialization on paths that predate a suspend bracket.
- Guarded by `NotificationDeltaSourceTest`, `TransactionChangeSourceTest`, and
  `EvictionChurnInjectionTest.reloadAndEvictChurnEmitsNoMaintenanceDeltas`.
