// SPDX-License-Identifier: EPL-2.0

/**
 * Partition-boundary designation (spec §4).
 *
 * <p>A developer marks which containment {@code EReference} features are
 * <em>fragmenting</em> — the edges at which the containment hierarchy is broken
 * into separate partitions — via Ecore {@code EAnnotation}s (§4.1) and/or the
 * programmatic {@link com.humanfactor.emf.partitioning.strategy.PartitioningStrategy}
 * builder (§4.2). Only containment references may be fragmenting; cross-references
 * never define partitions (§4.3).
 */
package com.humanfactor.emf.partitioning.strategy;
