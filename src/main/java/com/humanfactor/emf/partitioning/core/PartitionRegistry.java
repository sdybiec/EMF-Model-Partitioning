// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

/**
 * The manager's partition index: the three lookup maps a {@link DefaultPartition} is keyed under —
 * by backing {@link Resource}, by fragment-root id, and by fragment-root {@link EObject} — kept in
 * lock-step. A partition is always present under all three keys or none, so {@link #add} and
 * {@link #remove} write/clear all three together; centralizing that invariant here means no call site
 * can register a partition in two maps but forget the third.
 *
 * <p><b>Not thread-safe.</b> It holds no lock of its own — every access goes through the manager's
 * structural lock (spec §10.1), like the {@code ResourceSet} it mirrors. Insertion order is preserved
 * (backing {@link LinkedHashMap}) so iteration is deterministic.
 */
final class PartitionRegistry {

    private final Map<Resource, DefaultPartition> byResource = new LinkedHashMap<>();
    private final Map<String, DefaultPartition> byId = new LinkedHashMap<>();
    /**
     * Keyed by the root <em>object</em>, which unloading and reloading replace ({@link DefaultPartition#root()}):
     * {@link #rekeyRoot} adds the reloaded root, and the keys are held weakly, so an old root, which still holds
     * its whole unloaded tree, is never kept alive by this index. (The unload itself runs without the manager's
     * lock, so it cannot remove the key.) While a partition is unloaded its root is a proxy that is not a key;
     * the manager finds such a partition by the proxy's URI.
     */
    private final Map<EObject, DefaultPartition> byRoot = new WeakHashMap<>();
    /**
     * The root object each partition is keyed under in {@link #byRoot}: one at a time, as {@link #add} and
     * {@link #rekeyRoot} are the only writers. Held weakly too, so that this index, like {@code byRoot}, never keeps
     * an old root alive. Without it, finding a partition's key meant scanning {@code byRoot}, at every reload: 4.3%
     * of a read workload's time at 1,107 partitions, and more with every partition (design review, section 14).
     */
    private final Map<DefaultPartition, WeakReference<EObject>> keyedRoot = new IdentityHashMap<>();

    /** Index {@code partition} under all three keys (resource, id, fragment root). */
    void add(DefaultPartition partition) {
        byResource.put(partition.resource(), partition);
        byId.put(partition.id(), partition);
        keyRoot(partition);
    }

    /** Remove {@code partition} from all three maps. */
    void remove(DefaultPartition partition) {
        byResource.remove(partition.resource());
        byId.remove(partition.id());
        unkeyRoot(partition);
    }

    /** Index {@code partition} under its current root, after a reload replaced the root object (§7.3). */
    void rekeyRoot(DefaultPartition partition) {
        keyRoot(partition);
    }

    /** Key {@code partition} under its current root, and no longer under the root it was keyed under before. */
    private void keyRoot(DefaultPartition partition) {
        unkeyRoot(partition);
        EObject root = partition.root();
        byRoot.put(root, partition);
        keyedRoot.put(partition, new WeakReference<>(root));
    }

    /**
     * Drop {@code partition}'s root key. An old root that has been collected has left {@code byRoot} already; one
     * that another partition was keyed under since keeps that key.
     */
    private void unkeyRoot(DefaultPartition partition) {
        WeakReference<EObject> keyed = keyedRoot.remove(partition);
        EObject old = keyed == null ? null : keyed.get();
        if (old != null && byRoot.get(old) == partition) {
            byRoot.remove(old);
        }
    }

    DefaultPartition byId(String id) {
        return byId.get(id);
    }

    DefaultPartition byResource(Resource resource) {
        return resource == null ? null : byResource.get(resource);
    }

    DefaultPartition byRoot(EObject root) {
        return byRoot.get(root);
    }

    boolean containsId(String id) {
        return byId.containsKey(id);
    }

    boolean containsRoot(EObject root) {
        return byRoot.containsKey(root);
    }

    /** A live view of all partitions in insertion order; do not structurally modify while iterating. */
    Collection<DefaultPartition> all() {
        return byResource.values();
    }

    /** A stable snapshot, safe to iterate while a lazy load registers another partition mid-loop. */
    /** Every partition in either map, each once: where the maps agree, as {@link #snapshot()}. */
    List<DefaultPartition> everyEntry() {
        Set<DefaultPartition> each = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        each.addAll(byResource.values());
        each.addAll(byId.values());
        return new ArrayList<>(each);
    }

    List<DefaultPartition> snapshot() {
        return new ArrayList<>(byResource.values());
    }
}
