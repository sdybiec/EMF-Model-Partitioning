# 0017 — The sidecars as sharded EMF resources

**Status:** Accepted (2026-12-06), XMI the stored format from 2.0; step 3 built on 2026-12-07 ·
**Spec:** §6.3, §9.4, §10.5, §13.6 · **Builds on:** [0009](0009-sharded-sidecars.md),
[0016](0016-bookkeeping-is-an-emf-model.md)

## Context

Tessera stores three sidecars beside the partition files, each a map keyed by partition ID: the catalog (L8), the
reverse-reference index (L7) and the location index (L12). Since [ADR 0009](0009-sharded-sidecars.md) each is 256
`.properties` shards, by the low byte of the key's `String.hashCode()`. A lookup reads one shard, and a save writes
only the shards that changed.

Since [ADR 0016](0016-bookkeeping-is-an-emf-model.md), the partition-level state in memory is an EMF model. The
sidecars are a second schema beside it: hand-written files with no version of their own, and the catalog is a second
record of a model's membership, which the model in memory also holds.

[Design review, section 17](../research/design-review.md#17-persisting-the-bookkeeping-in-an-emf-format-2026-12-05)
measured EMF formats on the same records, at 10⁶ objects. One resource for all of it costs 0.2 to 0.6 s a point
operation, the cost ADR 0009 removed. Sharded as today, with one record per partition and its object IDs as one
string, XMI is today's size and 1.1 to 3.3 times today's point operations; EMF's binary format is as compact, and 1.7
to 8 times.

Today's shard write also leaves a gap. A save reads each changed shard again, applies its own changes by key, and
overwrites it. The store offers a write conditional on the token read, which the partition files use, but the
shards do not: two sessions saving one shard at the same moment can lose one's entries.

[Section 20](../research/design-review.md#20-the-sidecars-as-sharded-emf-resources-proposal-2026-12-06) works out
the design. This record proposes it.

## Options considered

1. **Keep the `.properties` sidecars.** The fastest point operations and no migration; two schemas, and the gap.
2. **A `Resource` of Tessera's own over today's files.** The stored bytes stay as they are. The records become EMF
   objects in memory, merged on write by record ID, and written conditionally.
3. **Sharded EMF resources, XMI or binary.** The stored format becomes EMF's: a migration, and a version boundary.
4. **One resource for everything.** Out, on cost.
5. **Tessera partitions its own bookkeeping**, an inner manager over the record shards. Worth a prototype of its own,
   on top of 3.

## Decision (proposed)

**Store the sidecars as sharded EMF resources, reached through one seam, in three steps: 2, then 3, then a bound on
the shards kept in memory.**

- **A stored metamodel of its own,** small and versioned: a catalog entry, a reference entry and a location entry,
  each with its partition's ID as EMF's ID attribute. Not the in-memory `PartitionRecord`, whose transient state
  belongs to the session. The in-memory `Model.partitions` is built from the catalog entries as they are read.
- **One resource per sidecar per shard,** sharded by `String.hashCode() & 255` as today, so that a save writes
  only the sidecars and shards it changed. A lookup is the resource's intrinsic-ID map.
- **A partition's object IDs as one value,** through an ID-list `EDataType`: one string on disk.
- **Merge on write by record ID.** Each shard keeps a log of the records this session set and removed. A save loads
  the store's copy into a scratch resource set, replays the log over it by ID, and writes it.
- **Conditional shard writes.** A shard is written on condition of the token it was read with. On a conflict it is
  read again, merged again, and written again, a bounded number of times. This closes the gap whatever the format,
  and comes with step 2.
- **Per-record dirtiness,** tracked by Tessera: a shard is written only when a stored value in it changed, never on
  a touch.
- **Validated on read,** by an `EValidator` for the stored package: well-formed IDs, and each entry in the shard its
  partition's ID belongs to. A shard that fails to read or to validate fails loudly and can be read again. The
  catalog's side of R4 compares a record with the session's partitions, so it stays with the bookkeeping's validator,
  where a partition is registered.
- **The steps:**
    1. **A `Resource` over today's `.properties` files.** The seam, the merge by ID, the dirtiness and the
       conditional writes, with nothing changed on disk and no migration.
    2. **XMI and binary resource factories behind the seam,** chosen by a store setting. A marker in the store names
       its format. Shards migrate lazily: one with no new file is read from its `.properties` file, written in the new
       format at the next save, and its old file deleted after that save. **Decided on 2026-12-06: XMI is the
       format from 2.0, and binary is dropped** (below).
    3. **A bounded cache of shard resources,** so that the sidecars' memory no longer grows with the model once warm.
       **Built on 2026-12-07 as a byte budget** (below).
- **Unchanged:** the shard function, the files' place beside the partitions, and the commit. Shards are written apart
  from the partition files, as today.

## Consequences

- **One schema language** for the bookkeeping in memory and on disk, the stored one versioned and checked as it is
  read.
- **No lost shard entries** between two sessions saving the same shard, from step 1 on.
- **A version boundary at step 2.** An older Tessera finds no `.properties` shards and reads every sidecar as empty,
  so that a model delete finds none of its partitions. Step 2 needs one of: a major version with the migration
  documented as one way; both formats written for a release; or an explicit migration command. **The first:** 2.0,
  with the migration one way (below).
- **Slower point operations at step 2**, by the factors above: within a few milliseconds each, sharded.
- **More code:** a resource implementation, a stored metamodel and its generated code, and migration.
- **Memory bounded at step 3**, where today a sidecar keeps every shard it has read.

## How it would be accepted

As section 7 of the design review asks of every redesign:

- **Step 1 first, with no change in what is stored.** The sidecars' tests unchanged, and new ones: a merge with a
  second session writing the same shard; a conditional write that conflicts, and its retry; no write when no stored
  value changed. The equivalence harness and tier 2 of the exhaustive sequences, with shard reads and writes failed
  in turn. **Built on 2026-12-06,** in two changes: the conditional writes, in today's sidecar, then the resource
  seam ([design review, section 20](../research/design-review.md#step-1-as-built-2026-12-06)). The seam costs
  about 40 to 55 bytes more an entry held, and 1.2 to 1.6 times the time of a shard read or save.
- **Then step 2, behind a setting,** with:
    - round trips in each format;
    - migration from a 2.x store, a store in both formats, and a write failed at each step of a migration;
      **built on 2026-12-06**, with the formats, the marker and the lazy migration, behind the switch
      `-Dtessera.sidecars` ([design review, section 20](../research/design-review.md#step-2-part-1-as-built-2026-12-06));
    - the sidecar format as a dimension of the equivalence harness's cells; **built on 2026-12-06**, with a tier
      of its own for changes to the formats
      ([design review, section 20](../research/design-review.md#step-2-part-2-as-built-2026-12-06));
    - the runner measuring each format against `.properties`, paired, in cold start, update and save, and the read
      mix, with the bytes and files a save writes; **the runner's dimension and the paired report built on
      2026-12-06** ([design review, section 20](../research/design-review.md#step-2-part-3-the-measurement-2026-12-06));
      **cold start and update and save measured on 2026-12-06**: opening and writing cost little in either format,
      and a save 2.6 times as long in XMI and 1.9 in binary, from the whole-index read a session's first re-home
      makes; with EMF's parser pool for XMI shards, 2.0 times in XMI; **the read mix measured on 2026-12-06**:
      XMI 1.07 times the time of `.properties`, with the same heap.
- **Then a decision on the default format, and on the version boundary,** reported with those numbers, not assumed.
  **Decided on 2026-12-06:**
    - **XMI is the stored format from 2.0.** A store with no marker is written in XMI, its `.properties` shards
      migrating a shard at a time as they are saved, and EMF's parser pool reads them. Opening and writing cost
      little in XMI; a session's first re-home, which reads both indexes whole, costs about twice what it does in
      `.properties` (design review, section 20). A versioned stored model, readable in EMF's tools, is worth that.
    - **Binary is dropped.** It saved no time, grew slower than XMI with the model, and cannot be read.
    - **The version boundary is 2.0, one way.** A store 2.0 has saved to is for 2.0 and later: 1.x reads its
      sidecars as empty, and a shard 1.x writes into it is not read. Migration from 1.x is not weighed further:
      there is no migration command, and no release writes both formats. The README's upgrade notes say so.
    - **`.properties` stays** for reading a 1.x store, and behind the internal switch
      `-Dtessera.sidecars=properties` for the tests and measurements that compare the two.
    - The read mix, measured since: 1.07 times the time of `.properties` in XMI, with the same heap.
- **Step 3 measured** by the warm heap, with and without the bound. **Built on 2026-12-07** as a memory budget, 16 MiB
  by default (`DefaultPartitionManager.setSidecarMemoryBudget`): as the outermost operation closes (and, since
  2026-12-14, after a load outside any operation), over it, the indexes' derived maps go, then the least recently used
  shards with no unsaved change of the session's; never while a plan is applied. Measured first: the shards held 54 KB
  in a read-mostly session at 10⁶ objects, but a re-home kept both indexes whole, about 15 MB, and a missed location
  lookup a map of every object, 93 MB more ([design review, section
  20](../research/design-review.md#step-3-as-built-2026-12-07)).
