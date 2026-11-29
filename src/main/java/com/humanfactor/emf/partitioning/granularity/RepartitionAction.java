// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.granularity;

/**
 * The outcome of a granularity evaluation for a partition (spec §14.3).
 */
public enum RepartitionAction {

    /** Leave the partition as-is. */
    NONE,

    /** Promote a separable sub-aggregate to its own partition (§14.3–14.4). */
    SPLIT,

    /** Inline a cooled child partition back into its parent (§14.3). */
    MERGE,

    /** Move some children to a sibling partition (§14.3). */
    REBALANCE
}
