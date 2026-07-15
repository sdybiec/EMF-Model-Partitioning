# 0003 — Membership scans traverse without resolving proxies

**Status:** Accepted · **Spec:** §9.4

## Context

At `save()` the manager scans a partition to compute its inter-partition reference targets and to
find referrers whose proxies may need rewriting (`interPartitionTargets`, `referencesAny`). The
natural way to walk a resource is `resource.getAllContents()` — but that iterator **resolves
proxies** as it goes. On a partitioned model a resolving walk from one partition follows its
cross-document containment into neighbor partitions, loading them. Under an eviction budget that
turns a single save into a load/evict thrash across the whole model — the same non-convergence
family as [ADR 0002](0002-maintenance-ignores-framework-churn.md).

## Decision

These scans traverse with `EcoreUtil.getAllContents(resource, false)` — the non-resolving variant —
so they inspect only the objects the resource *already* holds. Unloaded referrers are not walked
into; they are reached through the persisted reverse-reference index
([ADR 0004](0004-no-global-crossreference-adapter.md)) instead.

## Consequences

- A save (or a membership scan) never force-loads a partition's cold neighbors. Peak residency stays
  bounded during saves, promotes, and bulk re-cuts.
- When you attribute objects to partitions (in code or in a test), remember a non-resolving
  `getAllContents` from a model root **still** traverses already-loaded fragment children — filter
  by `object.eResource() == partition.resource()` to get true per-partition membership. (This
  subtlety produced a false "duplicate member" failure while writing
  `RandomizedMaintenanceInvariantTest`.)
- Do not switch these scans back to a resolving walk for convenience. If you need data from an
  unloaded partition, go through the reverse index or load it deliberately — never as a side effect
  of a scan.
- Guarded by `EvictionChurnInjectionTest.savingAReferrerDoesNotResolveColdTargetPartitions`.
