# Batch jobs under an eviction budget

For **developers** writing imports, migrations and transformations that run without a UI over a model larger than
memory. With an eviction budget, Tessera keeps only some partitions loaded, but two things decide whether a batch job
stays inside it: when new objects become partitions, and how long changed partitions stay loaded. This page shows an
import and a transformation that stay bounded, and what happens when they are written the obvious way.

The examples are `BatchJobExampleTest`: a library whose branches are partitions, a budget of 4 partitions, an import
of 120 branches (1,200 books), and a transformation that renames every book. Each test measures the partitions loaded
and the objects in loaded resources while the job runs.

## What bounds a batch job

- **New objects become partitions when they are saved.** Until then, an object added under a fragmenting containment
  stays in the resource of the object that contains it, and eviction cannot let it go. A job that adds a lot must
  save as it goes.
- **A changed partition stays loaded until its operation ends.** Inside `manager.operation()`, eviction lets go only
  of partitions the operation has not changed, so that a change is never saved half way. When the operation closes,
  the pass saves what it changed, if it has to make room, and evicts it. A job that changes a lot must use many
  operations, not one.
- **An object kept across operations may be evicted.** After that, the job's reference to it is a dead copy. A job
  that writes to the same object in every batch holds it with `manager.hold`.

The configuration guide has the rules in full:
[changed partitions leave memory only between operations](configuration-guide.md#1-bounding-in-memory-footprint).

## An import

Each batch of records is one operation, and the job saves after each batch. The index book that every batch links
to is held for the whole job:

<!-- snippet: ../src/test/java/com/humanfactor/emf/partitioning/batch/BatchJobExampleTest.java#batch-import -->
```java
try (DefaultEvictionManager.Hold held = manager.hold(index)) { // written in every batch: keep it live
    for (int start = 0; start < BRANCHES; start += BATCH) {
        try (DefaultEvictionManager.Operation operation = manager.operation()) {
            for (int record = start; record < Math.min(BRANCHES, start + BATCH); record++) {
                EObject branch = read(record);
                mm.add(library, mm.branches, branch);
                mm.add(index, mm.relatedBooks, firstBook(branch));
            }
        }
        manager.save(); // the batch's branches become partitions, which eviction can then let go
    }
}
manager.save();
```

| The import | Peak partitions loaded | Peak objects in memory |
|---|---|---|
| Saves after each batch of 10 branches | 4, the budget | under 300: about one batch, and the library's list of branches |
| Saves only at the end, in the same batches | 2 | all 1,560 or so: every imported object, in the library's resource |

Saved only at the end, the import loads few partitions because there are none yet: everything it adds is in the
root's resource until the save makes the partitions. The operations alone do not bound it.

**Why the hold.** The index book is in the Reference branch, which the job only writes to. Without the hold, eviction
lets that branch go between batches, and `index` becomes a dead copy. Tessera rejects a write to a dead copy with
`StaleObjectException`, so the import would fail at the first batch after the eviction. In 2.5.0 a write to a one-way
reference such as `relatedBooks` was not detected, and was lost: without the hold, this import stored the links of its
first batch only, with no error. After 2.5.0 that write throws too. Either way, hold what the job keeps across
operations, or navigate to it again in each one.

## A transformation

A transformation that changes every partition runs one operation for each part of the model, here each branch, and
walks it with `manager.walk`, which lets each partition go as soon as the walk leaves it:

<!-- snippet: ../src/test/java/com/humanfactor/emf/partitioning/batch/BatchJobExampleTest.java#batch-transform -->
```java
int branches = mm.many(library, mm.branches).size();
for (int b = 0; b < branches; b++) {
    try (DefaultEvictionManager.Operation operation = manager.operation()) { // one branch's changes
        EObject branch = mm.many(library, mm.branches).get(b);
        try (PartitionWalk walk = manager.walk(branch)) {
            while (walk.hasNext()) {
                EObject object = walk.next();
                if (object.eClass() == mm.book) {
                    mm.setName(object, mm.getName(object).toUpperCase());
                }
            }
        }
    } // closing it lets the pass save the branch and evict it
}
manager.save();
```

| The transformation | Peak partitions loaded |
|---|---|
| One operation for each branch | 5 at most: the budget, and the branch being changed |
| One operation around a walk of the whole library | 122: every branch it changed, and the root |

In one operation, every partition the walk changes stays loaded until the operation ends, so the walk is bounded but
the job is not. The pass that ends each smaller operation saves the branch, under the default dirty policy
`SAVE_THEN_EVICT`, and evicts it, so the job needs no save of its own until the end.

## Choosing the units

- **An operation is the unit that must not be saved half way.** Make it the smallest piece of work that is
  consistent on its own: a record, a batch of records, a branch. Tessera saves only between operations.
- **Save after each batch of new objects.** The batch size trades memory, one batch in memory at a time, against the
  number of saves.
- **One thread at a time.** Under plain access an operation is a thread's exclusive use of the manager, so a job
  with several threads either takes turns or uses one manager per thread over the same store
  ([ADR 0013](adr/0013-one-thread-at-a-time.md)).
- **Check it with a small budget.** Run the job on a sample with a budget of 2 to 4 partitions, and count what is
  loaded, as the example does: a mistake shows as memory growing with the input.
