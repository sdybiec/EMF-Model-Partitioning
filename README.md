<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/brand/tessera-logo-dark.svg">
  <img alt="Tessera — Large EMF models, one tile at a time." src="docs/brand/tessera-logo-light.svg" width="440">
</picture>

# Tessera — EMF Model Partitioning

> *Large EMF models, one tile at a time.*

**Tessera** is an EMF/Java framework that makes EMF's XMI file-based persistence
scale by **partitioning** a large monolithic model into many smaller,
independently loaded resources — along the model's containment hierarchy,
transparently to applications. Like tiles in a mosaic, each partition is a
disjoint piece of one complete whole, loaded only when it's touched.

Partitioning breaks a single large EMF resource into disjoint, complete
partitions so that:

- **Big models become usable** — you no longer need the entire model in memory to use any part of it.
- **Edits stay cheap** — a small change re-saves only the affected partition.
- **Memory is bounded** — unused partitions are evicted under a configurable budget.
- **Applications don't change** — partition layout is transparent to ordinary EMF code.

## Specification

The full design lives in
**[docs/emf-model-partitioning-spec.md](docs/emf-model-partitioning-spec.md)**.

- **§0 — Conceptual Overview** (for stakeholders): the problem, the approach, the hypothesis, and the benefits, in plain language.
- **§1 onward — Implementation Design** (for engineers): boundary designation, migration, notification-driven maintenance, lazy loading and LRU eviction, self-describing proxy URIs, concurrency, pluggable transaction support (plain EMF vs. EMF Transaction), remote/distributed store backends, optional adaptive granularity, and a benchmark plan.

## Status

Draft specification. No implementation yet — see the implementation-steps plan
in [§16 of the spec](docs/emf-model-partitioning-spec.md#16-implementation-steps-plan).
