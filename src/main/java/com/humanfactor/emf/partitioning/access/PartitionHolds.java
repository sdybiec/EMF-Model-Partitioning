// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import java.util.Collection;
import java.util.Set;

import org.eclipse.emf.common.util.URI;

/**
 * What the partition manager lets its access strategy do to keep partitions resident
 * ({@link ModelAccessStrategy#attach}): for a strategy that keeps state about the model beyond a
 * transaction, as an undo history does, whose recorded changes must be replayed onto live objects,
 * not onto the dead copies an evicted partition leaves (spec §7.3, §11.3).
 *
 * <p>Holds go to the eviction manager installed when they are taken; with none installed nothing is
 * evicted, and a hold does nothing.
 */
public interface PartitionHolds {

    /**
     * The ids of the partitions that hold {@code notifiers}: model objects, or resources. Proxies, and
     * anything outside this manager's partitions, are skipped.
     */
    Set<String> partitionIdsOf(Collection<?> notifiers);

    /**
     * Keep the partitions with {@code partitionIds} resident until the returned release is run; ids of
     * partitions this manager does not know are skipped. Holds are counted: a release releases only its
     * own, and running it twice does nothing.
     */
    Runnable hold(Set<String> partitionIds);

    /**
     * The URI a proxy should carry now: {@code proxyUri} with its partition replaced by the loaded partition that
     * holds its target, if that is another; else {@code proxyUri}. For a strategy that keeps proxies beyond a
     * transaction, as an undo history does in its recorded changes: a split or merge moves objects to other
     * partitions, and rewrites the proxies in loaded partitions, not those. Loads nothing.
     */
    default URI relocated(URI proxyUri) {
        return proxyUri;
    }

    /**
     * Begin an operation of the application's, such as a write: until the returned scope is closed, eviction keeps
     * the partitions it changes loaded, and evicts only unchanged ones (DefaultEvictionManager.operation). With no
     * eviction manager that has operations, the scope does nothing.
     */
    default AutoCloseable operation() {
        return () -> { };
    }
}
