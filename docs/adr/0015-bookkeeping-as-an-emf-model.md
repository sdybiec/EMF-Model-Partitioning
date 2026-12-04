# 0015 — Tessera's partition bookkeeping as an EMF model

**Status:** Proposed · **Spec:** §6.4, §7.3, §9.4

## Context

Tessera keeps state about its partitions at three scales:

| Scale | What | How it is kept today |
|---|---|---|
| Per model and per partition (thousands) | the registry (L6); each partition's lifecycle state; the catalog (L8); queued deletes (L10), with the partition a merge moved content into; pins, counted holds and structural holds; the LRU order; containing-partition hints (L9) | Java maps in `PartitionRegistry`, `DefaultPartition`, `PartitionPersistence`, `DefaultPartitionManager` and `DefaultEvictionManager`; sharded `.properties` sidecars ([ADR 0009](0009-sharded-sidecars.md)) |
| Per object (up to millions) | the reverse-reference index (L7), the location index (L12), the ID maps (L3) | compact maps and sharded sidecars |
| Change | a repartition plan (`Repartition`); the undo history | plain Java objects; EMF change descriptions for undo |

This model grew one case at a time. The [design review](../research/design-review.md) counted nine location records,
later twelve, and ten mechanisms that keep a partition from eviction. Most of the drift findings were these records
disagreeing with one another. Each lever since then has removed a record by deriving it instead of maintaining it:
L5, L12, and then L4. What is still kept in step by hand is mostly the partition-level state:
- **Both ends of each relationship are written separately.** A partition and its model; a queued delete and the
  partition a merge moved its content into; a partition and the one that holds a proxy for its root.
- **The registry's three maps** (by id, by resource, by root) must agree, and `PartitionRegistry` exists to keep them
  agreeing.
- **The rules are hand-written checks.** `PartitionInvariants` states them (R1–R9, S1–S3) and checks them after the
  fact.
- **A plan that fails part way** can leave these records half-changed: nothing undoes the bookkeeping steps that
  already ran.

EMF already provides what this hand-kept state lacks: opposite references kept consistent by the framework,
containment that ties lifetimes together, a validation framework for constraints, and change recording that can
reverse a set of changes. Tessera's users already depend on EMF, and the project already generates EMF code with
ModelForge (`-Pcodegen`).

## Options considered

1. **Keep the Java maps** and go on removing records by deriving them. That is cheap, and has worked for L4, L5 and
   L12, but it does nothing for the partition-level records that cannot be derived.
2. **An in-memory Ecore model of the partition-level state** (this proposal).
3. **Persist that model in place of the sidecars**, as XMI or EMF's binary format. This gives one schema, versioned
   by namespace URI. But it breaks the stored format of existing models. It would mean rebuilding the sidecars'
   sharding, their merge-on-write and their conditional writes across sessions. And the per-object indexes would be
   very large as XMI.
4. **Model the plan as an EMF change description.** A `Repartition` describes a change, and EMF has a model of that:
   `ChangeDescription`. But a plan's steps touch resources and files as well as objects, so only part of a plan
   fits.
5. **Let Tessera partition its own bookkeeping.** This is circular: the bookkeeping would need itself in order to
   load.
6. **An embedded transactional store** (SQLite, H2) for the records. It offers atomic updates and queries, but adds a
   dependency, a second stored format beside the model, and a second consistency model to reconcile with the
   partition files.

## Decision (proposed)

**Model the partition-level state in Ecore, held in memory, in place of the Java maps that hold it today.**

- **The metamodel** is a small Ecore package in the library: `tessera-bookkeeping.ecore`, with its genmodel. The code
  is generated with ModelForge, as the tutorial's model is, and checked in. A sketch:
  - `Bookkeeping`, one per manager, contains its `Model`s and the `QueuedDelete`s.
  - `Model` has an `id`, a `root` partition, and contains its `Partition`s (opposite `Partition.model`).
  - `Partition` has:
    - an `id`, the EMF ID attribute, so finding a partition by ID is EMF's ID lookup;
    - its `state`, as an `EEnum` of today's `PartitionState`, with the transitions as a constraint;
    - `containedIn`, the partition that holds a proxy for its root, with opposite `contains`. This replaces the
      hint map L9.
  - `QueuedDelete` has the partition's `id`, its `model`, the stored copy's `token`, and `mergedInto`, a reference
    to the partition that took in its content.
  - `Residency`, one per eviction manager, has the LRU order as an ordered reference list, and the pins and holds
    as references and counts on each partition.
