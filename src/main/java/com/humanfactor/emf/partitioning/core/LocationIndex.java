// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.URIConverter;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.XMLResource;

import com.humanfactor.emf.partitioning.internal.IdList;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage;

/**
 * Where each object is stored: for each partition, the IDs of the objects its stored copy holds itself
 * (docs/research/design-review.md, section 9, lever 2). <b>Derived, not maintained</b>: the save writes a
 * partition's entry from what it writes, and a load from what it reads; nothing else does. A delete takes a
 * partition's entry out, and an undone delete puts it back, as for the catalog and the reverse-reference index.
 *
 * <p><b>Shared with other sessions</b> as every sidecar is: its shards merge on write ({@link ShardedSidecar#save}),
 * so a session's save writes only the entries it changed, and another session's stay. Correctness does not hang on
 * the stored copy all the same: a session's own copy holds what it has read and written, which covers every object
 * it has moved; the stored {@code href}s are kept current by the save; and an entry that is missing costs only that a
 * lookup finds nothing, and the proxy is followed where it points, as before the index existed.
 *
 * <p>It answers where an object is when the proxy that names it is out of date and its partition is not loaded: a
 * loaded partition answers for itself, through its ID map, and is asked first.
 *
 * <p>Stored like the reverse-reference index ({@link ReverseReferenceIndex}): keyed by partition, so a save writes
 * the one shard each partition it writes is in ({@link ShardedSidecar}), and the reverse map, by object, is derived
 * from every shard on the first lookup and kept in step after. A session that never follows an out-of-date proxy
 * never builds it. The entries cost about one ID, and a comma, an object.
 *
 * <p>A store written before this index existed has no entries for its partitions until each is saved again; a
 * lookup there finds nothing, and resolution falls back to what it did before.
 */
final class LocationIndex {

    /** The sidecar's name; shards are {@code location-index-<hh>.properties} beside the partitions. */
    static final String SIDECAR_PREFIX = "location-index";

    private final ShardedSidecar sidecar;

    /** Object ID to the partition whose stored copy holds it. Null until something asks. */
    private Map<String, String> partitionByObject;
    /** The entries read so far, split: the save asks the same partition's entry once for each href to it. */
    private final Map<String, Set<String>> read = new HashMap<>();

    LocationIndex(URIConverter converter, URI directory) {
        this(SidecarStore.fromSwitch(converter, directory));
    }

    /** Stored in {@code store}, in its format (ADR 0017). */
    LocationIndex(SidecarStore store) {
        this.sidecar = new ShardedSidecar(store, SIDECAR_PREFIX, SidecarPackage.Literals.LOCATION_ENTRY);
    }

    /**
     * Record that {@code partitionId}'s stored copy holds the objects {@code objectIds}, and no others, as a load reads
     * it or a save writes it. Drops the set {@link #objectsOf} kept of the entry, if any, and keeps none: the partition
     * is loaded, and a loaded partition answers for itself, through its ID map. Kept, one set for each partition a
     * session ever loads would hold about 100 bytes for every object of the model, however few stay resident.
     */
    void setPartitionObjects(String partitionId, Set<String> objectIds) {
        Set<String> kept = read.remove(partitionId);
        Set<String> previous = kept != null ? kept : stored(partitionId);
        if (previous.equals(objectIds)) {
            return; // nothing changed: do not dirty the shard, so a clean save writes nothing
        }
        if (objectIds.isEmpty()) {
            sidecar.remove(partitionId);
        } else {
            sidecar.put(partitionId, IdList.of(objectIds));
        }
        if (partitionByObject == null) {
            return; // no reverse map built, so nothing to keep in step
        }
        for (String object : previous) {
            partitionByObject.remove(object, partitionId);
        }
        for (String object : objectIds) {
            partitionByObject.put(object, partitionId);
        }
    }

    void removePartition(String partitionId) {
        setPartitionObjects(partitionId, Set.of());
    }

