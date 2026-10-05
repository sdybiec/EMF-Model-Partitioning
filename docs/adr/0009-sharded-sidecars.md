# 0009 — Sidecars sharded 256 ways, written only where they changed

**Status:** Accepted · **Spec:** §6.3, §9.4, §10.5, §13.6

## Context

Two sidecars sit beside the partition files: the partition catalog (`partitionId → modelId`, §10.5,
read when a partition loads so it re-registers under the right model) and the reverse-reference index
(`partitionId → target ids`, §9.4, read when an object is re-homed so referrers in *unloaded*
partitions can be fixed). Both were single properties files, loaded lazily — but loaded *whole* by the
first access, and stored whole by every `save()`.

Measured on a consumer of this library: a 50,327-object model fragmented into 25,312 partitions put
the catalog at 1.2 MB and the index at 2.5 MB. Two consequences, neither intended:

- **A cold open read the whole catalog to answer one question.** `attachModel` loads the root
  partition, register-on-load asks `modelIdOf` for it, and 1.2 MB of text became a map the cold start
  never read again. Measured against the same layout over plain EMF, Tessera's bookkeeping was
  **129 bytes an object — 40% of its cold residency**.
- **Every `save()` rewrote both files in full, including a save with nothing dirty**, because `save`
  called `ensureLoaded` and then stored everything it had. A one-partition edit wrote 3.7 MB.

The second contradicts something already decided and written down. §6.3 is persist-only-dirty, and
§13.6 calls the result **blast-radius containment**: *"one model's edit re-saves only its own
partitions."* The partitions, yes. The sidecars beside them were rewritten whole every time. So this
record is less a new decision than the implementation catching up with an existing one.

## Decision

Spread each sidecar over **256 shard files** — `<name>-<hh>.properties`, `hh` being the low byte of
the key's `String.hashCode()` — behind one `ShardedSidecar` class, and **write only the shards that
changed**, which is none when nothing did.

Three details are the decision, not incidentals:

1. **The shard function is `String.hashCode()` because the Java Language Specification fixes it.** A
   persisted layout keyed on an unspecified hash — `Object`'s, or a JDK-internal one — could be
   unreadable by another JVM or a later release, which for a store on disk is data loss. The ids being
   sharded are random (§9.3), so the low byte spreads evenly; the ids' *leading* characters would not,
   since a generated id begins `p-`.
2. **Reverse lookups stay whole, deliberately.** `PartitionCatalog.partitionsOf` asks by model and
   `ReverseReferenceIndex.referrers` asks by target, while both files are keyed by partition — so both
   read all 256 shards. Each runs per model lifecycle (deleting a model; re-homing an object), not per
   save. Sharding them too would mean persisting the inverse direction as well, paying a second write
   on every save to speed up the rare path.
3. **The reverse map is derived on first use and then kept.** A session that only reads and saves never
   builds it; a session that re-homes pays the same whole-index read the old implementation paid
   unconditionally. Strictly better, never worse.

An existing store still opens: a pre-shard `<name>.properties` is read once, spread across the shards,
and deleted at the end of the save that writes them — so an interrupted migration re-reads the old file
rather than finding neither.

## Consequences

- **Measured, on the same instrument as the finding:** cold residency per object through Tessera fell
  from **322 B to 236 B** (−27%), and its share of that attributable to bookkeeping from **40% to
  18%**. The catalog read at cold open went from 1.2 MB to one shard of about 6 KB.
- **A clean `save()` now writes nothing**, and a one-partition edit writes the one or two shards it
  touched. `ReverseReferenceIndex.setPartitionTargets` returns early when a partition's target set is
  unchanged, so an edit that does not alter cross-references does not dirty a shard at all — which is
  what keeps the oversized row below from being rewritten by an edit somewhere else, and is pinned by
  `ReverseReferenceIndexTest` rather than only asserted here. (It was asserted only here first: deleting
  the check left the whole suite green, which is how the test came to exist.)
- **Sharding bounds rows per file, not the size of a row, and one row is the library.** The root
  partition references every fragmented entity, so its index entry is a single line of every target
  id. On the model above the index sharded to 7–10 KB a file and **one file of 593 KB — 87 rows, of
  which one was 586,271 characters**. The catalog has no such row and came out uniform at 4.8–6 KB. A
  save that dirties the root partition still writes that row. Splitting it would mean numbering a row's
  chunks across shards and reading until a gap: a real format change, for one row, in one layout.
- **Still O(library) overall, and sharding was never going to change that.** 256 shards over 25,312
  partitions is about 5 KB a shard; the same model at a million tracks is roughly 3.2 million
  partitions and **580 KB a shard**. The constant moves by 256×; the shape does not.
- **Do not reintroduce a whole-sidecar read on a load or a save path.** `ShardedSidecar.entries()` is
  the only way to get everything and its javadoc says what it costs. A point lookup that reaches for it
  is the bug this record exists to have fixed once.
