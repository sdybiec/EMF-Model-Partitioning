// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

/**
 * {@link Bookkeeping} in Java maps, as Tessera kept it before ADR 0016: the {@link PartitionRegistry} and two maps
 * beside it. Chosen by {@code -Dtessera.bookkeeping=map} ({@link Bookkeeping#create}), for the research comparisons,
 * until it is retired.
 */
final class MapBookkeeping implements Bookkeeping {

    private final PartitionRegistry registry = new PartitionRegistry();
    /** Concurrent, as an unload writes it without the manager's lock. */
    private final Map<String, String> containingPartition = new ConcurrentHashMap<>();
    private final Map<URI, QueuedDelete> queuedDeletes = new LinkedHashMap<>();
    private final Set<URI> queuedDeleteUris = Collections.unmodifiableSet(queuedDeletes.keySet());

    @Override
    public void add(DefaultPartition partition) {
        registry.add(partition);
    }

    @Override
    public void remove(DefaultPartition partition) {
        registry.remove(partition);
    }

    @Override
    public void rekeyRoot(DefaultPartition partition) {
        registry.rekeyRoot(partition);
    }

    @Override
    public DefaultPartition byId(String id) {
        return registry.byId(id);
    }

    @Override
    public DefaultPartition byResource(Resource resource) {
        return registry.byResource(resource);
    }

    @Override
    public DefaultPartition byRoot(EObject root) {
        return registry.byRoot(root);
    }

    @Override
    public boolean containsId(String id) {
        return registry.containsId(id);
    }

    @Override
    public boolean containsRoot(EObject root) {
        return registry.containsRoot(root);
    }

    @Override
    public Collection<DefaultPartition> all() {
        return registry.all();
    }

    @Override
    public List<DefaultPartition> snapshot() {
        return registry.snapshot();
    }

    @Override
    public List<DefaultPartition> everyEntry() {
        return registry.everyEntry();
    }

    @Override
    public void recordContainingPartition(String childId, String parentId) {
        containingPartition.put(childId, parentId);
    }

    @Override
    public String containingPartitionId(String childId) {
        return containingPartition.get(childId);
    }

    @Override
    public Map<String, String> containingPartitions() {
        return Map.copyOf(containingPartition);
    }

    @Override
    public QueuedDelete queuedDelete(URI uri) {
        return queuedDeletes.get(uri);
    }

    @Override
    public boolean isQueuedForDelete(URI uri) {
        return queuedDeletes.containsKey(uri);
    }

    @Override
    public void queueDelete(QueuedDelete delete) {
        queuedDeletes.put(delete.uri, delete);
    }

    @Override
    public void queueDeleteIfAbsent(QueuedDelete delete) {
        queuedDeletes.putIfAbsent(delete.uri, delete);
    }

    @Override
    public void commitDelete(URI uri) {
        queuedDeletes.computeIfPresent(uri, (key, delete) -> delete.committedCopy());
    }

    @Override
    public void dequeueDelete(URI uri) {
        queuedDeletes.remove(uri);
    }

    @Override
    public List<QueuedDelete> queuedDeletes() {
        return List.copyOf(queuedDeletes.values());
    }

    @Override
    public int queuedDeleteCount() {
        return queuedDeletes.size();
    }

    @Override
    public Set<URI> queuedDeleteUris() {
        return queuedDeleteUris;
    }
}
