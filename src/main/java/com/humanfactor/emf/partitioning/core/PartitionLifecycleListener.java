// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.List;

/**
 * Told when partitions leave memory and come back (ADR 0019), so that an application can drop what it holds of an
 * evicted partition and refresh what it shows. Registered with {@link DefaultPartitionManager#addLifecycleListener}.
 *
 * <ul>
 *   <li><b>When:</b> {@link #evicted} after each eviction pass that evicted something, once for the pass;
 *       {@link #reloaded} after a partition evicted before has been loaded again. Never in the middle of an unload or
 *       a load.</li>
 *   <li><b>Where:</b> on the thread whose access or operation set the pass or the load off, inside the manager's
 *       call. An application with a UI thread hands the event over itself.</li>
 *   <li><b>What a listener may do:</b> read the model. Eviction is suspended while listeners run, so a read that
 *       loads a partition starts no further pass. It must not write: under EMF Transaction it may run inside a
 *       transaction.</li>
 * </ul>
 *
 * <p>An evicted partition's objects are dead copies: proxies that keep their URI. {@link PartitionManager#current}
 * gives the live object that replaces one.
 *
 * @since 2.5.0
 */
public interface PartitionLifecycleListener {

    /** {@code partitions} were evicted by one pass: their objects the application still holds are dead copies. */
    default void evicted(List<Partition> partitions) {
    }

    /** {@code partition}, evicted before, has been loaded again: its objects are new. */
    default void reloaded(Partition partition) {
    }
}
