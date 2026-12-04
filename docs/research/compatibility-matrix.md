<!-- SPDX-License-Identifier: EPL-2.0 -->

# EMF compatibility matrix (workstream 5, Part B)

What an application written against plain EMF sees when its model is partitioned by Tessera.
[Part A](experiment-plan.md#workstream-5-equivalence-test) shows that Tessera never changes the
*logical model*: random sequences of edits, saves, reopens, evictions, splits and merges leave it
equal to a monolith's. This page is about the *objects*: references, identity, adapters,
notifications and traversals, the contracts an application relies on beyond the model's content.

Every row is asserted by a test in
[`ContractCharacterizationTest`](../../src/test/java/com/humanfactor/emf/partitioning/benchmark/equivalence/ContractCharacterizationTest.java),
which runs in every `mvn test`. If a row stops being true, the build fails. The model is the
extended library at 500 objects, `SHARDED`: the root and six libraries (branches and writer
regions), each library a partition, the same objects with the same IDs in every column.

## The columns

| Column | What it is |
|---|---|
| **Monolith** | One XMI file in plain EMF: the reference. |
| **Plain EMF** | Tessera's partition files opened in a plain `ResourceSet`, with no manager. These are EMF's own cross-resource proxies: loaded lazily, never unloaded. |
| **Tessera, room** | B = 64, room for the whole model: nothing is evicted unless asked. |
| **Tessera, budget** | B = 4, or B = 2 for walks: partitions load and unload as the application reads. |

## The matrix

| # | Contract | Monolith | Plain EMF | Tessera, room | Tessera, budget | What an application does |
|---|---|---|---|---|---|---|
| 1 | An adapter on an object stays on it | Yes | Yes (nothing unloads) | Yes | **No.** An eviction removes it, and the reloaded object is a new one without it | Hold the object ([§1.5](../configuration-guide.md#15-keep-the-protected-set-below-the-budget)), or adapt through a resource-set `EContentAdapter`, which attaches itself to reloaded objects |
| 2 | Loading delivers no edit notifications | Loads at open | **No:** loading one branch delivered 299 notifications (ADD, SET and MOVE, one RESOLVE); nothing is marked modified | The same 299 notifications as plain EMF; nothing dirty | The same | Do not treat them as edits. They arrive while a resource in the set is loading (`Resource.isLoading()`), some on objects of resources already loaded (the opposite ends), and RESOLVE is never an edit |
| 3 | Attaching an `EContentAdapter` loads nothing | Nothing to load | **No:** a default one resolves every containment proxy, so all 7 partitions load | The same: all 7 | The same, evicting as it goes | Override `resolve()` to return `false` |
| 4 | `eAllContents()` visits every object, live | 466 objects | 466 | 466, none a proxy; peak 7 resident | 466, none a proxy, at B = 4 and B = 2; peak 4 and 3 resident | Nothing. Before #32 and #33, a walk at B = 2 read 377 of 466 objects as proxies |
| 5 | A non-resolving traversal visits the model | 467 (with the root) | **No:** 7, the root and a proxy per partition below it | The same: 7 | The same | Use a resolving traversal: `eAllContents()`, or `EcoreUtil.getAllContents(…, true)`; under a budget, `manager.walk(root)` keeps less loaded ([ADR 0014](../adr/0014-a-walk-that-evicts-behind-itself.md)) |
| 6 | Navigating twice returns `==` objects | Yes | Yes (nothing unloads) | Yes | **Only while resident.** After an eviction the old reference is a proxy; `EcoreUtil.resolve` on it returns the new object, with the same ID | Compare by ID, re-navigate, or hold the object |
| 7 | `Diagnostician.INSTANCE.validate(root)` validates the model | No problems | **No:** with partitions not yet loaded, it throws inside EMF and reports that as an error. After `EcoreUtil.resolveAll`, no problems | The same, and the same after `resolveAll` | **No:** even validating recursively reports 168 problems that are not there (160 "unresolved proxy", 5 "unpaired opposite", 3 exceptions). In a suspension scope, no problems | `manager.validate(root)`, which walks resolving and suspends eviction for the pass; or, with EMF's `Diagnostician`, `resolveAll` first and, under a budget, a suspension scope ([§1.7](../configuration-guide.md#17-run-whole-model-passes-in-a-suspension-scope)) |
| 8 | A move across partitions keeps opposites paired | Yes: after the move, after an eviction pass, and after a save and a cold reopen, the author is the same and lists the book once, as the same object | Not run: a move across files is Tessera's re-homing, which plain EMF does not have | The same as the monolith | The same as the monolith | Nothing |
| 9 | A reference kept across operations stays live | Yes: a write through it is saved | Yes (nothing unloads) | Yes, unless evicted | **No.** After an eviction it is a proxy: it reads its last-loaded values, and a write through it throws `StaleObjectException` (with `StaleWritePolicy.IGNORE`, it is lost, neither seen by navigation nor saved) | Hold what you keep, or re-navigate before use |

## Reading the matrix

**Rows 2, 3, 5 and 7 are plain EMF's behaviour on any model split across resources,** not
Tessera's. Plain EMF on the same files does the same, and the monolith differs only because it
has no proxies. An application moving from one file to partitions meets them whether the split
is done by hand or by Tessera. Row 7's failure is EMF's own, reported as
[eclipse-emf/org.eclipse.emf#126](https://github.com/eclipse-emf/org.eclipse.emf/issues/126): `Diagnostician`'s default mode
walks the model without resolving proxies while its checks resolve them. It reports a containment
proxy it has not resolved as unresolved, and it throws on one that a check has just replaced, which
no longer has a container. Tessera's `ResolvingDiagnostician` walks resolving and avoids both, in
plain EMF as in Tessera; `DefaultPartitionManager.validate` runs it with eviction suspended.

**Rows 1, 6 and 9 come from eviction,** and only from it. Eviction unloads a partition with EMF's
`unload()`, which turns its objects into proxies in place, and any Java reference to them sees a
dead copy. Tessera with room behaves as plain EMF. Under a budget, a hold keeps the objects an
application keeps (#35). A design that kept object identity across eviction would need the
objects to forward their state, as CDO does; that is noted as future work, not built.

**Row 7 under a budget** is the one whole-model pass characterized here, and the suspension scope
(#34) is the answer. Exports, copies and `resolveAll` need the whole model resident too.

**Rows 4 and 8 hold in every column.** Row 4 holds since the look-ahead fixes. EMF's content
iterators resolve one element ahead, and before #32 (one level of partitions) and #33 (nested
partitions) an eviction pass could unload that element before the walk received it.

## For H4

Tessera keeps the model, and the contracts of rows 4 and 8, exactly. The contracts it changes
are those of object references under eviction (rows 1, 6 and 9). They change for the
hand-split's reason, EMF's `unload()`, and an application can keep them by holding what it
keeps. H4's claim is scoped to "the same model under the same edits", not "the same object
handles".
