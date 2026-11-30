# 0010 — Case-safe partition file names, legacy names found where they are

**Status:** Accepted · **Spec:** §9.1

## Context

The default layout named each partition's file after its fragment root's id: `partitions/{id}.xmi`.
Ids are case-sensitive. The file systems Tessera runs on often are not: Windows always, macOS by
default. On those, two ids that differ only in case name one file, and saving the second partition
overwrites the first. Nothing reports it; the model is simply wrong when it is read back.

It is not a corner case. EMF's `generateUUID` is time-based, so UUIDs made in a burst, as a partitioner
makes them, share all but a digit or two, and its base64 spells digits 26 apart `A` and `a`. In 45,000
UUIDs generated in a row, 43% had a twin that differed only in case. A consumer's out-of-core migration
tests (Cambium) hit it on a Windows CI runner: a reference named a book in a partition whose file now
held another branch.

## Decision

**Name files case-safely.** `DefaultPartitionUriResolver.fileName(id)` writes each ASCII upper-case
letter as `~` and the letter in lower case, and `~` as `~~`: `_OgMzA` becomes `_~og~mz~a`. The name has
no upper case, so it is the same name on every file system, and no other id maps to it. The mapping is
reversible, so the file still says which partition it is (ADR 0005), and an id with no upper case and no
`~` is its own name, as before. `~` is unreserved in URIs and allowed in file names everywhere.

**Find legacy names where they are.** A model written by Tessera 1.1.1 or earlier names its files after
the raw id, and its `href`s say so. Renaming those files would break every `href` to them, and a
resolver that answered with the new name for an old partition would make the manager *write* `href`s to
files that do not exist. So the manager's default resolver is legacy-aware
(`withLegacyFileNames`): the first time it maps an id whose two names differ, it asks the store whether
the case-safe file exists, then the raw one, keeps whichever is there, and uses the case-safe name if
neither is (a new partition). The answer is cached per id. A raw name reads back to its id, because raw
EMF UUIDs contain no `~`.

## Consequences

- New partitions, in new models and in old ones, can no longer overwrite each other on Windows or
  macOS.
- A model written earlier keeps working unchanged, raw names and all, and grows with case-safe names.
  A pair of its partitions that *already* collided on a case-insensitive file system was lost when it
  was written; nothing here can recover it.
- The legacy lookup costs at most two existence checks per id, once, and only for ids whose names
  differ. On an object store that is up to two `HEAD` requests per partition per manager.
- A standalone `DefaultPartitionUriResolver` (without `withLegacyFileNames`) gives case-safe names only.
  It resolves an old model's partitions to names that are not there: use the manager, or the
  legacy-aware resolver, on models written before 1.1.2.
- Only ASCII upper case is escaped. An id with non-ASCII letters can still differ only in case from
  another; EMF's UUIDs never do.
