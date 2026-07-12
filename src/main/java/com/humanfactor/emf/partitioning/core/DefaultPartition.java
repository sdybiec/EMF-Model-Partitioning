package com.humanfactor.emf.partitioning.core;

import java.util.Objects;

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
    private final Resource resource;
    private final EObject root;

    DefaultPartition(String id, Resource resource, EObject root) {
        this.id = Objects.requireNonNull(id, "id");
        this.resource = Objects.requireNonNull(resource, "resource");
        this.root = Objects.requireNonNull(root, "root");
    }

    @Override
    public String id() {
        return id;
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
        return 0L; // §10.2 version stamp — pending the concurrency component
    }
}
