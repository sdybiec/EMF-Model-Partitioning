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
   from its staged files, and deletes what an uncommitted one left. A journal or staged file it cannot read fails the
   open or save, and the next one recovers: a journal that cannot be read is never taken for an uncommitted one.

A save that fails before its commit is reported, changes nothing stored, and leaves what it wrote changed in the
session, and its entries in the sidecars as they were. Once committed, a save has succeeded: a write that fails in
place is not reported. The journal stays, and this session reads what the save wrote from it while the store still
waits for it; the next save of the session, or the first open of any manager, finishes it. If another session wrote a
partition between this save's check and its apply, the save loses (ADR 0008): it applies the rest, drops the journal,
and throws a `ConflictException`, and what it wrote stays changed against its old tokens until the session reloads.

## Consequences

- **Crash-consistent.** A save that stops at any point is either not there or, after the next open, all there. The
  crash check now runs with every crash point enforced, on files and on S3, and finds none torn.
- **Not isolated.** A reader on another host that loads partitions while a save applies can still see some from
  before and some from after, and a write that failed in place keeps it so until the journal is finished. A reader
  that opens the store meanwhile finishes the journal for it, which is safe because applying is idempotent; the
  journal names its targets relative to the store, so a copied or moved store finishes in place.
- **A finished journal goes first.** If a journal cannot be deleted once its save is applied, the session's next save
  deletes it before anything else, and fails if it cannot: an open would otherwise apply it again over newer saves.
- **Cost.** Each written byte is written twice, staged and then in place, and each save writes and deletes one
  journal. Partition and shard reads are unchanged. On the H2 primary cell, a one-change save took 1.11 times as
  long at 10⁴ objects (4.65 against 4.19 ms, medians) and 1.07 times at 10⁶ (6.85 against 6.40 ms), and wrote
  19,651 bytes in 3 files instead of 9,808 in 1
  ([measurements](../research/results/raw/2026-12-17-9a813c4-save-journal-cost/README.md); a cloud machine,
  exploratory).
- **Durability.** Neither the staged files nor the journal is forced to disk. A crash of the process is covered; a
  power loss on a local disk that reorders writes is not.
- **Format, one way.** A version before 2.4 would open a store without seeing a pending journal, and read partitions
  the journal has not replaced yet. So the store's marker, `sidecar-format.properties`, names the format
  `xmi+journal` instead of `xmi`, which 2.0 to 2.3 refuse to open, as they refuse any format they do not know
  ("sidecar-format.properties is 'xmi+journal': expected properties or xmi"). A 2.4 session writes it straight to
  the store, not through the journal, before the first shard it writes and before it commits its first journal, so
  it is in place before any journal is; a save that fails afterwards leaves it. Opening a store and reading it
  changes nothing: a store 2.3 wrote stays readable by 2.3 until 2.4 saves to it. From then it is for 2.4 and later,
  as a store 2.0 saved to is for 2.0 and later (ADR 0017). Checked against the 2.3.0 build, 2026-12-17: it refuses a
  store 2.4 created or saved to, and opens a 2.3 store that 2.4 has only opened. Tessera 1.x ignores the marker, as
  it ignored the move to XMI. The `.properties` format, internal to the tests, writes no marker.
- `LocalManifestCommit` and `S3ManifestCommit` stay, as standalone utilities.
