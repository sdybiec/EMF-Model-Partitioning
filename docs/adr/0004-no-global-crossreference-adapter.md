# 0004 — No global `ECrossReferenceAdapter`; a persisted reverse index instead

**Status:** Accepted · **Spec:** §9.4

## Context

When an object moves between partitions (a re-home during `promoteToPartition` / `inlinePartition`,
or a reparent), every inter-partition reference *pointing at it* becomes a proxy that must be
rewritten to the object's new location. Finding those referrers is the classic use case for EMF's
`ECrossReferenceAdapter`, which maintains an in-memory inverse-reference map.

But that adapter resolves proxies to build and maintain its map — so installing it on a partitioned
model loads the whole model, defeating lazy loading (the same failure mode as
[ADR 0001](0001-adapt-on-resolve-maintenance.md)). Worse, referrers that are **unloaded** at the
time of a move are invisible to any in-memory structure, yet they still hold a now-stale proxy on
disk.

## Decision

Do not use a global `ECrossReferenceAdapter`. Maintain a **persisted** `ReverseReferenceIndex`
(§9.4) that records, per target, which partitions reference it — written alongside the partition
files. On a move, `markInboundReferencesDirty` consults the index to locate referrers (loaded *or*
cold), marks their partitions dirty, and lets the save pipeline rewrite the proxies. Object ids are
preserved across the move (§9.3) so the rewritten proxy URIs stay valid.

## Consequences

- Referrer discovery is load-free and covers unloaded partitions — the index is on disk, not in the
  object graph.
- The index is now a first-class persisted structure: `saveAll` / `deletePartition` must keep it in
  step, and per-model teardown (`releaseModel` / `deleteModel`) must prune its entries or they leak
  (see the leak probe in `ModelLifecycleTest`).
- Reparenting through a *non-fragmenting* reference (a raw EMF edit) remains best-effort: only loaded
  referrers are updated, because EMF reassigns the object's id when it lands in a new resource. This
  is a documented limitation, not a bug — see CONTRIBUTING "Known limitations."
- Do not reach for `ECrossReferenceAdapter` to "simplify" referrer tracking; it trades the whole
  lazy-loading property for convenience.
