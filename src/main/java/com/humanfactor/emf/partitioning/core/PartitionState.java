// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.EnumSet;
import java.util.Set;

/**
 * Where a partition is in its life, held as one value with checked transitions (docs/research/design-review.md,
 * item 4). Before it, the state was read off the registry, {@code Resource.isLoaded()}, whether a file existed and
 * stub proxies, and nothing stopped a transition that made no sense: the {@code FORCE} dirty policy unloaded a
 * partition never saved, which then had no file to load again, and the save wrote its parent's reference to it.
 *
 * <pre>
 *            save                 evict
 *   NEW ───────────────▶ LOADED ◀──────────▶ EVICTED
 *    │                     │       reload       │
 *    └──── delete, release ┴────────────────────┴──▶ DELETED / RELEASED
 * </pre>
 *
 * Whether a partition has unsaved changes is separate: {@code Resource.isModified()}.
 */
enum PartitionState {
    /** Made in this session and never saved: no stored copy to load again. */
    NEW,
    /** Loaded, with a stored copy. */
    LOADED,
    /** Unloaded, its objects proxies; its stored copy is loaded again on access. */
    EVICTED,
    /** Deleted: its file, registry, index and catalog entries are gone. */
    DELETED,
    /** Released with its model ({@code releaseModel}): unloaded and forgotten, its files kept. */
    RELEASED;

    /** Whether a partition in this state may move to {@code next}. */
    boolean mayBecome(PartitionState next) {
        return next(this).contains(next);
    }

    private static Set<PartitionState> next(PartitionState from) {
        return switch (from) {
            case NEW -> EnumSet.of(NEW, LOADED, DELETED, RELEASED);
            case LOADED, EVICTED -> EnumSet.of(LOADED, EVICTED, DELETED, RELEASED);
            case DELETED, RELEASED -> EnumSet.noneOf(PartitionState.class);
        };
    }
}
