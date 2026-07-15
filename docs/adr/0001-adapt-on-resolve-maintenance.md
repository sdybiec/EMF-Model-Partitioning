# 0001 — Maintenance adapts on resolve, never eagerly

**Status:** Accepted · **Spec:** §6.1, §7

## Context

Incremental maintenance (§6) observes the model through an `EContentAdapter`
(`NotificationDeltaSource`) attached to the `ResourceSet`, so that user edits fire notifications the
maintenance core turns into `PartitionDelta`s. But `EContentAdapter` has a default behavior that is
actively hostile to a partitioned model: when it attaches to a model it **resolves every proxy** so
it can adapt the whole containment tree. On a cold, partitioned model that would force *all*
partitions to load the moment maintenance starts — e.g. the instant you call `attachModel` — which
is the exact opposite of the lazy loading the whole framework exists to provide (§7).

## Decision

Override `EContentAdapter.resolve()` to return `false`. The adapter attaches only to
already-loaded objects, then adapts each partition **as it is actually resolved** — EMF fires a
`RESOLVE` notification when a proxy is followed, and `EContentAdapter` handles that by adapting the
newly-loaded subtree. So observing a model no longer loads it.

## Consequences

- Attaching maintenance to a cold model loads only the root; residency stays lazy.
- **No delta is missed:** an object cannot be edited without first being resolved, and resolving it
  adapts its partition. The edit that follows fires a normal notification the source already sees.
- Do **not** "fix" a test that seems to miss an early notification by making `resolve()` return
  `true`. That reintroduces eager whole-model loading. If a delta is genuinely missed, the object
  was edited while detached — that is the bug, not the adapter.
- Verified directly by `NotificationDeltaSourceTest.adaptsOnResolveOnlyDoesNotForceLoading`.
