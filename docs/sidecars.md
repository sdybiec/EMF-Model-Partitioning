# Sidecar shards

For **developers** choosing how to partition a model, and **operators** sizing and tuning a deployment. Tessera
keeps three indexes, the *sidecars*, beside the partition files, and splits each into 256 *shards*. This page
explains what the shards are and when Tessera reads and writes them. It also covers where sharding helps, where it
costs, and what you can change.

The file layout is in [How Tessera manages partitions](partitions.md#3-storage), and the design records are
[ADR 0009](adr/0009-sharded-sidecars.md) (the shards) and [ADR 0017](adr/0017-sidecars-as-sharded-emf-resources.md)
(the shards as EMF resources).

## What the sidecars and their shards are

The sidecars are what Tessera knows about partitions it has not loaded. Each holds one entry a partition:

| Sidecar | Files | Its entry for a partition | Grows with |
|---|---|---|---|
| Catalog | `partition-catalog-<hh>.sxmi` | the model the partition belongs to | partitions |
| Location index | `location-index-<hh>.sxmi` | the IDs of the objects it holds | objects |
| Reverse-reference index | `xref-index-<hh>.sxmi` | the objects in other partitions it refers to | cross-partition references |

- **A partition's entries are in shard `<hh>`,** the low byte of its ID's `String.hashCode()` in hexadecimal. The
  Java Language Specification fixes that hash, so any JVM and any later release finds the same shard. Partition IDs
  are random, so the entries spread evenly: each shard holds about 1/256 of a sidecar.
- **A shard is read whole and kept,** as an EMF resource of Tessera's stored sidecar model, until the sidecar
  memory budget drops it (below). A lookup reads one shard, not the whole sidecar.
- **A save writes only the shards that changed.** It reads each one again from the store, replays this session's
  changes over it entry by entry, and writes the result, so another session's entries in the same shard are kept.
  On a store with version tokens the write is conditional, and a conflict is merged and retried.
- **The number of shards is fixed at 256.** It is part of the store's layout, which every session and every later
  release must agree on, so it is not a setting.

## When Tessera reads and writes them

| What the application does | Shards read | Shards written |
|---|---|---|
| Opens a model (`attachModel`) | the root partition's catalog and location-index shards, as for any load | none |
| Loads a partition: a navigation reaches it, or a walk or EMF resolves a proxy into it | its catalog shard, for its model; its location-index shard | none |
| Follows a reference into a partition that is not loaded | that partition's location-index shard, to check the object is still there | none |
| Saves | the location-index shards of the unloaded partitions its references point into; each shard it writes, read again to merge | the shards of the changed partitions, in each sidecar they changed |
| Saves after moving objects between partitions | the whole reverse-reference index and the whole location index, 256 shards each | as above |
| Deletes a model (`deleteModel`) | the whole catalog | the deleted partitions' shards |

A shard already held in memory is not read again. So the cost of a lookup depends on whether the session has read
that shard before and still holds it. If not, it depends on the shard's size: reading a shard parses all of it.

## What it costs

**Memory.** Tessera's own estimate of what the sidecars hold (`sidecarMemoryHeld()`) after a full walk of a model,
which reads every catalog and location-index shard, and the three sidecars' size on disk. Measured after 2.1.0, with
a budget large enough to keep everything:

| Objects | Objects a partition | Partitions | Held in memory | On disk: catalog, location index, reverse references |
|--:|--:|--:|--:|---|
| 10⁵ | 10 | 9,393 | 6.2 MB | 0.6, 1.4, 0.6 MB |
| 10⁵ | 89 | 1,178 | 2.4 MB | 0.1, 1.0, 0.3 MB |
| 10⁵ | 1,000 | 108 | 1.3 MB | 0.02, 0.9, 0.2 MB |
| 3·10⁵ | 89 | 3,531 | 5.3 MB | 0.3, 2.9, 0.8 MB |
| 10⁶ | 89 | 11,767 | 15.4 MB | 0.8, 9.7, 2.7 MB |

As a rule of thumb, every catalog and location-index shard of a model held at once takes about **500 bytes a
partition plus 10 bytes an object**, give or take a megabyte. At 10⁶ objects that is about 15 MB with partitions of
89 objects, and about 60 MB with partitions of 10. The reverse-reference index, which only a save that moves objects
reads whole, comes on top. A session holds only the shards it has read, and between operations no more than the
budget allows.

**Time.** A shard holds the entries of about 1/256 of the partitions, so it grows with the model. Two consequences
were measured on a 4-core cloud machine, against the same model split by hand over plain EMF:

- **Loading a partition** reads its catalog shard and its location-index shard, if the session does not hold them.
  At 10⁶ objects in partitions of 10, a read that loads a partition took 12 to 15 ms against plain EMF's 2 ms,
  and 5 to 10 ms at 10⁴, in a JVM that had just started. Once Java has compiled the code, one shard read costs
  0.1 to 0.3 ms for a small shard, plus what its size adds: at 10⁶ objects in partitions of 10, about 0.4 ms for a
  catalog shard of 22 KB and 1.6 to 2.4 ms for a location-index shard of 55 KB.
- **A save** checks each reference into an unloaded partition against that partition's location-index shard. With
  one changed partition of 89 objects, the check cost 2.0 ms at 10⁴ objects and 3.5 ms at 10⁶.

The details and raw data are in the experiment plan's follow-ups on [read latency and heap at small
partitions](research/experiment-plan.md#follow-up-read-latency-and-heap-at-small-partitions) and on [save-time
overhead](research/experiment-plan.md#follow-up-tesseras-save-time-overhead).

## Where sharding works well, and where it costs

Sharding is always on. What varies with the workload is how much it saves and how much it costs.

**It works well when:**

- **Access is local:** a session works in some partitions, and their shards stay in memory while it does.
- **Edits touch few partitions:** a save writes a handful of shards instead of three whole files, so a
  one-partition edit writes tens of kilobytes at most, not the whole index.
- **Partitions are aggregate-sized,** around 100 objects or more. There are fewer partitions, so the catalog is
  small, and fewer loads, so fewer lookups.
- **Several sessions share a store:** they conflict only when they write the same shard, and a conflict is merged
  entry by entry and retried.
- **The store is an object store:** each shard is a small object, so a lookup is one small read and a save one
  small conditional write per changed shard.

**It costs most when:**

- **Partitions are very fine** (around 10 objects) **in a large model, with reads spread across it.** Most reads
  load a partition, and each load can parse two shards that grow with the model. This is where Tessera's read
  latency is furthest from plain EMF's.
- **The working set reaches more shards than the sidecar budget holds.** A shard dropped between operations is read
  again the next time it is needed.
- **Saves often move objects between partitions.** Each such save reads the whole reverse-reference and location
  indexes, unless the session still holds them.
- **Reads go to a slow store.** Each shard read is a request to it.
- **Models are very small.** Up to 768 shard files can sit beside a handful of partitions. That costs little at run
  time, since only the shards needed are read, but on an object store each is an object to store and list.

## What you can configure

| Setting | How | Default | What it changes |
|---|---|---|---|
| Sidecar memory budget | `manager.setSidecarMemoryBudget(bytes)` | 16 MiB | How much the sidecars may keep between operations |
| What they hold now | `manager.sidecarMemoryHeld()` | | Tessera's estimate, in bytes |
| Partition size | fragmenting features ([configuration guide, §2](configuration-guide.md#2-choosing-partition-granularity)) | | How many partitions, so how big each shard and how many loads |
| Operation scope | `manager.operation()` | | When the sidecars are trimmed to their budget |

The number of shards and the hash that places an entry are fixed. The format is XMI from 2.0 on, named in the
store's `sidecar-format.properties`; a store written by Tessera 1.x moves to XMI shard by shard as it is saved.

**How the budget works.** As the application's outermost operation closes, and after a partition loads outside any
operation, Tessera compares its estimate of what the sidecars hold with the budget. If it is over, it drops, in
order, the location and reverse-reference indexes' derived maps, then the least recently used shards that hold none
of this session's unsaved changes. What it drops is a copy of what the store holds, and is read again when next
needed, with other sessions' writes since. Within an operation nothing is dropped, so a long operation can hold more
than the budget until it closes. A shard with unsaved changes is never dropped.

## Tuning

1. **Measure.** Run a representative session and read `manager.sidecarMemoryHeld()` after its busiest operation.
   On disk, the shard files give the whole sidecar's size: on Linux,
   `du -ch partition-catalog-*.sxmi location-index-*.sxmi xref-index-*.sxmi | tail -1` in the store's directory.
2. **Set the partition size first.** It is the strongest lever. Aim for partitions of objects that are used
   together, around 100 objects or more, rather than a few objects each. Going from 10 to 89 objects a partition cut
   the same 10⁵-object model's partitions from 9,393 to 1,178, and the sidecars' memory from 6.2 to 2.4 MB.
3. **Size the budget for the working set.** If a session works across much of the model and heap allows, set the
   budget to what the sidecars hold for it: the rule of thumb above for the whole model, or what
   `sidecarMemoryHeld()` reports. Repeated lookups then find their shards in memory. If heap is tight, lower the
   budget and accept that shards are read again. For example, at 10⁶ objects a save that moves objects then reads
   each index again in 75 to 110 ms. `Long.MAX_VALUE` keeps everything a session reads.
4. **Know what the budget cannot do.** It saves reading a shard again; it cannot make the first read of a shard in a
   session cheaper. A session that has just opened a large model with fine partitions pays for each shard the first
   time it needs it, whatever the budget.
5. **Group work into operations.** Trimming happens as an outermost operation closes. Many tiny operations, each
   over a working set whose shards exceed the budget, read the same shards again and again; fewer, larger operations
   read them once each.
6. **Watch for the signs.** Read latency that grows with the model's size while partitions stay the same size, saves
   that slow as the model grows, or heap above what the partition budget explains with `sidecarMemoryHeld()` near
   its budget, all point at the sidecars.

## Limits, and what may change

Sharding divides each sidecar by 256; it does not change how a sidecar grows. A shard of the location index holds
about N / 256 object IDs, so at 10⁶ objects a lookup parses a shard of about 38 KB of XMI, and at 10⁷ about ten times
that. Two ways to make one lookup read less, more shards or entries readable one at a time, are compared in
[a proposal](research/proposal-save-location-check.md); neither is in a release yet.
