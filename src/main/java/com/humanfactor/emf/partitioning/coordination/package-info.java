// SPDX-License-Identifier: EPL-2.0

/**
 * Cross-host coordination for pessimistic locking (spec §13.5-2). {@link
 * com.humanfactor.emf.partitioning.coordination.LeaseLockService} provides exclusive,
 * TTL-bounded lease locks so that, when optimistic ETag retries (§13.5) are not enough,
 * a host can take an exclusive hold on a partition across the fleet. An in-memory
 * implementation backs tests and single-JVM use; {@link
 * com.humanfactor.emf.partitioning.coordination.ObjectStoreLeaseLockService} builds the
 * lock on the object store itself via conditional PUT, needing no separate coordination
 * service.
 */
package com.humanfactor.emf.partitioning.coordination;