    /**
     * The objects recorded for {@code partitionId}; empty if none. Kept, until {@link #dropDerived}: a save asks the
     * same partition's entry once for each {@code href} into it.
     */
    Set<String> objectsOf(String partitionId) {
        return java.util.Collections.unmodifiableSet(read.computeIfAbsent(partitionId, this::stored));
    }

    /**
     * Read the shard that holds {@code partitionId}'s entry, keeping nothing derived from it: what a load reads before
     * it changes anything, so that a read that fails leaves the partition as it was.
     */
    void readEntry(String partitionId) {
        sidecar.get(partitionId);
    }

    /** {@code partitionId}'s entry as the sidecar holds it, in a set of its own. */
    private Set<String> stored(String partitionId) {
        IdList objects = (IdList) sidecar.get(partitionId);
        return objects == null || objects.isEmpty() ? Set.of() : objects.toSet();
    }

    /**
     * The partition whose stored copy holds {@code objectId}, or {@code null} if none is recorded. Builds the reverse
     * map from every shard the first time it is asked, and keeps it after.
     */
    String partitionOf(String objectId) {
        if (partitionByObject == null) {
            partitionByObject = new HashMap<>();
            // An object is in one partition's entry, except after a save that failed part way: the partition it
            // moved to was written and its entry changed, the one it left not yet, and still lists it as stored. The
            // entry this session changed is the current one, whatever the order (finding 63).
            List<Map.Entry<String, Object>> changed = new ArrayList<>();
            sidecar.entries().forEach((partitionId, objects) -> {
                if (sidecar.changedSinceSave(partitionId)) {
                    changed.add(Map.entry(partitionId, objects));
                } else {
                    map(partitionId, objects);
                }
            });
            changed.forEach(entry -> map(entry.getKey(), entry.getValue()));
        }
        return partitionByObject.get(objectId);
    }

    private void map(String partitionId, Object objects) {
        for (String object : ((IdList) objects).ids()) {
            if (!object.isEmpty()) {
                partitionByObject.put(object, partitionId);
            }
        }
    }

    /** Read every shard not read yet: what a plan that re-homes may look up, read before it changes anything. */
    void readAll() {
        sidecar.readAll();
    }

    /** The heap a map entry from an object to its partition holds: measured at about 93 bytes. */
    static final long OBJECT_ENTRY_BYTES = 96;
    /** The heap an object ID in a set {@link #objectsOf} keeps holds: its string and its place in the set. */
    static final long READ_ID_BYTES = 100;
    /** The heap one of those sets holds with nothing in it. */
    static final long READ_SET_BYTES = 80;

    ShardedSidecar sidecar() {
        return sidecar;
    }

    /**
     * An estimate of the heap held by what this index derives from its shards: the map from every object to its
     * partition, once something has asked, and the sets {@link #objectsOf} keeps (ADR 0017, step 3).
     */
    long derivedBytes() {
        long bytes = partitionByObject == null ? 0 : OBJECT_ENTRY_BYTES * partitionByObject.size();
        for (Set<String> objects : read.values()) {
            bytes += READ_SET_BYTES + READ_ID_BYTES * objects.size();
        }
        return bytes;
    }

    /** Drop what this index derives from its shards: each is built again from them when it is next asked for. */
    void dropDerived() {
        partitionByObject = null;
        read.clear();
    }

    /** Writes the shards that changed, and nothing at all when none did. */
    void save() {
        sidecar.save();
    }

    /**
     * The IDs of the objects {@code resource} holds itself, as its stored copy holds them: a child partition, loaded
     * or not, is its own. Resolves nothing.
     */
    static Set<String> objectIdsOf(Resource resource) {
        Set<String> ids = new LinkedHashSet<>();
        if (!(resource instanceof XMLResource xml)) {
            return ids;
        }
        for (var it = EcoreUtil.<EObject>getAllContents(resource, false); it.hasNext(); ) {
            EObject object = it.next();
            if (object.eIsProxy() || object.eResource() != resource) {
                it.prune(); // a child partition: its own entry names its objects
                continue;
            }
            String id = xml.getID(object);
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }
}
