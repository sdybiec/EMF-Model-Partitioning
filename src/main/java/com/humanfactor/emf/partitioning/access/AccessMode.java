// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

/**
 * Selects the transaction-support strategy (spec §11). A single config switch;
 * everything else in the framework is identical between the two.
 */
public enum AccessMode {

    /** Plain EMF: eager {@code EContentAdapter}, per-partition locks, no-op access wrap (§11.3). */
    PLAIN,

    /** EMF Transaction: batched listeners, domain-wide lock, transactional access wrap (§11.3). */
    EMF_TRANSACTION
}
