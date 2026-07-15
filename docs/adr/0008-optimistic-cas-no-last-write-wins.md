# 0008 — Optimistic CAS with an explicit conflict; no silent last-write-wins

**Status:** Accepted · **Spec:** §10.2

## Context

Two hosts sharing one store can edit the same partition concurrently. Something has to decide what
happens when both save. The easy default is last-write-wins: the second write overwrites the first.
But that **silently loses** the first host's committed change — the failure mode partitioning must
not introduce, since a whole point of per-partition saves is that independent edits are cheap and
safe.

## Decision

Guard every save with an optimistic **compare-and-set** on the partition's version / ETag
(`verifyAndBump` at the concurrency layer, an `If-Match` conditional write at the store layer). A
save whose baseline is stale is **rejected** with a `ConflictException` rather than allowed to
clobber. The caller re-reads the contended partition (`refresh(Partition)` — reloads just that
partition and adopts the fresh CAS token), re-applies on the fresh state, and saves again.

`ConcurrencyPolicy` offers `OPTIMISTIC` (this), `PESSIMISTIC` (per-partition locks), and `HYBRID` —
**none** disables conflict detection.

## Consequences

- No lost updates. A stale save always surfaces as a `ConflictException`; the retry re-applies on
  fresh state, so nothing committed is discarded.
- There is deliberately **no** force/last-write-wins save overload. To make your write "win," retry
  on conflict, or take a pessimistic lease (`lockPartition`) so writers serialize and the race never
  arises. If you find yourself wanting to bypass the CAS, the right answer is a lease, not a bypass.
- The CAS is applied at two layers that must stay consistent: the in-memory version stamp and the
  store ETag. `refresh` and release/`forget` must reset the version stamp so a re-attach starts a
  fresh optimistic epoch (§10.5), or a later save compares against a stale baseline.
- Behavior demonstrated in the tutorial (§6) and covered by `S3BackedManagerTest` and the
  `multitenant` suite.
