// SPDX-License-Identifier: EPL-2.0

/**
 * Adaptive granularity (spec §14) — optional, off by default.
 *
 * <p>A feedback controller that keeps partitions near the granularity sweet spot
 * as the model evolves: splitting a partition that grew hot/large at runtime and
 * merging ones that cooled. Splits are instance-level (promote one child to its
 * own fragment root) and reuse the existing move + Layer-2 commit machinery under
 * proper locking. Because a split leaves the parent holding a proxy, dynamic
 * boundaries stay self-describing (§14.6, generalized invariant §6.4-4).
 */
package com.humanfactor.emf.partitioning.granularity;
