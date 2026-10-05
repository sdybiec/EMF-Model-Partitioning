# 0005 — Self-describing proxy URIs — no central resolution catalog

**Status:** Accepted · **Spec:** §9.2

## Context

An inter-partition reference is stored as an EMF proxy carrying a URI. To follow it, the framework
must know two things: **which file** holds the target, and **which object** within that file. The
tempting design is a central index mapping object id → file, consulted on every resolve. But a
central index is a single mutable structure every host must keep in sync, a bottleneck under
concurrency, and one more thing that can drift out of step with the files it describes.

## Decision

Make the proxy URI **self-describing**, so resolution needs no index:

```
<base>/partitions/<targetFragmentRootId>.xmi#<targetObjectId>
```

- `<targetFragmentRootId>` — the id of the fragment root that owns the target ⇒ names the file.
- `<targetObjectId>` — the target's stable id ⇒ names the object within the file.

Both come from stable ids (§9.3), so the URI is reconstructable from the target alone and survives
reloads and moves.

## Consequences

- Resolution is purely local: parse the URI, load that one file, look up that one id. No shared
  catalog, no coordination, no drift.
- This is **why stable ids are non-negotiable** (§9.3): if an object's id changed on a move, every
  proxy URI pointing at it would silently break. Any code path that re-homes an object must preserve
  its id (`captureIds` / `setId`).
- The URI encodes the *fragment root's* id, not an arbitrary path — so where a partition file lives
  is derived, not stored. Changing the file-naming scheme means changing the resolver
  (`DefaultPartitionUriResolver`) and the provider together. That is now enforced rather than merely
  written down: `DefaultPartitionManager` takes the pair, asks the `PartitionUriProvider` for the URI
  of every partition it creates, and refuses a provider whose answer the resolver would not read the
  same id back from. The refusal catches the one layout a client is most likely to reach for and this
  decision forecloses — several fragment roots bucketed into one file — because the URI above has
  nowhere to say *which* root in that file it means.
- A separate `PartitionCatalog` (`partitionId → modelId`) exists, but only for *register-on-load*
  (grouping a loaded partition under its model, §10.5) — **not** for reference resolution. Don't
  conflate the two.
