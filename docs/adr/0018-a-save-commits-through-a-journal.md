# 0018 — A save commits through a journal

**Status:** Accepted (2026-12-17), for 2.4.0 · **Spec:** §6.3, §13.5, §13.7 · **Replaces, for the save:**
[0007](0007-manifest-single-cas-commit.md) · **Proposal:** [save journal](../research/proposal-save-journal.md)

## Context

[ADR 0007](0007-manifest-single-cas-commit.md) decided that a save of several partitions would commit through one
manifest, so that no reader and no crash could leave a half-written model. The save never used it:
`PartitionPersistence.saveAll` wrote each changed partition on its own, then the changed sidecar shards, then the
deletions. The equivalence harness's crash check, which stops a save after each of its writes and opens the store
fresh, found 93 of 340 crash points torn on the gate's sequences: an object in two partitions, in none, or with
sidecars that disagree with the partition files
([raw data](../research/results/raw/2026-12-17-crash-inside-saves/README.md)).

The [proposal](../research/proposal-save-journal.md) compared four fixes. The manifest commit isolates readers too,
but it addresses partitions by content, so every read would first consult the manifest, and every save of every
session would contend for one object. A journal keeps partitions where they are.

## Decision

A save records its writes and deletes instead of making them, then commits them in one step and applies them:

1. **Record.** Every write the save makes, of a partition or a sidecar shard, is staged at once to
   `<base>/journal/<save>.<i>.staged`, and every delete is noted. A write conditional on a token (ADR 0008) is
   checked against the store now, so a conflict stops the save before anything the model reads has changed.
2. **Commit.** The save writes `<base>/journal/<save>.journal`, listing every write and delete in order and ending
   with `END <n>`. A journal is committed once that line is stored; this one write is the save's commit point.
3. **Apply.** The save makes the writes and deletes in order, then deletes the journal, then the staged files.
   Applying is idempotent: a write whose target already holds its bytes is skipped.
4. **Recover.** The first open (`attachModel`) or save of a manager over the store applies every committed journal
   from its staged files, and deletes what an uncommitted one left.

A save that fails before its commit changes nothing stored, and what it wrote stays changed in the session. A save
that fails while applying leaves its journal committed; until the next save or open applies it, what it wrote stays
changed in the session, so nothing unloads it and reads the old copy back. If another session wrote a partition
between this save's check and its apply, the save loses (ADR 0008): it applies the rest, drops the journal, and
throws a `ConflictException`, and what it wrote stays changed against its old tokens until the session reloads.

## Consequences

- **Crash-consistent.** A save that stops at any point is either not there or, after the next open, all there. The
  crash check now runs with every crash point enforced, on files and on S3, and finds none torn.
- **Not isolated.** A reader on another host that loads partitions while a save applies can still see some from
  before and some from after. A reader that opens the store while another host's save is applying finishes that
  save's journal for it, which is safe because applying is idempotent.
- **Cost.** Each written byte is written twice, staged and then in place, and each save writes and deletes one
  journal. Partition and shard reads are unchanged.
- **Durability.** Neither the staged files nor the journal is forced to disk. A crash of the process is covered; a
  power loss on a local disk that reorders writes is not.
- **Format.** A store that has a pending journal must not be opened by a version before 2.4.0, which would not see
  it. Stores without one are read and written as before.
- `LocalManifestCommit` and `S3ManifestCommit` stay, as standalone utilities.
