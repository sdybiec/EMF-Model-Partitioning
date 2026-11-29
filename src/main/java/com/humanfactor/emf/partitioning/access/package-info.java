// SPDX-License-Identifier: EPL-2.0

/**
 * Pluggable transaction support (spec §11).
 *
 * <p>The {@link com.humanfactor.emf.partitioning.access.ModelAccessStrategy} SPI
 * lets the framework run either a plain-EMF path or an EMF Transaction path behind
 * one interface, so the adoption of EMF Transaction can be decided empirically
 * (§12.4). A strategy supplies two things the rest of the framework depends on:
 * the <em>change source</em> (eager {@code EContentAdapter} vs. batched transaction
 * listeners) feeding the maintenance core, and the <em>commit boundary</em> at
 * which enforcement runs. Everything else — algorithm, URIs, lazy load, eviction,
 * atomic multi-file save — is shared (§11.1).
 */
package com.humanfactor.emf.partitioning.access;
