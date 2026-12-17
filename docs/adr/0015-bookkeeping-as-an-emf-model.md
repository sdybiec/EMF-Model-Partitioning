# 0015 — Tessera's partition bookkeeping as an EMF model

**Status:** Superseded by [0016](0016-bookkeeping-is-an-emf-model.md), which accepts it as built (2026-12-06) · **Spec:** §6.4, §7.3, §9.4 · **Revised** 2026-12-04 with measurements
([bookkeeping formats](../research/bookkeeping-formats.md)), and 2026-12-05 as the prototype builds it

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
   by namespace URI, and files EMF's tools can read. It breaks the stored format of existing models.

    **Measured** ([bookkeeping formats](../research/bookkeeping-formats.md)): the three sidecars' records, as Tessera
    wrote them for models of up to 10⁶ objects and 45,458 partitions, stored as an EMF model in each format.

    - **One resource is out.** In either format, every lookup and every save costs the whole file: 0.2 to 0.6 s at
      10⁶ objects. That is what [ADR 0009](0009-sharded-sidecars.md) removed by sharding.
    - **Sharded by key as today, it is close to today's cost.** Every EMF format is under 3 ms a point read or point
      write, against today's 0.1 to 0.5 ms. With the object IDs held as one string per partition, XMI is 1.1 to
      3.3 times today's, the same size on disk within 4%, and the same heap.
    - **The per-object indexes are large only as many-valued attributes.** Then XMI is 3.8 times today's bytes, and a
      `String` per object ID holds up to five times today's heap once everything is read. EMF's binary format is
      today's size on disk.

    So it is feasible, sharded and one record per partition, with the IDs as strings or in binary. What it still
    costs is a migration of the stored format, and today's merge on write redone by record ID. Conditional writes
    are per file, and carry over. The alternatives for storing it, with this option's measurements, are weighed in
    [section 17 of the design review](../research/design-review.md#17-persisting-the-bookkeeping-in-an-emf-format-2026-12-05).

4. **Model the plan as an EMF change description.** A `Repartition` describes a change, and EMF has a model of that:
   `ChangeDescription`. But a plan's steps touch resources and files as well as objects, so only part of a plan
   fits.
5. **Let Tessera partition its own bookkeeping.** At first sight circular: the bookkeeping would need bookkeeping of
   its own. But the recursion has a base case, as Ecore's does, which is described in Ecore and bootstrapped by its
   generated `EcorePackage`. An inner manager, over a resource set of its own, can hold the bookkeeping model with no
   records about itself, if:
    - **records are placed by key and never move.** A partition's record goes to the shard its ID hashes to, as
      today's sidecars shard. Where a record is can be computed, so the inner manager needs no location index, and
      with nothing ever re-homed, no reverse index;
    - **references between records stay EMF references** across shards. Proxy URIs are self-describing
      ([ADR 0005](0005-self-describing-proxy-uris.md)): they name the shard and the record's ID, and resolve without a
      catalog. Deleting a record leaves the few references to it (`mergedInto`, `containedIn`) findable from their
      referrers' own fields;
    - **every shard belongs to one model**, so the inner manager's catalog is a constant.

    What it would gain is memory bounded by the working set. Today a sidecar keeps every shard it has read, which is
    why Tessera's metadata grows with the model once warm (workstream 4). Loaded and evicted under a budget, the
    bookkeeping would be held only as far as it is used. The bookkeeping would also be stored as the partitions are:
    the same store and the same conditional writes (the save does not use the manifest commit of
    [ADR 0007](0007-manifest-single-cas-commit.md); noted 2026-12-17).
    The measurements of option 3 are the costs of the inner manager's shards. What it needs worked out:

    - the inner manager's loads must not re-enter the outer manager;
    - the inner manager has a budget of its own;
    - the order of the two managers' writes in one commit;
    - merge on write by record ID.

    It builds on option 2, and is worth its own prototype once that is built.

6. **An embedded transactional store** (SQLite, H2) for the records. It offers atomic updates and queries, but adds a
   dependency, a second stored format beside the model, and a second consistency model to reconcile with the
   partition files.

## Decision (proposed)

**Model the partition-level state in Ecore, held in memory, in place of the Java maps that hold it today.**

- **The metamodel** is a small Ecore package in the library: `tessera-bookkeeping.ecore`, with its genmodel. The code
  is generated with ModelForge, as the tutorial's model is, and checked in. As the prototype builds it:
    - `Bookkeeping`, one per manager, contains a `PartitionRecord` for each partition ID it knows of: one registered,
      or one a hint or a queued delete names. It lists the registered ones in the order registered. It also holds the
      eviction manager's open operations and suspensions, and the partitions a structural move holds.
    - `Model` has an `id`, its `partitions` (opposite `PartitionRecord.model`) and its `root` partition. It goes with
      its last partition. The first sketch had a model contain its partitions; but a record also exists for an ID
      that only a hint or a queued delete names, whose model is not known, so the bookkeeping contains the records.
      Models are in a resource of their own, since a model's ID is its root partition's.
    - `PartitionRecord` has:
        - an `id`, the EMF ID attribute, so finding a partition by ID is EMF's ID lookup;
        - its `state`, as an `EEnum` of today's `PartitionState`, its store token and its version;
        - its `root` object, a transient attribute: the root while loaded, and once unloaded the small proxy that
          stands for it, never the unloaded tree;
        - `containedIn`, the partition that holds a proxy for its root, with opposite `contains`. This replaces the
          hint map L9;
        - its pin, and its count of holds.
    - `QueuedDelete` has the partition's `id`, its `model`, the stored copy's `token`, and `mergedInto`, a reference
      to the partition that took in its content.
    - The LRU order is not in the model: eviction touches it on every access, and moving an element of an `EList` is
      linear in the list. It stays a transient Java structure, as today.
- **It replaces the Java state; it does not mirror it.** A mirror would add a thirteenth record. `Partition`, the
  public interface, stays. `DefaultPartition` is a facade. Its identity, its ID, model ID and resource, is its own
  and never changes. What changes is in its cell (`PartitionCell`): plain fields under the maps, its record under
  the EMF model. Registering a partition moves its values into its record, which from then on alone holds them.
- **The eviction manager's marks go through a seam of its own.** The pins, holds and open scopes are kept by
  `DefaultEvictionManager`, the default implementation of the public `EvictionManager` SPI, which the fair and
  weighted managers extend. It reads and writes them only through `EvictionMarks`, in the eviction package. It keeps
  them in memory unless the partition manager it is installed in gives it the bookkeeping's, as it gives it its saver
  and eviction gate. So the SPI does not depend on core's bookkeeping.
- **It lives in a resource set of its own, never the managed one.** Tessera's adapters and maintenance would
  otherwise see its changes. Under EMF Transaction, the editing domain's recorder would see them too, and bookkeeping
  would land in the user's undo history. It is outside every editing domain.
- **The rules become constraints.** The rules about the bookkeeping alone become EMF constraints, checked by EMF's
  `Diagnostician` through an `EValidator` for the package, in a registry of its own rather than EMF's global one. It
  extends EMF's `EObjectValidator`, so EMF's own constraints, such as paired opposites, are checked too:
    - the lifecycle: a registered partition is new, loaded or evicted, and loaded exactly when its state says so
      (R10). A transition is checked where it is made, as today;
    - the eviction accounting (R6);
    - that nothing is left over (R7);
    - the catalog side of R4.

    Rules that also read the managed model, such as R1–R3, R5 and S2, stay in `PartitionInvariants`, which then reads
    the bookkeeping from the model. R6 compares the model with the eviction manager's resident set, which the check is
    given in its context.

- **A plan reads first, and changes last** (revised 2026-12-05). This proposal first made a plan all-or-nothing for
  the bookkeeping: `Repartitioner.apply` would record the bookkeeping's changes with an EMF `ChangeRecorder`, and
  apply them in reverse if a step failed. Failed reads then showed that a plan failing part way left the model half
  changed, not only the bookkeeping ([finding 51](../research/experiment-plan.md#findings)), which no recorder over
  the bookkeeping would undo. A plan now reads everything it needs before it changes anything, and its file deletes
  and store writes run last. So no recorder is built: what it would still undo is a failure in the plan's own code.
  It stays an option if one shows that it is needed.
- **The stored format does not change.** The sidecars stay as they are. If the model is ever loaded from and saved to
  them, that is done through a custom `Resource` that reads and writes today's sharded `.properties` files (option 3's
  middle way), as a decision of its own. If it is ever persisted in an EMF format instead, the measurements of
  option 3 say how: sharded by key, one record per partition, with the per-object IDs as strings or in binary.
- **Generating the model:**
    - **Generated, not dynamic, once the metamodel settles.** On the tutorial's metamodel, a dynamic object took 43%
      more heap than a generated one (82 against 58 bytes a `Book`), and reads through `eGet` took about 1.5 times as
      long ([measured](../research/bookkeeping-formats.md#dynamic-emf-against-generated-classes)). Generated typed
      getters skip the reflective call. A prototype can start dynamic while the metamodel changes. Generated since
      2026-12-05, once the rest of the state had moved in.
    - **How values are modelled matters more than either.** In option 3's measurements, a `String` per object ID cost
      up to five times the heap of one string per partition. The bookkeeping holds no per-object values, but a list
      with thousands of elements is modelled with the same care.
    - **Lookups by ID** use the resource's intrinsic-ID map, which EMF keeps current as objects are attached and
      detached. A lookup that misses the map still scans the whole resource (`ResourceImpl.getEObjectByID`), and the
      bookkeeping misses often: a partition not registered, and a URI not queued for delete, which the delete guard
      asks of every load. So the resource answers from the map alone.
    - **Large lists are non-unique** where the code ensures uniqueness. A unique list checks every add against all its
      elements. Containment lists are exempt: their check is the container.
    - **Notifications stay on.** A `ChangeRecorder`, if one is ever needed, depends on them, so the genmodel's
      notification suppression is not used. Without an adapter, a notification costs a flag check.
      Opposite ends are kept by the generated inverse handling, not by notifications.
    - **The generated code is internal:** `com.humanfactor.emf.partitioning.internal.bookkeeping`, interfaces
      suppressed, left out of the published Javadoc, and never hand-edited. Its package registers itself in EMF's
      global package registry on first use. That is harmless, and visible to applications.
    - **A record is not itself a partition's cell.** The generated class is in its own package, and core's
      `PartitionCell` and `PartitionState` are not public, so a small `RecordCell` in core wraps each registered
      record: 24 bytes a partition.
    - **No drift.** `BookkeepingGenerationTest` generates the code again with ModelForge's engine, in a class loader
      of its own, and fails if a file differs from what is checked in, so the two cannot drift.
- **Out of scope:**
    - the per-object indexes (L3, L7, L12), which stay compact maps;
    - the undo history;
    - the plan itself (option 4), which may be worth its own record later, for `apply`'s plan alone.

## Consequences

- **Fewer hand-kept pairs.** EMF keeps opposite ends consistent: a partition and its model, a hint's two ends. A
  model goes with its last partition, and a record that nothing names any more is removed with its references.
- **The registry becomes lookups over one structure.** By id, through EMF's ID lookup. By resource and by root,
  through small Java indexes the bookkeeping keeps beside the model, in one place.
- **A failed plan leaves nothing half changed**, because it reads first and changes last, not because a recorder
  undoes it.
- **Care is needed with references to managed objects.** Today the registry holds a partition's root object weakly,
  because an unloaded root still holds its whole unloaded tree. A model reference to the managed root or resource
  would hold it strongly. These references must be transient, cleared on unload, or kept as URIs and IDs instead of
  objects.
- **Threading is unchanged.** Under the thread contract ([ADR 0013](0013-one-thread-at-a-time.md)), one thread uses a
  manager at a time. But the unload's write of L9 runs without the manager's lock, and an EMF model, unlike the
  concurrent map it replaces, is not safe to change from two threads. The prototype synchronizes each bookkeeping
  call; an uncontended lock costs little beside a call's work. A partition's cell takes the bookkeeping's lock too,
  always after the partition's own, and the eviction manager's lock comes before both.
- **Costs:**
    - EMF's overhead on every bookkeeping read and write, at thousands of objects, not millions: with generated code,
      reads and writes through typed accessors, and notifications that cost a flag check, since nothing listens;
    - a generated package in the published jar;
    - a metamodel to version.
- **How it would be accepted.** As section 7 of the design review asks of every redesign:
    - **First, a seam, with no change in behaviour.** Done: the registry (L6), the containing-partition hints (L9)
      and the queued deletes (L10) are read and written only through an internal `Bookkeeping` interface. Today's
      maps (`MapBookkeeping`) were its first implementation. A partition's own lifecycle state stays on
      `DefaultPartition`, the facade this decision keeps.
    - **Then an EMF implementation behind it.** Done: `EmfBookkeeping`, dynamic EMF on `tessera-bookkeeping.ecore`
      in a resource set of its own. An internal switch, `-Dtessera.bookkeeping=emf`, selects it, so that every test
      can run under it. Its records are registered partitions, and IDs a hint or a queued delete names; the hints
      are the opposites `containedIn` and `contains`, and `mergedInto` is a reference. The lookups by resource and by
      root stay Java indexes. Not yet the `EValidator`: the rules given to it above are about records still outside
      the model (the lifecycle state, the eviction counts, the catalog), and the registry's own consistency is R1,
      checked through the seam. It comes with the first of those records to move in.
    - **A prototype as a second Tessera arm** in the equivalence harness, beside the current one. It must pass the
      property and depth 3 in every cell, plain and EMF Transaction. Done: the bookkeeping is a dimension of the
      harness's cells (`MAP_BOOKKEEPING`, `EMF_BOOKKEEPING`), which the property draws in every run, and the
      exhaustive sequences have a cell on the EMF model. Depth 3 passed in all 16 cells under it, with the same
      sequences and failed writes as the maps.
    - **How a plan fails part way, measured before the next step.** The decision makes a plan all-or-nothing for
      the bookkeeping by recording its changes and reversing them. Before building that, the harness was given
      failed reads (`FAULT_READ`), since the steps of a plan that can fail part way are mostly reads: sidecar
      shards, and the partitions that refer to what moves. Plans that failed reading left the model, not only the
      bookkeeping, half changed ([finding 51](../research/experiment-plan.md#findings)), which no recorder over
      the bookkeeping would have undone. So a plan now reads everything it needs first, and only then changes
      anything:

        - the sidecar entries of the partitions involved, and the whole reverse-reference and location indexes
          if it re-homes objects (read once: the sidecars keep the shards they have read);
        - the partitions that refer to what moves, loaded and held, which can take the load past the budget
          while the plan runs;
        - a reload's bytes, read before anything is unloaded.

      A plan that stops before changing anything changes nothing, and puts back the maintenance it took. Its
      writes and deletes already ran last. With every read failed in turn, depth 2 is clean in the four default
      cells of the exhaustive sequences, the EMF model's among them. What the recorder would still undo is a
      failure in the plan's own code, not in storage.
    - **Then measured, as the levers were:** the records and mechanisms it removes, and the lines of code. Also the
      time and heap it adds in the cold-start and update-save scenarios, plain and EMF Transaction. These are reported,
      not assumed. The time and heap of the prototype as it stands are measured
      ([design review, section 16](../research/design-review.md#16-what-the-emf-bookkeeping-costs-2026-12-05)):

        - after a cold open, 120–130 bytes more heap per partition: 7% of what Tessera retains, 5% with the root
          hub and 14% with the sharded one at 10⁶ objects;
        - opening, within ±4% pooled, but up to 2–3 µs per partition longer in some of the largest models;
        - the update and the save, no difference, within ±4% pooled;
        - the same plain and under EMF Transaction.

      That is dynamic EMF, holding the registry, the hints and the queued deletes only. It was measured before the
      rest of the state moved in.

      Measured again (2026-12-05) with all the state below in the model, on the generated code, in all five
      performance scenarios, with fewer forks
      ([design review, section 19](../research/design-review.md#19-the-generated-bookkeeping-with-all-its-state-measured-2026-12-05)):

        - no measurable time cost: every pooled ratio is between 1.00 and 1.03, its interval including 1, in
          opening, reading, eviction under a budget, the read mix, and the update and save;
        - after a cold open, 80–95 bytes more heap per partition, 5.6% pooled, down from the prototype's 7.2%:
          generated classes save more than the moved state adds; 3.5–3.9% after reads;
        - under an eviction budget, 0.1–0.2% more heap after the reads. (The heap the reads retained had shown 1%
          less: the model makes its records at open, before that scenario's first reading.)
        - the same plain and under EMF Transaction;
        - in code, 765 hand-written lines and 1,635 generated ones, against the 180 of the maps they would
          replace. In return the bookkeeping's own rules become EMF constraints.
    - **Then the rest of the state.** Done (2026-12-05), after the cost above was judged acceptable:
        - each partition's state, root, store token and version, in its record, which is its `DefaultPartition`'s
          cell;
        - `Model`, with its partitions and root;
        - the eviction manager's pins, holds and open scopes, through `EvictionMarks`;
        - the `EValidator`, with R10, R6, R7 and the catalog's side of R4, which `PartitionInvariants` uses under
          the EMF model.

      Outside it are only the LRU order, the lookups by resource and by root, the catalog (a sidecar), and the
      per-object indexes. The lines of code are counted, with the time and heap, in
      [section 19](../research/design-review.md#19-the-generated-bookkeeping-with-all-its-state-measured-2026-12-05).
    - **Then generated.** Done (2026-12-05): the code is generated by ModelForge (`-Pcodegen`), with the
      genmodel beside the `.ecore`, and `EmfBookkeeping` uses its typed classes. The `.ecore` is no longer read at
      run time. The time and heap are measured on the generated code, which is what would ship (above).
    - **If accepted**, a new record that replaces this proposal states the decision as built, with its numbers.
    - **Then documented.** Once the decision is made, a conceptual reference page, "How Tessera manages
      partitions", describes the data model, the state model, the storage and the rules, with diagrams generated
      from the code. The plan, and why it waits for this decision, is
      [section 18 of the design review](../research/design-review.md#18-documenting-how-partitions-are-managed-proposal-2026-12-05).
