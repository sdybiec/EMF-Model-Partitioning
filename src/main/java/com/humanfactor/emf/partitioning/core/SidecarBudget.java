// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The sidecars' memory budget (ADR 0017, step 3): what the catalog and the two indexes may keep in memory between
 * operations.
 *
 * <p>A sidecar keeps each shard it reads, and an index keeps what it derives from all of its shards: the location
 * index a map from every object to its partition, once a lookup misses, and the reverse index a map from every target
 * to its referrers, once a re-home asks. A session that re-homes reads both indexes whole, and at 10⁶ objects that
 * kept about 15 MB of shards, and the object map 93 MB more, for the rest of the session.
 *
 * <p>{@link #trim}, as the application's outermost operation closes, and after a partition loaded outside any
 * operation (a walk's, or EMF's own proxy resolution), brings what they hold within the budget, by
 * estimate: first it drops the derived maps, then the least recently used shards that hold none of this session's
 * changes. What it drops is a copy of what the store holds, read again when it is next needed, with any other
 * session's writes since. Within the budget, nothing is dropped, and a session keeps what it has read as before.
 * Never inside an operation, nor while a plan is applied: a plan reads the sidecar entries it needs before it changes
 * anything, so that a failed read stops it with nothing changed, and must find them still there.
 */
final class SidecarBudget {

    /** The internal system property that sets a new manager's budget, in bytes. */
    static final String SWITCH = "tessera.sidecarMemoryBudget";

    /** The budget by default: 16 MiB, which holds both indexes of a model of about 10⁶ objects whole. */
    static final long DEFAULT_BYTES = 16L << 20;

    private SidecarBudget() {
    }

    /** The budget {@link #SWITCH} sets, or {@link #DEFAULT_BYTES}. */
    static long fromSwitch() {
        Long bytes = Long.getLong(SWITCH);
        if (bytes != null && bytes < 0) {
            throw new IllegalStateException(SWITCH + " is " + bytes + ": a budget is 0 bytes or more");
        }
        return bytes == null ? DEFAULT_BYTES : bytes;
    }

    /** An estimate of the heap the three sidecars and what the indexes derive from them hold. */
    static long held(PartitionCatalog catalog, ReverseReferenceIndex references, LocationIndex locations) {
        return references.derivedBytes() + locations.derivedBytes() + catalog.sidecar().heldBytes()
                + references.sidecar().heldBytes() + locations.sidecar().heldBytes();
    }

    /**
     * Bring what the sidecars hold within {@code budget} bytes, by estimate: drop the indexes' derived maps, then the
     * shards that {@link ShardedSidecar#droppable can be dropped}, least recently used first, until within it or none
     * is left. A shard that holds a change of this session's is kept, whatever the budget.
     *
     * @return the estimate of what they hold after
     */
    static long trim(long budget, PartitionCatalog catalog, ReverseReferenceIndex references,
                     LocationIndex locations) {
        long held = held(catalog, references, locations);
        if (held <= budget) {
            return held;
        }
        references.dropDerived();
        locations.dropDerived();
        held = held(catalog, references, locations);
        if (held <= budget) {
            return held;
        }
        List<ShardedSidecar.Held> droppable = new ArrayList<>();
        catalog.sidecar().droppable(droppable);
        references.sidecar().droppable(droppable);
        locations.sidecar().droppable(droppable);
        droppable.sort(Comparator.comparingLong(ShardedSidecar.Held::lastUsed));
        for (ShardedSidecar.Held shard : droppable) {
            if (held <= budget) {
                break;
            }
            shard.sidecar().drop(shard.name());
            held -= shard.bytes();
        }
        return held;
    }
}
