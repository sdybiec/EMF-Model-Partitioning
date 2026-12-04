<!-- SPDX-License-Identifier: EPL-2.0 -->

# Tessera's bookkeeping in EMF's formats: measurements (2026-12-04)

[ADR 0015](../adr/0015-bookkeeping-as-an-emf-model.md) proposes modelling Tessera's partition-level bookkeeping
in Ecore, and weighs persisting that model instead of the sidecars (its option 3). This note measures that
option, and what dynamic EMF costs against generated classes.

Both measurements are exploratory: one JVM, medians of repeated runs, no forks, on a shared machine.
The raw output, the commands and the machine are in
[`results/raw/2026-12-04-b8dd12a-bookkeeping-formats/`](results/raw/2026-12-04-b8dd12a-bookkeeping-formats/README.md).

## What is persisted today

Three sidecars, each a `key → value` map sharded 256 ways by the key's hash
([ADR 0009](../adr/0009-sharded-sidecars.md)), and each keyed by partition ID:

| Sidecar | Value |
|---|---|
| `partition-catalog` (L8) | the partition's model |
| `xref-index` (L7) | the IDs of the objects it refers to in other partitions, comma-separated |
| `location-index` (L12) | the IDs of the objects it holds, comma-separated |

So the per-object data is held as one string per partition. A save reads each changed shard as the store
holds it, applies its changes by key, and writes the shard back (merge on write, #80).

## Method

[`BookkeepingFormats`](../../src/experiments/java/com/humanfactor/emf/partitioning/benchmark/BookkeepingFormats.java)
partitions a generated library model with Tessera, at a partition per branch or per book, and reads back the
three sidecars it wrote. It then stores the same records six ways:

| Format | What it is |
|---|---|
| `properties-256` | today's three sidecars |
| `xmi-1`, `binary-1` | an EMF model in one resource, as XMI or EMF's binary format (`BinaryResourceImpl`) |
| `xmi-256`, `binary-256` | the same, one resource per shard, a partition's record in shard `hash(id) & 255` as today |
| `xmi-csv-256` | as `xmi-256`, with the object IDs held as one string per partition, as today's values are |

The EMF model is the three sidecars modelled together: a `Bookkeeping` root containing one `PartitionRecord` per
partition, with an `id` (the EMF ID attribute), a `model`, and the object and target IDs as two non-unique
many-valued string attributes. The model is dynamic EMF, and XMI uses the load options Tessera's partitions use.

For each it measures:

- **write all** and **read all**, as a migration and a reverse lookup do, and the heap held once all is read;
- **point read:** from nothing loaded, one partition's model and objects, as a partition's load asks;
- **point write:** from nothing loaded, one more object for one partition, persisted as today's saves are: read
  what the store holds, apply the change, write it back. Today that writes the location index's shard alone; the
  EMF formats write the record's shard, which holds all three sidecars' data for its partitions.

## Results

**10⁶ objects, a partition per branch (11,767 partitions)**

| Format | On disk | Write all | Read all | Heap, all read | Point read | Point write |
|---|--:|--:|--:|--:|--:|--:|
| `properties-256` | 10.0 MB | 99 ms | 41 ms | 14 MB | 0.11 ms | 0.46 ms |
| `xmi-1` | 38.3 MB | 338 ms | 404 ms | 69 MB | 376 ms | 618 ms |
| `binary-1` | 9.9 MB | 252 ms | 208 ms | 67 MB | 217 ms | 405 ms |
| `xmi-256` | 38.3 MB | 341 ms | 470 ms | 69 MB | 1.6 ms | 2.8 ms |
| `binary-256` | 10.0 MB | 387 ms | 210 ms | 67 MB | 0.87 ms | 1.9 ms |
| `xmi-csv-256` | 10.4 MB | 159 ms | 45 ms | 13 MB | 0.18 ms | 0.51 ms |

**10⁵ objects, a partition per book (45,458 partitions)**

| Format | On disk | Write all | Read all | Heap, all read | Point read | Point write |
|---|--:|--:|--:|--:|--:|--:|
| `properties-256` | 2.8 MB | 400 ms | 76 ms | 19 MB | 0.15 ms | 0.22 ms |
| `xmi-1` | 8.6 MB | 165 ms | 88 ms | 26 MB | 100 ms | 158 ms |
| `binary-1` | 2.6 MB | 135 ms | 56 ms | 24 MB | 66 ms | 127 ms |
| `xmi-256` | 8.6 MB | 287 ms | 136 ms | 26 MB | 0.65 ms | 1.1 ms |
| `binary-256` | 2.6 MB | 290 ms | 65 ms | 24 MB | 0.25 ms | 0.61 ms |
| `xmi-csv-256` | 4.3 MB | 164 ms | 71 ms | 15 MB | 0.31 ms | 0.72 ms |

The 10⁴-object cells (119 and 4,559 partitions) and 10⁵ per branch (1,178) follow the same pattern; they are in
the raw CSV.

## What they say

- **One resource is out, in either format.** Every point read and point write costs the whole file: 0.2 to 0.6 s
  at 10⁶ objects, 66 to 158 ms at 45,000 partitions. That is the cost [ADR 0009](../adr/0009-sharded-sidecars.md)
  removed by sharding.
- **Sharding decides the order of magnitude, not the format.** Sharded, every EMF format is under 3 ms a point
  operation, against today's 0.1 to 0.5 ms:
    - `xmi-csv-256` is 1.1 to 3.3 times today's;
    - `binary-256` is 1.7 to 8 times. The 8 is its point read at 10⁶ objects, 0.87 ms against 0.11 ms, which reads
      each of a shard's object IDs as a string of its own.

    Part of the gap is that a record shard holds all three sidecars' data, where today's point write rewrites one
    sidecar's shard.

- **"Very large as XMI" holds for one modelling only.** With one element per object ID, XMI is 3.8 times today's
  bytes. EMF's binary format is the same size as today's properties, and XMI with the IDs as one string per
  partition is within 4%.
- **Memory follows the modelling, not EMF.** Held as many-valued attributes, every object ID is a `String` of its
  own. Where partitions hold many objects (10⁶ objects, a partition per branch), that is 67 to 69 MB fully read
  against today's 14 MB, and 5 to 11 times the time to read everything. Where each holds one book, it is 24 to
  26 MB against 19 MB, and about the same time. Held as one string per partition, the same EMF model holds
  13 and 15 MB against today's 14 and 19 MB, and reads in today's time.
- **Writing everything** goes both ways: at 45,458 partitions the EMF formats were faster than today (135 to
  290 ms against 400 ms; 1 or 256 files against 768), at 10⁶ objects slower (159 to 387 ms against 99 ms). Whole
  writes happen at migration and on a first save.

So persisting the bookkeeping as EMF is feasible at about today's cost **if** it is sharded by key as today, one
record per partition, binary or with the per-object IDs as strings, and loaded a shard at a time. What it would
still cost is a stored-format migration, and today's merge on write redone by record ID, as the harness's point
write does. Conditional writes are per file, and would carry over.

## Dynamic EMF against generated classes

[`ObjectImplementationCost`](../../src/experiments/java/com/humanfactor/emf/partitioning/benchmark/ObjectImplementationCost.java)
creates 200,000 `Book`s of the tutorial's library metamodel, as the generated `examples.extlib` classes and as
dynamic EMF on the same `.ecore`. Medians of five rounds after a warm-up:

| | Heap per `Book` | Create and set two features | Read two features (reflective `eGet`) |
|---|--:|--:|--:|
| Dynamic EMF | 82 B | 144 ns | 26 ns |
| Generated | 58 B | 123 ns | 17 ns |

A dynamic object holds its values in a settings array beside its fields: 43% more heap here, and reads through
`eGet` about 1.5 times slower. Generated typed getters skip the reflective call altogether; they were not
measured. Against the formats above, the representation of the values matters more than dynamic against
generated: one `String` per object ID cost up to five times the heap.
