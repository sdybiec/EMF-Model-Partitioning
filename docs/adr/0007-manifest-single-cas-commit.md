# 0007 — Atomic multi-partition commit via a single manifest CAS

**Status:** Accepted, not implemented in the save; for the save, replaced by
[0018](0018-a-save-commits-through-a-journal.md) (2026-12-17) · **Spec:** §13.5

> **Note (2026-12-17).** The protocol below is implemented as `LocalManifestCommit` and `S3ManifestCommit`, but the
> manager's save does not use it: `PartitionPersistence.saveAll` writes each changed partition on its own, with a
> conditional write when a store is installed, then the sidecar shards, then the deletions. A save of several
> partitions is therefore not atomic, and the consequences below do not hold of it. What a save does guarantee is in
> [the partitions reference](../partitions.md#3-storage). From 2.5.0 the save commits through a journal instead
> ([ADR 0018](0018-a-save-commits-through-a-journal.md)).

## Context

One logical `save()` can write several partitions at once (a reconcile that materializes new
partitions, a re-home that dirties both operands, an edit that splits a subtree). An object store
like S3 has no cross-object transaction — each PUT is independent. If a host wrote the partitions
one by one and crashed (or another host read) midway, a reader could observe a **half-written
model**: some partitions at the new version, some at the old, proxies dangling between them.

## Decision

Commit through a two-phase `ManifestCommit` protocol whose atomicity rests on a **single** object's
compare-and-set:

1. **Stage** — write each new partition version to a side key (not yet visible).
2. **Commit** — build a new manifest naming the committed versions and atomically CAS-replace the
   single manifest object. On failure, **abort** (drop the staged side keys).

The manifest flip is the one indivisible step; it publishes all staged writes together. The manifest
doubles as the enumeration index (§13.5-4).

## Consequences

- A reader ever sees only a whole, consistent model version — never a partial commit.
- Cross-host safety comes from the manifest CAS: a concurrent commit that changed the manifest first
  makes this commit's CAS fail, so it aborts instead of clobbering (this is the store-level half of
  the optimistic concurrency in [ADR 0008](0008-optimistic-cas-no-last-write-wins.md)).
- New save paths must route multi-partition writes through stage-then-commit — never write partition
  files directly and "update the manifest after." A crash between those would be exactly the torn
  state this avoids.
- The local filesystem store implements the same protocol (`LocalManifestCommit`) so behavior is
  uniform across backends; the plain single-file `PartitionStore.openOutput` is unconditional
  overwrite and is used only where torn state is impossible.
