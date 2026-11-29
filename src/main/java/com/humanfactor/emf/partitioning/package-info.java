// SPDX-License-Identifier: EPL-2.0

/**
 * Tessera — scalable EMF model partitioning.
 *
 * <p>Splits a monolithic EMF/XMI model into <em>disjoint</em>, <em>complete</em>
 * partitions along its containment hierarchy, each loaded on demand. See the
 * design specification at {@code docs/emf-model-partitioning-spec.md}.
 *
 * <p>This is the base package. The framework's components (per the spec) are
 * expected to live in the following sub-packages:
 * <ul>
 *   <li>{@code strategy}  — partition-boundary designation: annotations + API (§4)</li>
 *   <li>{@code core}      — {@code PartitionManager}, migration, membership (§3, §5)</li>
 *   <li>{@code maintenance} — normalized delta stream + incremental recompute (§6)</li>
 *   <li>{@code access}    — {@code ModelAccessStrategy}: plain vs. EMF Transaction (§11)</li>
 *   <li>{@code uri}       — self-describing proxy URIs (§9)</li>
 *   <li>{@code eviction}  — LRU eviction with dirty policy (§7.3)</li>
 *   <li>{@code concurrency} — per-partition locks + version stamps (§10)</li>
 *   <li>{@code store}     — pluggable persistence: local FS / remote backends (§13)</li>
 *   <li>{@code granularity} — optional adaptive split/merge controller (§14)</li>
 * </ul>
 *
 * <p>No implementation exists yet; the project currently ships the specification
 * and this Maven scaffold. See the implementation-steps plan in §16 of the spec.
 */
package com.humanfactor.emf.partitioning;