- **It replaces the Java state; it does not mirror it.** A mirror would add a thirteenth record. `Partition`, the
  public interface, stays. `DefaultPartition` becomes a facade over the model object, or the generated class
  implements the interface.
- **It lives in a resource set of its own, never the managed one.** Tessera's adapters and maintenance would
  otherwise see its changes. Under EMF Transaction, the editing domain's recorder would see them too, and bookkeeping
  would land in the user's undo history. It is outside every editing domain.
- **The rules become constraints.** The rules about the bookkeeping alone become EMF constraints, checked by EMF's
  `Diagnostician` through an `EValidator` registered for the package:
  - the lifecycle transitions;
  - the eviction accounting (R6);
  - that nothing is left over (R7);
  - the catalog side of R4.

  Rules that also read the managed model, such as R1–R3, R5 and S2, stay in `PartitionInvariants`, which then reads
  the bookkeeping from the model.
- **A plan is all-or-nothing for the bookkeeping.** `Repartitioner.apply` records the bookkeeping's changes with an
  EMF `ChangeRecorder`. If a step fails, the recorded changes are applied in reverse, and the bookkeeping is as it
  was before the plan. A plan's irreversible steps, its file deletes and store writes, run last, after the
  bookkeeping is settled. A failure in one of them is reported as it is today.
- **The stored format does not change.** The sidecars stay as they are. If the model is ever loaded from and saved to
  them, that is done through a custom `Resource` that reads and writes today's sharded `.properties` files (option 3's
  middle way), as a decision of its own.
- **Out of scope:**
  - the per-object indexes (L3, L7, L12), which stay compact maps;
  - the undo history;
  - the plan itself (option 4), which may be worth its own record later, for `apply`'s plan alone.

## Consequences

- **Fewer hand-kept pairs.** EMF keeps opposite ends consistent and containment ties lifetimes together. Removing a
  model takes its partitions with it, and a partition that is deleted leaves no dangling `mergedInto` or `containedIn`
  that the code must clear.
- **The registry becomes lookups over one structure.** By id, through EMF's ID lookup. By resource and by root,
  through small indexes kept current by an adapter on the bookkeeping model, in one place.
- **Bookkeeping a failed plan leaves behind is undone.** This is new: today a plan that fails part way leaves the
  records it already changed.
- **Care is needed with references to managed objects.** Today the registry holds a partition's root object weakly,
  because an unloaded root still holds its whole unloaded tree. A model reference to the managed root or resource
  would hold it strongly. These references must be transient, cleared on unload, or kept as URIs and IDs instead of
  objects.
- **Threading is unchanged.** Under the thread contract ([ADR 0013](0013-one-thread-at-a-time.md)), one thread uses a
  manager at a time, so the model needs no locking of its own. The unload's write of L9 runs without the manager's
  lock today. It must keep running on the thread that holds the operation, or it must stay outside the model.
- **Costs:**
  - EMF's reflection and notification overhead on every bookkeeping write, at thousands of objects, not millions;
  - a generated package in the published jar;
  - a metamodel to version.
- **How it would be accepted.** As section 7 of the design review asks of every redesign:
  - **A prototype as a second Tessera arm** in the equivalence harness, beside the current one. It must pass the
    property and depth 3 in every cell, plain and EMF Transaction.
  - **Then measured, as the levers were:** the records and mechanisms it removes, and the lines of code. Also the
    time and heap it adds in the cold-start and update-save scenarios, plain and EMF Transaction. These are reported,
    not assumed.
  - **If accepted**, a new record that replaces this proposal states the decision as built, with its numbers.
