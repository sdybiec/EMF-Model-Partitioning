# 0011 — Changed partitions leave memory only between operations, through save()

**Status:** Accepted, for 2.0 · **Spec:** §7.3

## Context

Before 2.0, any eviction pass could evict a partition with unsaved changes. Under the default
`SAVE_THEN_EVICT` policy it first wrote that one partition through a separate, per-partition saver,
and the pass a load runs could do this in the middle of an application's edit. The saver had to work
out whether that one partition could be written on its own, and it refused when:

- a write transaction was open;
- maintenance was pending: a new fragment root not yet a partition, or an object moved in whose
  referrers still named its old location;
- the partition had been removed from the model since the last save.

It also rewrote stale proxies and kept the reverse-reference index and the catalog in step. Most of
the eviction bugs the equivalence property found (docs/research/design-review.md, group A) were
partitions saved or unloaded while an operation, a save or maintenance still needed them.

1.x added operation scopes (`operation()`, plain access's `write`, and the manager's save, split and
merge). Inside a scope, passes keep changed partitions, and the pass that ends the scope may evict
them. Outside any scope, eviction still saved and evicted changed partitions one at a time, for
compatibility.

## Decision

**Only the pass that ends an operation evicts a changed partition.** Every other pass, including the
one a load runs, evicts unchanged partitions only. Under `SAVE_THEN_EVICT`, the pass that ends an
operation evicts unchanged partitions first. Only if that leaves residency over budget does it run the
manager's whole `save()` (maintenance, then each changed partition with the store's CAS) and then
evict. `FORCE` discards changes only in that pass. `REFUSE_DIRTY` never evicts a changed partition.

**Eviction writes nothing that `save()` does not.** The per-partition saver and its refusals are gone.
`DirtySaver` and `setDirtySaver` are replaced by `DefaultEvictionManager.setSaver(BooleanSupplier)`,
which the partition manager sets to its `save()`. It returns `false` on a store conflict, and the
changed partitions then stay resident.

**Under EMF Transaction, a command is an operation.** `HistoryCommandStack` runs each command, undo
and redo as one, so the pass that ends it comes after the transaction has committed.

## Consequences

- **Breaking.** Edits made outside any operation stay loaded until the next save or the end of the
  next operation. An application that edits without brackets and relied on loads to save and evict its
  changed partitions now holds them above budget until it saves. Bracket edits that touch many
  partitions (`write`, `operation()`), or save at your own transaction boundaries.
- **Breaking.** `DirtySaver` and `setDirtySaver` are removed. Code that installed its own saver passes
  a `BooleanSupplier` to `setSaver` instead, which saves every changed partition at once.
- **Breaking.** `DefaultMaintenanceCore.hasPendingNewRootIn` and `pendingMovesIn`, which only the
  saver used, are removed.
- When unchanged partitions cannot free the room, a save writes every changed partition, including
  recently used ones the old saver would have left in memory. In return, the save runs maintenance
  first, so nothing is written with a stale `href`, and no partition is written outside a save.
- Under `SAVE_THEN_EVICT`, the pass that ends an operation prefers evicting unchanged partitions to
  saving. It may evict a recently read unchanged partition and keep an older changed one, which costs a
  reload instead of a write.
- An application on EMF Transaction whose command stack is not Tessera's `HistoryCommandStack` has no
  operations around its commands. Its changed partitions stay until a save, unless it opens
  `manager.operation()` around them.
- The save-time eviction deferral and the EMF Transaction eviction gate stay. A clean-only pass inside
  a save, or inside an open write transaction, can still unload a partition the save is rewriting, or
  record the unload with the application's command.
