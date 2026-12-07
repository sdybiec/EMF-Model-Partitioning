# Architecture — how the pieces collaborate at runtime

The [specification](emf-model-partitioning-spec.md) describes the design statically (what each part
is) and the [code tour](code-tour.md) gives a reading path through the source. This guide is the
**dynamic** companion: sequence diagrams of the handful of flows that matter, showing *who calls whom*
as the framework runs. Read it once to build a mental model, then keep it beside the code tour when
you trace a change. What the flows act on, the records, a partition's lifecycle, the files and the
rules, is in [how Tessera manages partitions](partitions.md).

Each flow lists the [ADRs](adr/) that govern it — the decisions that make the sequence look the way
it does. Method names match `core/DefaultPartitionManager` unless noted.

## The cast

Every diagram draws from this set of runtime actors. `DefaultPartitionManager` is the hub; the rest
are collaborators it owns or is given.

| Alias | Actor | Role |
|---|---|---|
| **Client** | application code | navigates and edits the model with ordinary EMF |
| **Manager** | `DefaultPartitionManager` | the hub — owns the maps, the lock, and the lifecycle |
| **Access** | `ModelAccessStrategy` | wraps reads/writes; supplies the change source and commit boundary ([ADR 0006](adr/0006-one-model-access-seam.md)) |
| **ChangeSource** | `NotificationDeltaSource` | turns EMF notifications into `PartitionDelta`s ([ADR 0001](adr/0001-adapt-on-resolve-maintenance.md), [0002](adr/0002-maintenance-ignores-framework-churn.md)) |
| **Maintenance** | `DefaultMaintenanceCore` | accumulates pending membership changes |
| **Eviction** | `EvictionManager` | bounds resident memory (LRU, opt-in) |
| **Concurrency** | `ConcurrencyController` | version stamps + locks ([ADR 0008](adr/0008-optimistic-cas-no-last-write-wins.md)) |
| **Store** | `PartitionStore` / `ManifestCommit` | persistence + atomic commit ([ADR 0007](adr/0007-manifest-single-cas-commit.md)) |
| **ReverseIndex** | `ReverseReferenceIndex` | persisted inbound-reference map ([ADR 0004](adr/0004-no-global-crossreference-adapter.md)) |
| **ResourceSet** | EMF `ResourceSet` | the object graph + XMI (de)serialization |

Two things hold across *all* flows:

- **The structural lock.** Every manager method that touches the bookkeeping maps or the shared
  `ResourceSet` runs inside `locked(...)` — a re-entrant lock — because one manager may host many
  models across many threads (§10.5). The diagrams omit it for readability; assume it wraps each
  `Client → Manager` call.
