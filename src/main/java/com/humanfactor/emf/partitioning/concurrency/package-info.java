// SPDX-License-Identifier: EPL-2.0

/**
 * Concurrent access across threads and processes (spec §10).
 *
 * <p>The {@link com.humanfactor.emf.partitioning.concurrency.ConcurrencyController}
 * guards concurrent access to different partitions. Both models are configurable
 * (§10.3): per-partition locking — one writer, many readers (§10.1) — and
 * optimistic version stamps checked at save (§10.2). Different partitions are
 * independent, so writers on distinct partitions proceed in parallel.
 */
package com.humanfactor.emf.partitioning.concurrency;
