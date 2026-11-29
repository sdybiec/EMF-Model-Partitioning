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
 */
final class DefaultPartition implements Partition {

    private final String id;
    private final String modelId;
    private final Resource resource;
    private final EObject root;
    private final AtomicLong version = new AtomicLong();
    private volatile String storeToken; // the store's native token (ETag) last observed, §13.2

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
        return root;
    }

    @Override
    public boolean isLoaded() {
        return resource.isLoaded();
    }

    @Override
    public boolean isDirty() {
        return resource.isModified();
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
