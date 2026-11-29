// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Persists a dirty partition before {@code SAVE_THEN_EVICT} eviction (spec §7.3). Pluggable so
 * the persist honours the store's compare-and-set: the default writes unconditionally, but a
 * store-backed manager installs one that writes with an {@code If-Match} ETag CAS (§13.5).
 */
@FunctionalInterface
public interface DirtySaver {

    /**
     * Persist {@code partition}'s unsaved changes.
     *
     * @return {@code true} if it was persisted and may be evicted; {@code false} to keep it
     *         resident — e.g. a cross-host CAS conflict, where evicting would discard the local
     *         edits and unloading would leave the concurrent write intact
     */
    boolean trySave(Partition partition);
}