- **`enforceMemoryBudget()` is everywhere.** Loads, resolves, saves, and promotes all call it, so an
  [eviction pass](#flow-4-an-eviction-pass) can piggyback on any of the other flows. It is a no-op
  until an `EvictionManager` is installed.

## Component overview

[![Tessera component overview — the manager hub and its collaborators](diagrams/1-component-overview.png)](diagrams/1-component-overview.png)

<details>
<summary>Mermaid source</summary>

```mermaid
%%{init: {"theme":"base","themeVariables":{"primaryColor":"#F5E6C8","primaryBorderColor":"#E8A33D","primaryTextColor":"#2E3440","lineColor":"#7B8494","secondaryColor":"#D8EDEB","tertiaryColor":"#F7F5F0","fontFamily":"Segoe UI, Helvetica, Arial, sans-serif"}}}%%
graph TD
    Client["Application code"] --> Manager["DefaultPartitionManager<br/>(hub · structural lock)"]
    Manager --> Access["ModelAccessStrategy<br/>PLAIN | EMF_TRANSACTION"]
    Access --> ChangeSource["ChangeSource<br/>(notifications → deltas)"]
    ChangeSource --> Maintenance["MaintenanceCore<br/>(pending membership)"]
    Manager --> Maintenance
    Manager --> Eviction["EvictionManager<br/>(LRU, opt-in)"]
    Manager --> Concurrency["ConcurrencyController<br/>(CAS + locks)"]
    Manager --> Store["PartitionStore + ManifestCommit"]
    Manager --> ReverseIndex["ReverseReferenceIndex"]
    Manager --> ResourceSet["EMF ResourceSet<br/>(graph + XMI)"]
    Store -.-> Backend[("Local FS / S3")]
```

</details>

The next five sections trace this graph in motion.

---

## Flow 1: initial partitioning

`partition(monolith)` runs the migration walk (§5), then — and only then — starts observing edits.
The ordering is the whole point: attaching maintenance *after* the migration means the migration's
own containment moves are never mistaken for user edits
([ADR 0002](adr/0002-maintenance-ignores-framework-churn.md)).

[![Flow 1 — initial partitioning sequence diagram](diagrams/2-flow1-partitioning.png)](diagrams/2-flow1-partitioning.png)

<details>
<summary>Mermaid source</summary>

```mermaid
%%{init: {"theme":"base","themeVariables":{"primaryColor":"#F5E6C8","primaryBorderColor":"#E8A33D","primaryTextColor":"#2E3440","lineColor":"#7B8494","secondaryColor":"#D8EDEB","tertiaryColor":"#F7F5F0","fontFamily":"Segoe UI, Helvetica, Arial, sans-serif"}}}%%
sequenceDiagram
    autonumber
    participant Client
    participant Manager
    participant Access
    participant ResourceSet
    participant Store
    participant ChangeSource
    participant Maintenance

    Client->>Manager: partition(monolith)
    Manager->>Access: write(migration)
    activate Access
    Note over Manager: materializePartition(root)
    loop each fragmenting child (recursive)
        Manager->>ResourceSet: create partition resource
        Manager->>ResourceSet: move child (cross-document containment)
    end
    Manager->>Manager: saveAll()
    Manager->>Store: write each partition (+ verifyAndBump)
    Manager->>Store: reverseIndex.save() · catalog.save()
    Manager->>ResourceSet: drop the empty monolith
    Manager->>Manager: enforceMemoryBudget()
    deactivate Access
    Note over Manager,Maintenance: startMaintenance() — AFTER migration
    Manager->>Access: startObserving(resourceSet)
    Access->>ChangeSource: attach as EContentAdapter
    Manager->>ChangeSource: subscribe(Maintenance)
    Manager-->>Client: root Partition
```

</details>

**Invariants in play.** Duplicate fragment-root ids fail fast in `materializePartition` (they would
collide on one file — [ADR 0005](adr/0005-self-describing-proxy-uris.md)). `saveAll` records each
partition's inter-partition targets into the ReverseIndex and its `modelId` into the catalog, so the
model can be re-attached later without walking the tree.

---

## Flow 2: a cold read (lazy resolve)

The client navigates with plain getters. Crossing a partition boundary follows an EMF proxy, which
the manager resolves by loading exactly one file. The load is bracketed so its deserialization
notifications never reach maintenance ([ADR 0002](adr/0002-maintenance-ignores-framework-churn.md)),
and the freshly-loaded partition re-registers itself (§10.5).

[![Flow 2 — cold read (lazy resolve) sequence diagram](diagrams/3-flow2-cold-resolve.png)](diagrams/3-flow2-cold-resolve.png)

<details>
<summary>Mermaid source</summary>

```mermaid
%%{init: {"theme":"base","themeVariables":{"primaryColor":"#F5E6C8","primaryBorderColor":"#E8A33D","primaryTextColor":"#2E3440","lineColor":"#7B8494","secondaryColor":"#D8EDEB","tertiaryColor":"#F7F5F0","fontFamily":"Segoe UI, Helvetica, Arial, sans-serif"}}}%%
sequenceDiagram
    autonumber
    participant Client
    participant ResourceSet
    participant Manager
    participant ChangeSource
    participant Store
    participant Eviction

    Client->>ResourceSet: getBranches().get(i) — follow proxy
    ResourceSet->>Manager: resolve(proxyUri)
    Note over Manager: fragmentRootIdOf(uri) → targetId
    Manager->>ResourceSet: getEObject(proxyUri, resolve=true)
    activate ResourceSet
    ResourceSet->>ResourceSet: Resource.load() [override]
    ResourceSet->>ChangeSource: suspend()
    ResourceSet->>ResourceSet: deserialize XMI (ADD/SET fire — suppressed)
    ResourceSet->>Manager: onPartitionLoaded(resource)
    Note over Manager: register-on-load · setStoreToken · trackResident
    Manager->>Store: versionToken(uri) → CAS baseline
    Manager->>Manager: enforceMemoryBudget()
    Manager->>Eviction: onMemoryPressure() (see Flow 4)
    ResourceSet->>ChangeSource: resume()
    deactivate ResourceSet
    Manager-->>Client: resolved EObject
```

</details>

**Invariants in play.** The change source `resolve()`s to `false`
([ADR 0001](adr/0001-adapt-on-resolve-maintenance.md)), so attaching maintenance never triggered
this load in the first place — only a real navigation did. Refreshing the store token on every load
is what lets a losing writer recover from a conflict by reloading just the contended partition
(see Flow 3 and `refresh(Partition)`).

---

## Flow 3: edit → save → reconcile

Maintenance is two-phase (§6.3). **Phase A** happens eagerly as the client edits: each notification
becomes a delta the core accumulates. **Phase B** happens at the commit boundary (`save()`): the
manager reconciles the accumulated changes into real partitions, then persists.

[![Flow 3 — edit, save, reconcile sequence diagram](diagrams/4-flow3-save-reconcile.png)](diagrams/4-flow3-save-reconcile.png)

<details>
<summary>Mermaid source</summary>

```mermaid
%%{init: {"theme":"base","themeVariables":{"primaryColor":"#F5E6C8","primaryBorderColor":"#E8A33D","primaryTextColor":"#2E3440","lineColor":"#7B8494","secondaryColor":"#D8EDEB","tertiaryColor":"#F7F5F0","fontFamily":"Segoe UI, Helvetica, Arial, sans-serif"}}}%%
sequenceDiagram
    autonumber
    participant Client
    participant ResourceSet
    participant ChangeSource
    participant Maintenance
    participant Manager
    participant ReverseIndex
    participant Store

    rect rgb(216,237,235)
    Note over Client,Maintenance: Phase A — eager, per edit
    Client->>ResourceSet: system.getBranches().add(newBranch)
    ResourceSet->>ChangeSource: notifyChanged(ADD)
    Note over ChangeSource: normalize() — loaded? not suspended?
    ChangeSource->>Maintenance: onDelta(CONTAINMENT_ADD)
    Note over Maintenance: pendingNewRoots += newBranch
    end

    rect rgb(245,230,200)
    Note over Client,Store: Phase B — at save()
    Client->>Manager: save()
    Manager->>Manager: fireCommitBoundary() → reconcile()
    Note over Manager: drainNewFragmentRoots → materializePartition
    Note over Manager: drainRemovals → deletePartition
    Manager->>ReverseIndex: markInboundReferencesDirty(reparented)
    Manager->>Manager: saveAll()
    loop each dirty, loaded partition
        Manager->>Store: conditional write (ETag CAS) + verifyAndBump
        Manager->>ReverseIndex: setPartitionTargets(id, interPartitionTargets)
    end
    Manager->>Manager: enforceMemoryBudget()
    end
```

</details>

**Invariants in play.** `reconcile` skips proxies and existing roots — a proxy resolved *under
observation* (e.g. re-attach navigation) must not look like a new fragment root. `interPartitionTargets`
traverses non-resolving ([ADR 0003](adr/0003-non-resolving-membership-scans.md)), so a save never
loads cold neighbors. A stale save fails the CAS with a `ConflictException` rather than clobbering
([ADR 0008](adr/0008-optimistic-cas-no-last-write-wins.md)); the caller re-reads via `refresh` and
retries.

---

## Flow 4: an eviction pass

`enforceMemoryBudget()` (reachable from any load, resolve, save, or promote) delegates to the
installed `EvictionManager`. The LRU loop sheds cold, unchanged partitions until resident load is
within budget. Changed partitions leave memory only in the pass that ends an operation (since 2.0):
under `SAVE_THEN_EVICT`, if unchanged partitions were not enough, that pass runs the manager's
`save()` and then evicts, so eviction never writes a partition any other way and nothing is lost.

[![Flow 4 — eviction pass sequence diagram](diagrams/5-flow4-eviction.png)](diagrams/5-flow4-eviction.png)

<details>
<summary>Mermaid source</summary>

```mermaid
%%{init: {"theme":"base","themeVariables":{"primaryColor":"#F5E6C8","primaryBorderColor":"#E8A33D","primaryTextColor":"#2E3440","lineColor":"#7B8494","secondaryColor":"#D8EDEB","tertiaryColor":"#F7F5F0","fontFamily":"Segoe UI, Helvetica, Arial, sans-serif"}}}%%
sequenceDiagram
    autonumber
    participant Manager
    participant Eviction
    participant Store
    participant ResourceSet

    Manager->>Eviction: onMemoryPressure(), or the end of an operation
    loop while residentLoad > budget
        Eviction->>Eviction: firstEvictable() — skip pinned / held / isProtected / changed
        alt no candidate
            Note over Eviction: break — nothing evictable
        else victim found
            Eviction->>ResourceSet: victim.resource().unload() — objects → proxies
        end
    end
    opt end of an operation, still over budget, SAVE_THEN_EVICT
        Eviction->>Manager: saver — save()
        Manager->>Store: maintenance, then each changed partition (ETag CAS)
        alt CAS conflict
            Store-->>Manager: ConflictException
            Note over Eviction: keep them resident — do not discard
        else saved
            Eviction->>ResourceSet: unload the now unchanged partitions, LRU first, to budget
        end
    end
```

</details>

**Invariants in play.** Unloading replaces objects with proxies, so a later access re-resolves
transparently (Flow 2). A dirty partition whose conditional save conflicts is **kept resident**, not
clobbered ([ADR 0007](adr/0007-manifest-single-cas-commit.md), [0008](adr/0008-optimistic-cas-no-last-write-wins.md)).
`isProtected(Partition)` and `sizeOf`/`setSizeEstimator` are the two extension points subclasses
(`FairEvictionManager`, `WeightedEvictionManager`) override — never the LRU loop itself.

---

## Flow 5: structural re-partition (`promoteToPartition`)

Splitting one aggregate into its own partition (§14) is a *framework-initiated* move, not a user
edit — so it holds its operands resident, suspends the change source, preserves ids, and fixes up
referrers through the persisted reverse index. It is also a save, before and after the move
([ADR 0012](adr/0012-split-and-merge-save.md)): the cut changes on a saved model, and the call
returns with the new partition stored. The eviction pass comes last, when the operation ends.

[![Flow 5 — promoteToPartition sequence diagram](diagrams/6-flow5-promote.png)](diagrams/6-flow5-promote.png)

<details>
<summary>Mermaid source</summary>

```mermaid
%%{init: {"theme":"base","themeVariables":{"primaryColor":"#F5E6C8","primaryBorderColor":"#E8A33D","primaryTextColor":"#2E3440","lineColor":"#7B8494","secondaryColor":"#D8EDEB","tertiaryColor":"#F7F5F0","fontFamily":"Segoe UI, Helvetica, Arial, sans-serif"}}}%%
sequenceDiagram
    autonumber
    participant Client
    participant Manager
    participant Eviction
    participant ChangeSource
    participant Access
    participant ResourceSet
    participant ReverseIndex

    Client->>Manager: promoteToPartition(object)
    Note over Manager: refuse inside an open write transaction
    Note over Manager: resolveOperand if proxy
    Manager->>Manager: save — what is unsaved, without the eviction pass
    Manager->>Eviction: holdOperand(source) — pin during the move
    Manager->>ChangeSource: suspend()
    Manager->>Access: write(...)
    activate Access
    Note over Manager: captureIds(target) — ids stable across the move
    Manager->>ResourceSet: materializePartition(target) — new resource
    Manager->>ResourceSet: parentResource.setModified(true) — now references via href
    Manager->>ReverseIndex: updateReferrers(target) — rewrite proxies (loaded & cold)
    deactivate Access
    Manager->>ChangeSource: resume()
    Manager->>Eviction: releaseHeldOperands()
    Manager->>Manager: save — the cut: parent, new partition, sidecars
    Manager->>Eviction: end of the operation — eviction pass
    Manager-->>Client: new Partition, stored
```

</details>

**Invariants in play.** The `suspend`/`resume` bracket is the same one that keeps loads and evictions
out of maintenance ([ADR 0002](adr/0002-maintenance-ignores-framework-churn.md)); without it, a bulk
promote loop feeds its own moves back into reconciliation and, under a budget, never converges (the
original 31-minute hang). Ids are preserved so existing proxy URIs stay valid
([ADR 0005](adr/0005-self-describing-proxy-uris.md)), and `updateReferrers` reaches *unloaded*
referrers through the reverse index rather than a whole-model scan
([ADR 0004](adr/0004-no-global-crossreference-adapter.md)).

---

## Two threads that run through every flow

**The two CAS layers must agree.** Optimistic concurrency lives at two levels: the in-memory version
stamp (`ConcurrencyController.verifyAndBump`) and the store ETag (`If-Match` conditional write /
manifest CAS). `onPartitionLoaded` refreshes the store token on every load, and release/`forget`
resets the version stamp, so a re-attach starts a fresh optimistic epoch. A change to one layer that
forgets the other produces spurious conflicts or missed ones.

**Framework moves are bracketed; user edits are not.** Flows 1, 2, 4, and 5 all mutate the graph, but
they suspend the change source (or run before maintenance is attached, or fire on an unloaded
resource) so maintenance sees *only* the edits in Flow 3's Phase A. This single discipline is what
keeps reconciliation bounded — it is the most important thing to preserve when you add a new flow.

## See also

- [Code tour](code-tour.md) — the reading path these flows correspond to, with entry-point line
  references and breakpoint suggestions.
- [ADRs](adr/) — the rationale behind each decision the diagrams embody.
- [Specification](emf-model-partitioning-spec.md) §3 (architecture), §5 (migration), §6 (maintenance),
  §7 (loading/eviction), §9 (persistence), §10 (concurrency), §13 (store), §14 (granularity).
