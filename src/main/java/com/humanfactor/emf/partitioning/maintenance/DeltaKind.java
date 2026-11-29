// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.maintenance;

/**
 * The kinds of normalized change the maintenance core reacts to (spec §6.2).
 *
 * <p>Whether a given delta actually shifts a partition boundary depends on the
 * strategy (is the feature fragmenting?) and current membership — that condition
 * is evaluated by the core, not encoded here.
 */
public enum DeltaKind {

    /** An object was added to a containment feature (§6.2, rows 1–2). */
    CONTAINMENT_ADD,

    /** An object was removed from a containment feature (§6.2, row 3). */
    CONTAINMENT_REMOVE,

    /** An object moved across containers, possibly crossing a boundary (§6.2, row 4; reparent). */
    MOVE,

    /** A cross-reference was set (§6.2, row 5) — may become an inter-partition proxy. */
    CROSS_REFERENCE_SET,

    /** A cross-reference was cleared (§6.2, row 5) — may revert to intra-partition. */
    CROSS_REFERENCE_UNSET
}
