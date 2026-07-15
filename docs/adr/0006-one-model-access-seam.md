# 0006 — One `ModelAccessStrategy` seam feeding one normalized delta stream

**Status:** Accepted · **Spec:** §11

## Context

Tessera supports two ways of observing and committing edits: **plain EMF** (an `EContentAdapter`
delivering a delta per notification, committed at an explicit `save()`) and **EMF Transaction**
(batched deltas delivered by a post-commit `ResourceSetListener` at transaction boundaries). These
differ in *when* changes are seen and *what* the commit boundary is. The risk is that the two paths
grow apart — that maintenance under one strategy silently does different work than under the other,
so a model partitioned via plain EMF and via EMF Transaction end up shaped differently.

## Decision

Put both behind a single SPI, `ModelAccessStrategy`, with three responsibilities: wrap
reads/writes, supply a `changeSource`, and define the commit boundary (`onCommitBoundary` /
`fireCommitBoundary`). Crucially, **both change sources normalize into the same
`PartitionDelta` stream** via the shared `NotificationDeltaSource.normalize`, and both feed the same
strategy-neutral `MaintenanceCore`. The maintenance core never references `EContentAdapter` or any
transaction API directly.

## Consequences

- Adding a strategy means implementing the seam and reusing `normalize` — not touching the
  maintenance core. The core stays strategy-agnostic.
- The two strategies must be provably equivalent: an identical workload must produce identical
  partitioning (§11.4). This is enforced by `EquivalenceCrossCheckTest`. Any change that could make
  the paths diverge (e.g. a suspend bracket honored by only one source — see
  [ADR 0002](0002-maintenance-ignores-framework-churn.md)) must keep that test green.
- The EMF Transaction path is opt-in (the `emf-transaction` Maven profile) and lives under
  `src/emf-transaction`; the default build never compiles it. Keep strategy-specific code out of the
  core packages.
- The plain path is the reference. When behavior is ambiguous, define it on the plain path first,
  then make the transaction path match.
