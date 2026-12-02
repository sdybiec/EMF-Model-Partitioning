// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.ArrayList;
import java.util.Collection;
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

    /** Index {@code partition} under all three keys (resource, id, fragment root). */
    void add(DefaultPartition partition) {
        byResource.put(partition.resource(), partition);
        byId.put(partition.id(), partition);
        byRoot.put(partition.root(), partition);
    }

    /** Remove {@code partition} from all three maps. */
    void remove(DefaultPartition partition) {
        byResource.remove(partition.resource());
        byId.remove(partition.id());
        byRoot.values().removeIf(each -> each == partition); // under whichever root object it was keyed
    }

    /** Index {@code partition} under its current root, after a reload replaced the root object (§7.3). */
    void rekeyRoot(DefaultPartition partition) {
        byRoot.values().removeIf(each -> each == partition);
        byRoot.put(partition.root(), partition);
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
