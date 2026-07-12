package com.humanfactor.emf.partitioning.core;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

/**
 * A single partition — an EMF {@link Resource} holding a disjoint, complete
 * subset of the model rooted at a fragment root (spec §1.2, §2).
 *
 * <p>A partition may be resident (loaded) or represented by lightweight proxies
 * until accessed (§7). It carries a version stamp for optimistic concurrency
 * (§10.2) and a dirty flag that drives the eviction policy (§7.3).
 */
public interface Partition {

    /**
     * Stable id of the fragment root; identifies both the partition and its
     * backing file (§9.1).
     */
    String id();

    /** The backing EMF resource (its contents may be unloaded ⇒ proxies). */
    Resource resource();

    /** The fragment-root object of this partition. */
    EObject root();

    /** Whether the resource is currently loaded in memory (vs. proxy, §7). */
    boolean isLoaded();

    /** Whether the partition has unsaved changes (drives dirty-eviction, §7.3). */
    boolean isDirty();

    /** Optimistic-concurrency version stamp (§10.2). */
    long version();
}
