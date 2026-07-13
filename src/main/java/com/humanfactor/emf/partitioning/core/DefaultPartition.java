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

    /**
     * The id of the top-level root partition of the model this partition belongs
     * to (spec §10.5). Every partition of one domain model shares this, so a whole
     * model can be released or deleted as a unit and grouped for eviction fairness.
     */
    String modelId() {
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
}
