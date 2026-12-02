// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

/**
 * Default {@link Partition} backed by an EMF {@link Resource} (spec §2).
 *
 * <p>Load and dirty state are read from the resource; the version stamp (§10.2)
 * is a placeholder until the concurrency component is implemented.
 *
 * <p><b>The root follows the resource.</b> Unloading a resource (eviction, §7.3) turns its objects into proxies
 * in place, and a reload brings back <em>new</em> objects. So {@link #root()} is the resource's content while it
 * is loaded, and while it is not, the small proxy the manager's resource put in the root's place on unload (the
 * same one its parent's containment list now holds), which resolves to the reloaded root. A root captured once at
 * registration would instead have kept the whole unloaded tree in memory, and stayed a dead proxy after a reload.
 */
final class DefaultPartition implements Partition {

    private final String id;
    private final String modelId;
    private final Resource resource;
    /** The root last seen loaded; while unloaded, the proxy that stands for it (see {@link #unloaded}). */
    private volatile EObject root;
    private final AtomicLong version = new AtomicLong();
    private volatile String storeToken; // the store's native token (ETag) last observed, §13.2
    private volatile PartitionState state;

    DefaultPartition(String id, String modelId, Resource resource, EObject root, PartitionState state) {
        this(id, modelId, resource, root);
        this.state = Objects.requireNonNull(state, "state");
    }

    DefaultPartition(String id, String modelId, Resource resource, EObject root) {
        this.id = Objects.requireNonNull(id, "id");
        this.modelId = Objects.requireNonNull(modelId, "modelId");
        this.resource = Objects.requireNonNull(resource, "resource");
        this.root = Objects.requireNonNull(root, "root");
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String modelId() {
        return modelId;
    }

    @Override
    public Resource resource() {
        return resource;
    }

    @Override
    public EObject root() {
        if (resource.isLoaded() && !resource.getContents().isEmpty()) {
            EObject current = resource.getContents().get(0);
            if (current != root) {
                root = current; // reloaded: a new object
            }
            return current;
        }
        return root;
    }

    /** Called on unload with the empty proxy that now stands for the root, so the old tree is not kept. */
    /** Where this partition is in its life. */
    PartitionState state() {
        PartitionState current = state;
        return current != null ? current : resource.isLoaded() ? PartitionState.LOADED : PartitionState.EVICTED;
    }

    /**
     * Move to {@code next}.
     *
     * @throws IllegalStateException if this partition's state may not become {@code next}: a bug, or an
     *         application acting on a partition behind the manager's back
     */
    synchronized void moveTo(PartitionState next) {
        PartitionState current = state();
        if (!current.mayBecome(next)) {
            throw new IllegalStateException("partition " + id + " cannot go from " + current + " to " + next);
        }
        state = next;
    }

    @Override
    public boolean isStored() {
        return state() != PartitionState.NEW;
    }

    void unloaded(EObject rootProxy) {
        root = rootProxy;
    }

    @Override
    public boolean isLoaded() {
        return resource.isLoaded();
    }

    @Override
    public boolean isDirty() {
        // An unloaded partition has no edits in memory to lose. Unloading a modification-tracking resource
        // marks it modified (it removes the contents), and treating that as dirty made SAVE_THEN_EVICT save the
        // now-empty resource over the partition's file.
        return resource.isLoaded() && resource.isModified();
    }

    @Override
    public long version() {
        return version.get();
    }

    /** Update the optimistic version stamp after a successful save (§10.2). */
    void setVersion(long value) {
        version.set(value);
    }

    /** The store's native concurrency token (ETag) last observed for this partition (§13.2). */
    String storeToken() {
        return storeToken;
    }

    /** Record the store token seen on load or returned by a conditional write (§13.5). */
    void setStoreToken(String token) {
        this.storeToken = token;
    }
}
