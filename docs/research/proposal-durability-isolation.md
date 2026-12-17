<!-- SPDX-License-Identifier: EPL-2.0 -->
# Proposal: a save that survives a power loss, and reads isolated from saves

**Status:** proposed, 2026-12-17. Nothing here is built yet.

[ADR 0018](../adr/0018-a-save-commits-through-a-journal.md) made every save crash-consistent: a save that stops part
way is finished or discarded by the next open or save of a 2.4 manager. Two limits are left, both stated in
[the partitions reference](../partitions.md#3-storage):

- **Not durable through a power loss.** Neither the staged files nor the journal is forced to disk. A crash of the
  process is covered; a power loss on a local disk can lose or reorder writes the operating system had not flushed.
- **Not isolated.** Another session that loads partitions while a save is being applied can see some from before it
  and some from after.

This proposal compares ways to remove each, and recommends a first step for each. Durability comes first
([§1](#1-durability-through-a-power-loss)): it is smaller, local to the journal, and measurable with what exists.
Isolation ([§2](#2-reads-isolated-from-saves)) needs a decision about what level is wanted before any design.

## 1. Durability through a power loss

### 1.1 Where it falls short today

- **`LocalFileSystemStore`** writes each file to a temporary file beside it and renames it into place
  (`Files.move` with `ATOMIC_MOVE`). Neither the file's bytes nor the directory's new entry is forced to disk.
- **With no store installed,** EMF's file handler writes the file in place, with nothing forced either.
- **S3** needs nothing: a PUT that has been acknowledged is durable.

What a power loss can then do, on a local file system:

1. **Lose a committed save.** The journal's entry, or its staged files' bytes, may not be on disk when the power
   goes, though the save had returned. On reboot the journal is missing, or names staged files that are empty or
   short.
2. **Apply garbage.** A journal that survived names a staged file whose bytes did not: recovery would put an empty or
   truncated file in place.
3. **Lose an applied write after the journal is gone.** The journal's delete reaches the disk before the write in
   place it was guarding; the write is lost and nothing remains to replay it.

### 1.2 Options

| Option | What it gives | Considerations |
|---|---|---|
| **D1. Force at the commit point:** force every staged file, then write and force the journal, then force the `journal/` directory | Removes 1: a save that has returned is on disk, and the next open replays it | One force per staged file, then two. The staged files can be written first and forced together, so a save waits for about one round of flushes, not one per file. Without the directory force, Linux may lose the journal's name after a power loss. |
| **D2. D1, plus a force after apply:** force each file put in place, and its directory, before the journal is deleted | Also removes 3 | About doubles D1's cost. Needed only where a lost write in place matters more than the save's latency. |
| **D3. Checksums in the journal:** one per staged file | Removes 2: recovery refuses a staged file whose bytes do not match, and fails the open rather than apply it | Cheap: the bytes are in memory when they are staged. It detects, it does not prevent: with D1 it should never fire; without D1 it turns silent damage into an error. |
| **D4. A setting:** `NONE`, `COMMIT` (D1) or `FULL` (D1 and D2) | Each application chooses its trade-off | The default should follow the measurement in §1.4, not be chosen ahead of it. |

**Considerations that apply to all of them:**

- **Platforms.** Java forces a file with `FileChannel.force(true)`. A directory can be forced on Linux and macOS by
  opening it as a channel; on Windows that throws, and the rename's durability depends on NTFS's own journal. NFS and
  other network file systems do not all honour a force; the documentation must say so, not promise it.
- **Where the force goes.** The journal writes through the resource set's handlers (ADR 0018). For
  `LocalFileSystemStore`, the store's output stream can force before its rename. For plain files with no store, the
  journal's own writes of staged files and of the journal can be forced by the journal; the writes in place go
  through EMF's handler, so D2 there needs the journal to reopen and force each file.
- **The marker and the sidecars** are written the same way and need the same treatment.
- **Cost.** A force on a local SSD takes from a fraction of a millisecond to several, depending on the device and
  its cache; a save today takes 4 to 7 ms on the H2 primary cell (ADR 0018). The cost has to be measured, not
  assumed.

### 1.3 Recommendation

**D1 and D3, behind the D4 setting.** D3 always on: it costs a hash of bytes already in memory. D1 as `COMMIT`; D2
as `FULL` for applications that need it. The default chosen by §1.4.

### 1.4 Measurement before the default is chosen

Written before any run, so the rule is not chosen after seeing the results.

- **Scenario:** the one ADR 0018's cost was measured with: the H2 primary cell (`update-save`, change kind A,
  k = 1, cold open, `SHARDED`, plain access), at 10⁴ and 10⁶ objects, 5 forks of 20 saves, `LocalFileSystemStore`.
- **Arms:** `NONE`, `COMMIT`, `FULL`, on the same commit, one after the other, on one machine.
- **Rule:** `COMMIT` becomes the default if its median save time is at most 1.5 times `NONE`'s at both sizes;
  otherwise `NONE` stays the default and `COMMIT` is documented as the setting for data that must survive a power
  loss. `FULL` is never the default.
- **Caveat:** a cloud machine's disk may acknowledge a force from a cache; the result is labelled with the machine
  and repeated on the confirmatory workstation before a release says anything about it.

### 1.5 How to test it

A test cannot cut the power. It can model it: a file system double that keeps, for each file, what has been forced
and what has not, and on a simulated power loss throws away everything not forced, file bytes and directory entries
alike, in any order. The equivalence harness's crash check then reopens the store as it would be after the loss. With
`COMMIT`, a save that returned must be there after every simulated loss; with `NONE`, the check measures how often it
is not, as the crash check did for ADR 0018.

## 2. Reads isolated from saves

### 2.1 Which level

Two levels are worth having, and they cost very different amounts:

- **No mixed save.** A reader never holds part of one save and not the rest: of the partitions a save wrote, it has
  all from before the save or all from after.
- **A snapshot.** A session reads the whole model as it was at one moment, for as long as the session lives. Because
  EMF loads partitions lazily, a session's reads can spread over minutes or hours, so the store has to keep the old
  version of every partition a save replaces until no session can still read it.

What a reader can see today is neither: a session that loaded partition A before a save and loads B after it holds A
old and B new, whatever the journal does. A conflict is still caught when it saves (ADR 0008), so no write is lost;
what is lost is a consistent view.

### 2.2 Options

| Option | Level | Considerations |
|---|---|---|
| **I1. Check for journals before each load** | Neither, strictly | A save can still commit between the check and the load. On S3 the check is a LIST call per load. |
| **I2. Read through a committed journal:** a reader that finds one reads its targets from the staged files | Closes the window while a save is applied | Still needs I1's check, with its race; and a session that loaded some partitions before the save still mixes them with the rest. |
| **I3. Detect, and refresh:** each save advances a store-wide epoch, written with the journal; a session records the epoch it read at, compares on each load, and learns when a save changed partitions it holds | Detection: the application learns its view is mixed, and which partitions changed | Builds on the version tokens and `refresh` that exist. One more conditional write per save, to one object every save contends for; one more read per load, which can be cached for a short time at the price of a short window. Fits the eviction-events proposal (`proposal-eviction-events.md`, in review): an event, "partitions changed by another session", next to "evicted" and "reloaded". |
| **I4. Leases around apply:** the writer holds a lease while it applies; a reader waits for it before loading | No mixed save | `LeaseLockService` has exclusive leases only; readers sharing one needs a read-write lease it does not have. Reads block while a save is applied, and a lease that expires on a slow writer lets a reader in. No snapshot. |
| **I5. Versioned snapshots:** a manifest commit, as ADR 0007 decided and the [save-journal proposal](proposal-save-journal.md) compared as option A; a session pins one manifest when it opens the store | A snapshot | The only option that gives one. On S3 it could keep partitions at their keys and record object version IDs in the manifest, so no read changes its URI; a local store needs a version in each file name. Every read consults a cached manifest; every save contends on it (one manifest per model would spread that); old versions must be kept while a pinned session may read them and collected after, which needs sessions to say when they let go. By far the largest change. |

### 2.3 Recommendation

1. **Decide the level.** If detecting a mixed view is enough, I3. If an application needs a snapshot, I5, and I3 is
   still the right first step: it is small, and it tells an application what I5 would have hidden.
2. **I3 first,** designed with the eviction events, so an application handles "evicted", "reloaded" and "changed
   elsewhere" in one place.
3. **I5 only on a concrete need,** and on S3 versioning first, where it changes least.
4. **Not I4:** it blocks reads, needs a lease the service does not have, and still gives no snapshot.

## 3. Plan

1. **D3,** checksums in the journal: small, no setting, no cost to speak of.
2. **The power-loss double and its crash check** (§1.5), run on `NONE` to measure today's gap.
3. **D1, D2 and the setting,** then the measurement of §1.4 and the default it chooses; an ADR.
4. **The isolation level decided** (§2.3, step 1).
5. **I3,** with the eviction events; an ADR.
6. **I5,** only if step 4 asks for snapshots.

## 4. Open questions

- **Should `COMMIT` force the sidecar shards too,** or only the partitions and the journal? A lost shard is rebuilt
  from the partitions by no tool yet.
- **Where does the epoch of I3 live:** beside the marker, as one object per store, or one per model?
- **How long may a session's view be stale under I3** before a load checks the epoch again?
- **For I5, who says when a session lets go of its snapshot,** and what happens to one that never does?
