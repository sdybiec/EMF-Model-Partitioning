// SPDX-License-Identifier: EPL-2.0

/**
 * Statistics for performance-tuning the partitioning scheme (spec §12, §14).
 *
 * <p>{@link com.humanfactor.emf.partitioning.observability.PartitioningStatistics}
 * is a cheap, load-safe snapshot of the manager's state — global counters plus a
 * per-partition row built from on-disk size, residency, and access counters, never
 * by walking (and thus loading) a partition.
 * {@link com.humanfactor.emf.partitioning.observability.StatisticsReport} renders it
 * for developers/administrators, including largest/hottest rankings and advisory
 * split/merge hints.
 *
 * <p>This package is dependency-free. JMX, Micrometer, and OpenTelemetry binders are
 * intended as opt-in adapters over the same snapshot.
 */
package com.humanfactor.emf.partitioning.observability;
