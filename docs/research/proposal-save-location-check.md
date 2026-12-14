<!-- SPDX-License-Identifier: EPL-2.0 -->

# Proposal: a save that keeps references current without reading what grows with the model

**Status:** draft, for decision. Nothing here is implemented.

**The decision asked for:** how a save should keep the references it writes current, at a cost that does not grow
with the model.

**Recommendation:** first find what a single shard read costs before it parses a byte (step 0). Then give the
location index more, smaller shards (option A), which keeps the check's correctness argument as it is and removes its
growth with N. Leave a check that skips itself when nothing has moved (option C) for later, as its own proposal,
because it changes what the save relies on to be correct.

## 1. What was found

The confirmatory runs found Tessera's one-change save 7.0× the hand-split's at 10⁶ objects (9.17 against 1.30 ms),
writing the same 9,808 bytes. The follow-up
([experiment plan](experiment-plan.md#follow-up-tesseras-save-time-overhead),
[raw data](results/raw/2026-12-13-9c73c81-save-overhead/)) traced most of it to one check:

| `save_time`, change kind A, k = 1, cold open, `SHARDED` | 10⁴ objects | 10⁶ objects |
|---|--:|--:|
| Tessera | 4.95 ms | 6.43 ms |
| Tessera, the check skipped (a scratch build) | 2.94 ms | 2.98 ms |
| Hand-split | 1.26 ms | 1.10 ms |

The check costs 2.0 ms at 10⁴ and 3.5 ms at 10⁶, and is all of the save's growth with N. About 1.8 ms remains
without it.

## 2. What the check is for

Each partition is saved with every reference written where its target is now (`DefaultPartitionManager
.currentLocation`, lever 2 of the
[design review](design-review.md#11-lever-2-derived-locations-as-far-as-they-go-2026-12-03)).
Since L4 was retired, a move does not rewrite the references to what moved: a loaded referrer is marked for saving,
and a referrer whose file is not loaded keeps a reference to where the object was. So a stored reference can be out
of date as a matter of course, and the save of the file that holds it is what corrects it.

For a reference into a loaded partition the partition's own ID map answers, at no cost. For one into a partition that
is not loaded, the location index answers: it names, for each partition, the objects its stored copy holds. In a
cold-open session that means reading the target partition's shard of the index, one shard file of 256, holding about
N / 256 object IDs: some 40 at 10⁴, some 3,900 at 10⁶. A save of one branch read two such shards for its references,
one more for its own entry, and one of the reverse-reference index.

The cost has two parts, and the options below act on different ones:

- **A fixed cost per shard read.** At 10⁴, where each shard holds a few dozen IDs, skipping two reads saved 2.0 ms,
  about 1 ms a read. A read checks the file exists, opens it, loads it as an EMF XMI resource and validates every
  entry (`SidecarValidator.check`).
- **A cost that grows with the shard,** so with N: the further 1.5 ms at 10⁶.

## 3. Options

**Step 0, before any option: measure a shard read.** Time its parts (the existence check, the XMI load, the
validation) on a tiny shard and on one of 4,000 IDs. If validation or resource setup is most of the fixed cost, it
can be cut for every sidecar read at once, which helps every option below and the reads H2's other cells make.

**Step 0, measured in part** (2026-12-14, [raw data](results/raw/2026-12-14-a41a287-shard-read-cost/README.md)):
whole reads, not their parts. The first read of a shard in a manager, once Java has compiled the code, median of
128 shards:

| Model | Catalog shard | Location-index shard |
|---|---|---|
| 10⁵ objects, partitions of 89 | 0.4 KB: 0.12 to 0.27 ms | 3.7 KB: 0.21 to 0.37 ms |
| 10⁶ objects, partitions of 89 | 2.9 KB: 0.13 to 0.24 ms | 37 KB: 0.71 to 0.79 ms |
| 10⁶ objects, partitions of 10 | 22 KB: 0.39 to 0.45 ms | 55 KB: 1.6 to 2.4 ms |

The fixed cost is 0.1 to 0.3 ms a read; at 10⁶ objects most of a location-index read is its size, which is what A
removes. So A is the first option to take; how the fixed cost splits between opening, parsing and validating is
still to be timed, and matters for C and for reads of small shards. In a fresh JVM, before Java has compiled it, a
read costs several times as much (2.4 and 3.0 ms in the last model).

**A. More, smaller shards for the location index.** Hash its keys over 4,096 shards instead of 256 (three hex
digits). A shard then holds about N / 4,096 IDs, some 250 at 10⁶.

- **Effect:** removes the check's growth with N; the fixed cost per read stays. It also shrinks what a save
  *writes* to the index: a structural add (change kind S) adds an object to its partition's entry, and the shard
  holding it is rewritten whole. Sidecar bytes are 76% of what S writes at 10⁶, and this is the likely bulk of them;
  the runs do not say which sidecar each byte went to.
- **Correctness:** unchanged. The same entries, in more files; the check, and what it relies on, as they are.
- **Costs:** 16× the files for that sidecar, though only those holding an entry exist. The reverse map, built on the
  first lookup of an object whose proxy is out of date, reads every shard: 4,096 reads instead of 256, once a
  session. On an object store, as many more requests for that build.
- **Migration:** a store's existing index is read through the old 256-shard layout once and rewritten in the new one,
  as ADR 0017's lazy migration did for the format. The store's marker records the layout.
- **Open:** whether the reverse-reference index, whose shards grow with references (H2's X and O bytes written),
  gets the same treatment; and whether the count is fixed or chosen per store from its size.
- **Tested in a scratch build** (2026-12-14, [raw
  data](results/raw/2026-12-14-42be5e4-t1-location-shards/README.md)), with 4,096 location-index shards:

  | | 256 shards | 4,096 shards |
  |---|--:|--:|
  | Save one change, 10⁴ objects | 3.64 ms | 3.68 ms |
  | Save one change, 10⁶ objects | 6.43 ms | 5.11 ms |
  | Growth in save time, 10⁴ to 10⁶ | +2.79 ms | +1.43 ms |
  | p95 read, 10 objects a partition, 10⁶ objects | 13.6 ms | 9.5 ms |
  | Read phase, 10⁶ objects | 676 ms | 474 ms |
  | Read phase, 10⁴ objects | 260 ms | 326 ms |

  At 10⁶ objects A helps, though less than predicted: the save's growth with N halves rather than vanishing, which
  points at the save's other reads (the reverse-reference index stayed at 256 shards). At 10⁴ it costs: with each
  partition in a shard of its own, a working set reads more shards, each paying the fixed cost. So a fixed 4,096 is
  not the right A; a count chosen per store from its size is.

**B. An entry readable without parsing its shard.** Store each partition's object list where it can be read alone:
a file of its own beside the partition's, or a shard format with an offset table.

- **Effect:** a lookup costs one small read whatever the model's size, and may remove most of the fixed cost too.
- **Correctness:** unchanged, as A.
- **Costs:** a file per partition doubles the store's files and makes every partition save write two files, which
  the save's failure handling must then order (ADR 0012's save before and after). An offset table is a new format
  for one sidecar, against ADR 0017's choice of XMI for all of them.

**C. Skip the check when nothing can have moved.** Keep, in each partition's catalog entry, the model's count of
departures (objects that have left a partition) as of that partition's last save, and the count itself in the
model's entry. A save whose partition records the current count, in a session that has moved nothing, writes its
references as they stand: every one was current when the file was written, and nothing has left a partition since.
Otherwise it checks as today.

- **Effect:** in a model where nothing moves, no location read at all. The save already reads its partition's
  catalog entry; the model's entry would be read once a session. This is the only option that removes the fixed
  cost.
- **Correctness:** this is where it is hard. Sidecar shards merge on write so that two sessions keep each other's
  entries, and a count two sessions raise together must not merge into one raise. Getting that wrong writes a stale
  reference and calls it current. It would need its own argument, and the two-session equivalence harness.
- **Costs:** a write to the model's catalog entry on every save that moves an object.

| | Step 0 | A | B | C |
|---|---|---|---|---|
| Removes the growth with N | no | yes | yes | in models without moves |
| Removes the fixed cost | in part, perhaps | no | in part | in models without moves |
| Also shrinks H2's sidecar writes | no | yes, for the index it shards | yes | no |
| Correctness argument | unchanged | unchanged | unchanged | new |
| Store format | unchanged | shard layout, migrated | new files or format | new catalog fields |

## 4. Recommendation and how it would be tested

Step 0 first: it is a measurement, and its answer may move the fixed cost for every sidecar. Its whole-read part is
done, and points to A. A fixed 4,096, tested in a scratch build, helps large models and slows small ones (option A,
above), so A should choose the count per store from its size, and B, which cuts a lookup's size without adding
reads, is worth weighing against it. Then A for the location
index, as a change of its own. It leaves the check's argument untouched, removes the save's growth with N in this
cell, and cuts the sidecar writes behind H2's bytes-written result for structural adds. Whether the reverse-reference
index follows is decided on step 0's and A's numbers. C, if the fixed cost still matters after both, as a proposal of
its own.

Each change would pass:

- the full suites, plain and under EMF Transaction, and the regression cases;
- a migration test: a store written with 256 location shards opens, reads every entry, and is rewritten in the new
  layout, including a migration a failed write interrupts;
- the full-profile equivalence gate, since the sidecars' layout is part of what it checks;
- this follow-up's cell again, and H2's bytes-written cells (S, X, O at k = 1), as exploratory runs. The confirmatory
  results stand as measured on 2.0.1; a fixed release is measured afresh, not substituted.

**Open for the decision:**

1. Whether to take step 0 and A, in that order.
2. The shard count, fixed (4,096) or per store.
3. Whether the change is a minor release (the old layout still opens, and is migrated) or waits for a major one.
