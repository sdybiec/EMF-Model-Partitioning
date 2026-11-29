// SPDX-License-Identifier: EPL-2.0

/**
 * Maintenance under modification (spec §6).
 *
 * <p>Maintenance is <em>strategy-neutral</em>: a {@link
 * com.humanfactor.emf.partitioning.maintenance.MaintenanceCore} consumes a
 * normalized {@linkplain com.humanfactor.emf.partitioning.maintenance.PartitionDelta
 * delta} stream and incrementally recomputes partition membership for the
 * affected subtree only (§6.1). The change source is supplied by the active
 * {@code ModelAccessStrategy} (§11): the plain path emits deltas eagerly per
 * notification via an {@code EContentAdapter}; the EMF Transaction path emits a
 * deduped batch per transaction via listeners. Both feed the same core, so both
 * produce identical partitioning (§11.4).
 */
package com.humanfactor.emf.partitioning.maintenance;
