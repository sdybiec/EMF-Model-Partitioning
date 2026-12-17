<!-- SPDX-License-Identifier: EPL-2.0 -->
# Proposal: a crash-consistent save

**Status:** option B built, 2026-12-17, for 2.4.0: [ADR 0018](../adr/0018-a-save-commits-through-a-journal.md).
The text below is the proposal as written before it.

A save writes each changed partition on its own, then the sidecar shards it changed, then deletes the stored copies of
removed partitions (`PartitionPersistence.saveAll`). [ADR 0007](../adr/0007-manifest-single-cas-commit.md) decided
that a save would commit through one manifest, and `LocalManifestCommit` and `S3ManifestCommit` implement that
protocol, but the save never used them. This proposal states what goes wrong today, compares four ways to fix it, and
recommends one, with the test that should come first.

## 1. What can go wrong today

What a save does guarantee is in [the partitions reference](../partitions.md#3-storage). It falls short in four
situations:

1. **The process stops part way through a save.** Some partitions are written and some are not, and the sidecars
   are still the old ones. An object moved from partition A to partition B is in both if B was written and A was
   not, and in neither the other way round. The write order is the registry's, not chosen for this. Nothing repairs
   the store on the next open.
2. **A conflict part way through a save.** Each partition is written conditionally on its token
   ([ADR 0008](../adr/0008-optimistic-cas-no-last-write-wins.md)). If the third write conflicts, the first two are
   already stored and visible. The losing session keeps the rest changed, and has to reload and retry. Until it
   does, other sessions see the half-applied save.
3. **Another session reads during a save.** It can load partitions from before the save and after it, side by side.
4. **No store is installed,** the default for a `file:` base URI. EMF overwrites each file in place, so a write cut
   short leaves the partition or shard truncated, not merely old.

A failure that the same process survives is already handled. A failed write keeps its partition changed, the next
save writes it again, and deletions wait until everything else is written. The equivalence gate tests exactly this:
in the nineteenth round, 46,260 injected write failures caused no divergence. What it does not test is a process
that stops and never retries.

**Measured (2026-12-17).** The harness now checks that case too (§4). In 8 random sequences of 30 operations, on
files and on S3, 93 of 340 crash points inside saves, 27%, would leave a stored model that never was; none left one
that could not be read ([data](results/raw/2026-12-17-crash-inside-saves/README.md)). In the simplest case, a book
moved to another branch and saved: after 2 of the save's 7 writes, a writer's list of books names a book the stored
model no longer has.

## 2. Goals

- **G1, crash consistency.** After any stop, the next open of the store sees each save of a session either whole or
  not at all.
- **G2, no torn files.** Every partition or shard file is either its old content or its new content.
- **G3, cost.** A save's extra work is proportional to what it writes, plus a small constant. A save that changes
  one partition stays cheap.
- **G4, addressing unchanged.** A partition's URI is still derived from its ID
  ([ADR 0005](../adr/0005-self-describing-proxy-uris.md)), so reading a partition needs no lookup first.
- **G5, read isolation (wanted, not required).** A session never reads part of another session's save.

## 3. Options

### A. The manifest commit of ADR 0007

The save stages each new version under a key of its own, then replaces one manifest, which names the committed
version of every partition, with a single conditional write.

- **Gains:** G1, G2 and G5, for readers that go through the manifest.
- **Costs:**
    - **It breaks G4.** Reading a partition means finding its current version in the manifest first: one more read
      per load, or a cached manifest that has to be kept fresh.
    - **The manifest names every partition,** about 88,000 entries at 10⁶ objects and 10 objects a partition, so
      every save rewrites it whole. Sharding it brings back the problem it solves, because the shards then need an
      atomic commit of their own.
    - **One conditional write per save for every session.** Two sessions saving unrelated partitions conflict on
      the manifest and must merge and retry.
    - **Old versions need garbage collection.**
    - **The sidecars would have to be committed through it too.**

### B. A save journal

Before it changes anything stored, the save writes one small journal object. The journal names every write the save
will make: each target, the token it expects there, and where the new content is staged. Writing the journal is the
commit point.

1. **Stage:** write each new partition and shard to a staging key, under `journal/<save id>/`.
2. **Commit:** write the journal, `journal/<save id>.xml`, listing each target, its expected token, its staging key,
   and the deletions.
3. **Apply:** move each staged file into place, conditionally on the expected token, then make the deletions.
4. **Finish:** delete the journal and the staging keys.

The next open of the store looks for journals:

- **A journal with no apply finished:** the open applies it. Applying is idempotent: a target already holding the
  journal's version is skipped.
- **Staging keys with no journal:** the save stopped before its commit point. The open deletes them, and the store is
  as before the save.

What it gains, and what it costs:

- **Gains:** G1, G2, G3 and G4.
- **No read isolation (G5):** a reader during the apply step can still see part of a save. A reader that checks for
  journals when it opens a model sees at least that one is in progress.
- **Cost on a local file system:**
    - **Staging is the temporary file each write already makes,** and moving it into place is the rename it already
      does.
    - **What's new is small:** one journal write, one delete, and the renames deferred until the journal is written.
    - **One more requirement:** the journal itself must be on disk before the renames. That's one `fsync`, which
      the local store does not do today.
- **Cost on S3:**
    - **Staging is one PUT per file, and moving it into place is a server-side copy,** so the bytes cross the network
      once.
    - **Open question:** whether S3's copy can be made conditional on the target's ETag (§5).
- **Conflicts:** if a target's token changed between the journal and the apply, another session wrote it. Applying
  that entry would overwrite its work, so the apply stops and the journal is kept for the application to resolve
  (§5).

### C. Write in a safer order

No protocol: the save orders its writes so that a stop part way leaves a recoverable state. For a move, the partition
gaining the object is written before the one losing it, so the object is duplicated rather than lost, and an open
that finds two copies keeps the one the location index names.

- **Gains:** it cheaply turns one kind of loss into a duplicate that can be detected.
- **Limits:** no goal is fully met. The sidecars stay stale, and there is no ordering that is safe when cycles of
  moves cross partitions.
- **Use:** as defence in depth under B, not instead of it.

### D. Detect and repair

A tool, `workbench repair` for instance, that reads every partition, rebuilds the sidecars from them, and resolves
duplicate objects.

- **Gains:** it recovers a store damaged by today's saves, or by anything else.
- **Limits:** it reads the whole model, which takes minutes at 10⁶ objects, so it can't run on every open, and it
  cannot know which of two copies of an object is the newer one.
- **Use:** as an operations tool, whatever else is chosen.

## 4. Recommendation

**B, the save journal, with C's ordering for moves and D as a separate tool.**

- **Why B:** it meets G1 to G4 at a small, measurable cost, and keeps how partitions are addressed. A is the only
  option that also gives read isolation (G5), and it costs G4 and a contended manifest.
- **ADR 0007:** if B is adopted, it should be superseded by a new ADR. `LocalManifestCommit` and `S3ManifestCommit`
  then stay as utilities, or are deprecated.

**Test first, before any change (built).** A crash check in the equivalence harness,
`EquivalenceRun.checkCrashesInsideSaves`: after each of Tessera's writes and deletes, the stored model is read cold
by a fresh manager, as after a crash there, and once the operation ends it must equal the model before the save or
after it. `CrashInsideSaveTest` uses it, and found the gap measured in §1. With the journal, a journal written but not
yet applied counts as the save done, since the next open applies it; the check then has to apply journals before it
reads. `checkCrashesInsideSaves(true)` makes a torn crash point fail the run, for the equivalence property once the
journal is in.

**Then:**

1. Build the journal for `LocalFileSystemStore`, with its fsync.
2. Run both suites, the crash-fault property and the equivalence gate.
3. Measure the extra cost per save with the update-save scenario (1 and 64 changed partitions, 10⁴ to 10⁶ objects).
4. Do the same for S3.
5. Decide separately whether to install `LocalFileSystemStore` by default for a `file:` base URI, which removes
   case 4 of §1 for applications that never install a store.

## 5. Open questions

1. **A conditional copy on S3.** Whether a server-side copy can be conditional on the target's current ETag, or
   whether the apply must re-PUT the bytes, which doubles a save's upload.
2. **A journal blocked by a conflict.** When the apply finds a target another session changed, is the journal left
   for the application, or rolled back? Rolling back needs the old content, which the journal does not keep.
3. **Who replays a journal.** On any open of the model, or only by the session that wrote it? With several hosts,
   two may try to apply the same journal; applying is idempotent, but they must not both delete the staging keys
   too early.
4. **The cost of looking for journals.** Every open would list `journal/`: one more request on S3, nothing on a
   local disk.
5. **Version and compatibility.** A store with a journal still to be applied, opened by an older Tessera, would be
   read without it. That argues for a format marker, as for the sidecar formats
   ([ADR 0017](../adr/0017-sidecars-as-sharded-emf-resources.md)), and a minor release at the least.

**How the build answered them (2026-12-17, written after the build).**

1. **S3.** The apply re-PUTs the staged bytes from memory; no server-side copy is used. A save uploads its bytes
   twice.
2. **A conflict while applying.** The save loses (ADR 0008): the rest is applied, the journal is dropped, the
   writer gets a `ConflictException`, and its session reloads. Nothing is rolled back, so the race leaves the save
   part applied; the window is between the save's check and its apply.
3. **Who replays.** Any manager, on its first open of the store (`attachModel`) or its first save. Two hosts can
   apply one journal; applying is idempotent, and each deletes the journal before the staged files, so a reader
   never finds a committed journal without its staged files.
4. **The cost of looking.** One listing of `journal/` per manager, not per open.
5. **Compatibility.** No format marker yet: the docs say not to open a store with a pending journal with a version
   before 2.4.0. Whether to add a marker is still open.
