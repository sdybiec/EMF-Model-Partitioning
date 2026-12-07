// SPDX-License-Identifier: EPL-2.0

/**
 * Core partitioning model and façade (spec §3, §5).
 *
 * <p>{@link com.humanfactor.emf.partitioning.core.Partition} represents one
 * partition — an EMF {@code Resource} holding a disjoint, complete subset of the
 * model. {@link com.humanfactor.emf.partitioning.core.PartitionManager} is the
 * façade: it owns the shared {@code ResourceSet}, applies the partitioning
 * strategy, performs initial migration (§5), resolves inter-partition proxies
 * (§7), and enforces/persists partitioning at the commit boundary (§6.3, §13.5).
 *
 * <p>How it manages partitions is drawn in docs/partitions.md: the records it keeps about them (the bookkeeping, an
 * EMF model, {@code tessera-bookkeeping.ecore}: {@code EmfBookkeeping}, each {@code DefaultPartition} a facade over
 * its record), a partition's lifecycle ({@code PartitionState}), the files and the three sidecars beside them
 * ({@code ShardedSidecar}, {@code SidecarResource}, {@code tessera-sidecar.ecore}), and the rules that hold
 * between operations ({@link com.humanfactor.emf.partitioning.core.PartitionInvariants}).
 */
package com.humanfactor.emf.partitioning.core;
