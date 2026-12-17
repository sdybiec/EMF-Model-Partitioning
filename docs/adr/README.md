# Architecture Decision Records

An ADR captures **one decision** that shaped Tessera's internals — the context, the choice, and
its consequences. The [specification](../emf-model-partitioning-spec.md) says *what* the framework
does; these records say *why it is built the way it is*, especially where the obvious approach is
wrong. Several of them exist because the obvious approach was tried and produced a real bug.

If you are about to change how maintenance observes edits, how proxies resolve, how partitions are
scanned on save, or how commits reach the store, **read the relevant record first** — each one
names what breaks if the decision is reversed.

## Format

Each record is short and follows the classic Nygard shape:

- **Status** — Proposed / Accepted / Superseded / Deprecated. A Proposed record states a decision under
  consideration and how it would be accepted; nothing is built until it is.
- **Context** — the forces at play; why a decision was needed.
- **Decision** — what we chose.
- **Consequences** — what follows, good and bad, and what to *not* do.

Records are immutable once Accepted. To change a decision, add a new record that supersedes the old
one (and update the old record's Status).

## Index

| # | Decision | Spec |
|---|---|---|
| [0001](0001-adapt-on-resolve-maintenance.md) | Maintenance adapts on resolve, never eagerly | §6.1, §7 |
| [0002](0002-maintenance-ignores-framework-churn.md) | Maintenance observes user edits only, not framework churn | §6.1 |
| [0003](0003-non-resolving-membership-scans.md) | Membership scans traverse without resolving proxies | §9.4 |
| [0004](0004-no-global-crossreference-adapter.md) | No global `ECrossReferenceAdapter`; a persisted reverse index instead | §9.4 |
| [0005](0005-self-describing-proxy-uris.md) | Self-describing proxy URIs — no central resolution catalog | §9.2 |
| [0006](0006-one-model-access-seam.md) | One `ModelAccessStrategy` seam feeding one normalized delta stream | §11 |
| [0007](0007-manifest-single-cas-commit.md) | Atomic multi-partition commit via a single manifest CAS (not used by the save; replaced by 0018) | §13.5 |
| [0008](0008-optimistic-cas-no-last-write-wins.md) | Optimistic CAS with an explicit conflict; no silent last-write-wins | §10.2 |
| [0009](0009-sharded-sidecars.md) | Sidecars sharded 256 ways, written only where they changed | §6.3, §9.4, §10.5, §13.6 |
| [0010](0010-case-safe-partition-file-names.md) | Case-safe partition file names, legacy names found where they are | §9.1 |
| [0011](0011-changed-partitions-leave-memory-between-operations.md) | Changed partitions leave memory only between operations, through `save()` (2.0) | §7.3 |
| [0012](0012-split-and-merge-save.md) | A split or a merge is a save (2.0) | §14.8 |
| [0013](0013-one-thread-at-a-time.md) | One thread at a time per manager, in operations (2.0) | §10.4, §10.5 |
| [0014](0014-a-walk-that-evicts-behind-itself.md) | A walk that evicts behind itself | §7.3 |
| [0015](0015-bookkeeping-as-an-emf-model.md) | Tessera's partition bookkeeping as an EMF model (proposed; superseded by 0016) | §6.4, §7.3, §9.4 |
| [0016](0016-bookkeeping-is-an-emf-model.md) | Tessera's partition bookkeeping is an EMF model | §6.4, §7.3, §9.4 |
| [0017](0017-sidecars-as-sharded-emf-resources.md) | The sidecars as sharded EMF resources, stored as XMI (2.0) | §6.3, §9.4, §10.5, §13.6 |
| [0018](0018-a-save-commits-through-a-journal.md) | A save commits through a journal (2.4.0; replaces 0007 for the save) | §6.3, §13.5, §13.7 |
| [0019](0019-events-when-partitions-leave-and-return.md) | Events when partitions leave memory and return (2.4.0) | §7.3 |

New to the code? Start with the [guided code tour](../code-tour.md) and the
[architecture guide](../architecture.md) (sequence diagrams of the core flows), then read these as
you reach the subsystem each one governs.
