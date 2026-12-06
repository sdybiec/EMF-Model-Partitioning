// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.eviction.EvictionMarks;

/**
 * The partition-level bookkeeping a {@link DefaultPartitionManager} keeps (ADR 0015): its registry of partitions
 * (L6), the containing-partition hints (L9), and its queued deletes (L10). The manager and its parts read and write
 * these records only through this interface, so that another representation can be put behind it:
 * {@link EmfBookkeeping}, the EMF model of ADR 0016, and {@link MapBookkeeping}, the Java maps it replaced, until they
 * are retired.
 *
 * <p>Each {@link DefaultPartition} stands in front of what it holds of its own (its lifecycle state, root, store token
 * and version), in its {@link PartitionCell}: under {@link EmfBookkeeping}, the partition's record. The eviction
 * manager's pins, holds and open scopes are behind {@link #evictionMarks()}; its LRU order stays in the eviction
 * manager. Not here: the sidecars (L7, L8, L12).
 *
 * <p><b>Threading.</b> Every method is called under the manager's structural lock (spec §10.1), except
 * {@link #recordContainingPartition}, which an unload calls without it.
 */
interface Bookkeeping {

    /**
     * The bookkeeping a new manager keeps: {@link EmfBookkeeping} (ADR 0016), or {@link MapBookkeeping} under
     * {@code -Dtessera.bookkeeping=map}. An internal switch, kept until the maps are retired so that the research
     * comparisons and any test can still run under them; not an option for applications.
     */
    static Bookkeeping create() {
        String which = System.getProperty("tessera.bookkeeping", "emf");
        return switch (which) {
            case "map" -> new MapBookkeeping();
            case "emf" -> new EmfBookkeeping();
            default -> throw new IllegalStateException("tessera.bookkeeping is " + which + ": expected map or emf");
        };
    }

    /**
     * Where a {@link com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager} installed in this manager keeps
     * its pins, holds and open scopes, or {@code null} to let it keep them itself.
     */
    default EvictionMarks evictionMarks() {
        return null;
    }

    // The registry (L6): every partition of every attached model, by resource, by id and by root object, kept in
    // lock-step. A partition is present under all three keys or none.

    /** Register {@code partition} under its resource, its id and its root. */
    void add(DefaultPartition partition);

    /** Take {@code partition} out of the registry, under every key. */
    void remove(DefaultPartition partition);

    /** Key {@code partition} under its current root, after a reload replaced the root object (§7.3). */
    void rekeyRoot(DefaultPartition partition);

    DefaultPartition byId(String id);

    /** The partition {@code resource} backs; {@code null} for {@code null}. */
    DefaultPartition byResource(Resource resource);

    DefaultPartition byRoot(EObject root);

    boolean containsId(String id);

    boolean containsRoot(EObject root);

    /** A live view of every partition, in the order registered; do not register or remove while iterating. */
    Collection<DefaultPartition> all();

    /** A copy of {@link #all()}, safe to iterate while a lazy load registers another partition. */
    List<DefaultPartition> snapshot();

    /** Every partition registered under its resource or its id, each once: for the invariant checks. */
    List<DefaultPartition> everyEntry();

    // The containing-partition hints (L9): for a partition, the partition whose list holds its root as a proxy,
    // recorded when that partition is loaded from disk, or when the child is evicted and leaves a proxy there. A hint
    // for the eviction pass of the child's next load; an entry outlived by a restructure only spares a partition
    // needlessly.

    /** Remember that {@code childId}'s root is held by {@code parentId}. Safe without the structural lock. */
    void recordContainingPartition(String childId, String parentId);

    /** The id of the partition last recorded as holding {@code childId}'s root, or {@code null}. */
    String containingPartitionId(String childId);

    /** A copy of every hint, child id to parent id. */
    Map<String, String> containingPartitions();

    // The queued deletes (L10): stored copies of deleted partitions, by normalized URI, in the order queued, that the
    // next save deletes.

    /** The delete queued for {@code uri}, or {@code null}. */
    QueuedDelete queuedDelete(URI uri);

    boolean isQueuedForDelete(URI uri);

    /** Queue {@code delete}, in place of one queued for its URI. */
    void queueDelete(QueuedDelete delete);

    /** Queue {@code delete} unless one is queued for its URI already. */
    void queueDeleteIfAbsent(QueuedDelete delete);

    /** Mark the delete queued for {@code uri} committed, in its place in the queue; nothing if none is queued. */
    void commitDelete(URI uri);

    /** Take the delete queued for {@code uri} off the queue: done, or undone. */
    void dequeueDelete(URI uri);

    /** A copy of the queue, in the order queued. The records are values: a later change does not show in them. */
    List<QueuedDelete> queuedDeletes();

    int queuedDeleteCount();

    /** A live, read-only view of the queued URIs, for {@link PendingDeleteGuard}, which reads it on every load. */
    Set<URI> queuedDeleteUris();
}
