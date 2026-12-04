# 0014 — A walk that evicts behind itself

**Status:** Accepted · **Spec:** §7.3

## Context

A whole-model pass under a resident budget walks the model with EMF's iterators: `eAllContents()`,
`EcoreUtil.getAllContents(…, true)`. Those iterators give the eviction manager nothing to go on:

- they resolve one element ahead at every level, so a partition is loaded before the walk reaches it;
- they say nothing of where the walk is, so the manager cannot tell which partitions the walk is still inside.

So the manager guesses. At each load it spares, with their ancestors, the partition admitted before and the last
partition admitted at each nesting depth, and it puts the pass off when the partition loaded is not yet linked to its
container (`DefaultEvictionManager.onAdmission`). Findings 4, 9 and 15 were guesses that were wrong: a walk's own
partition evicted under it, and the walk carrying on in a dead tree. The design review (section 7, item 3) noted that
these heuristics would not be needed if Tessera offered its own traversal, since it would know where it is.

## Decision

**`DefaultPartitionManager.walk(root)` returns a `PartitionWalk`,** a `TreeIterator` over what `root.eAllContents()`
visits, in the same order, that evicts behind itself:

- **It resolves nothing ahead.** It reads each containment list itself and resolves an element only when it returns
  it. It does not use `eContents()`, whose `get` resolves the next element too.
- **It holds what it is inside.** Its root's partition, and each partition whose root it has returned and not yet
  left, are held (`DefaultEvictionManager.hold`) until it leaves them.
- **It lets go behind itself.** When it leaves a partition's contents, or prunes them, it releases the hold and asks
  for a pass, which may evict that partition at once.
- **Its own loads skip the heuristics.** A load the walk makes is marked as one (`DefaultEvictionManager.walkLoad`):
  its pass spares only the partition loaded, and is never put off. Everything else the walk needs is held. Loads the
  application makes between calls to `next()` keep the heuristics.

Under a resident budget B, a walk keeps at most B partitions loaded, or, when its spine is deeper, the partitions it is
inside and the one it is loading.

`PartitionWalk` is `AutoCloseable`. A walk that runs to its end closes itself; one abandoned part way must be closed,
or what it holds stays resident.

## Consequences

- **Additive.** Nothing existing changes. `eAllContents()` walks keep working under a budget, with the heuristics.
- **Lower peaks for whole-model passes.** On a model whose books are partitions inside their branches' partitions
  (6 branches of 5 books, 37 partitions), the most partitions loaded at once:

    | B | `walk` | `eAllContents()` |
    |--:|--:|--:|
    | 2 | 3 | 5 |
    | 4 | 4 | 5 |
    | 8 | 8 | 8 |

    At B = 2 the walk's 3 is its spine: the root's partition, a branch's and a book's. Nothing less is possible while
    it reads a book.

- **The heuristics stay, for now.** They serve applications that walk with EMF's iterators. Retiring them, the
  spared set and the look-ahead per depth, would make `walk` the only bounded whole-model pass: `eAllContents()` under
  a budget would then evict partitions the walk is still inside. That would be breaking, and a decision of its own.
- **Objects it returns are live while the walk is inside their partition,** and while the caller holds them. After the
  walk has left a partition, it may be evicted: as for any object, re-navigate or hold.
- **What tests it.** `PartitionWalkTest`: the same objects as `eAllContents()` in the same order at B = 2, 4 and 8; no
  proxy, and at most B plus the spine; pruning loads none of a pruned partition's contents; closing part way releases
  every hold. `TransactionWalkTest`: the same in an EMF Transaction read transaction.
