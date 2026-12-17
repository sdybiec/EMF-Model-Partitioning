// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.util.EcoreUtil;

import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * Façade over a partitioned model (spec §3). Owns the shared {@link ResourceSet},
 * applies the {@link PartitioningStrategy}, and coordinates migration, proxy
 * resolution, and enforcement.
 *
 * <p>All model access is expected to go through the configured
 * {@code ModelAccessStrategy} (§11), which supplies the change source and defines
 * the commit boundary at which {@link #save()} enforces partitioning.
 */
public interface PartitionManager {

    /** Install the strategy that decides fragmenting boundaries (§4). */
    void setStrategy(PartitioningStrategy strategy);

    /** The shared resource set holding all partitions. */
    ResourceSet resourceSet();

    /**
     * Partition a monolithic model into partitions (spec §5) and return the root
     * partition.
     *
     * <p>Pseudo-code — a single O(N) walk of the containment tree:
     * <pre>
     *   root = monolithic.rootObject
     *   assignStableIdsWhereMissing(root)                 // §9.3
     *   walk(obj = root, part = newPartition(root)):
     *     assign(obj, part)                               // membership
     *     for (feature, child) in containmentChildren(obj):
     *       if strategy.isFragmenting(feature):
     *         walk(child, newPartition(child))            // new file
     *       else:
     *         walk(child, part)                           // same file
     *   rewriteCrossBoundaryReferencesAsProxies()         // §9.2
     *   saveAndEvictCompletedPartitions()                 // bound migration memory
     *   return part(root)
     * </pre>
     */
    Partition partition(Resource monolithic);

    /** The partition currently holding {@code object}. */
    Partition partitionOf(EObject object);

    /**
     * Resolve a possibly inter-partition proxy, loading its partition on demand
     * (§7.2). Delegates to standard EMF proxy resolution over the shared
     * {@link ResourceSet}.
     */
    EObject resolve(URI proxyUri);

    /**
     * The live object {@code object} stands for (ADR 0019). An object of a loaded partition is itself; one of an
     * evicted partition, which the application kept, is a dead copy, a proxy that keeps its URI, and this resolves it,
     * loading its partition if need be. {@code null} if the object is gone: deleted since, or {@code null} itself.
     *
     * @since 2.5.0
     */
    default EObject current(EObject object) {
        if (object == null || !object.eIsProxy()) {
            return object;
        }
        EObject live = EcoreUtil.resolve(object, resourceSet());
        return live == object || live.eIsProxy() ? null : live;
    }

    /**
     * Enforce partitioning and persist at the commit boundary (spec §6.3
     * enforcement phase).
     *
     * <p>Pseudo-code:
     * <pre>
     *   reconcileDeltas()                                 // create/delete/re-home
     *   rewriteAffectedProxies()
     *   atomicMultiFileCommit(dirtyPartitions)            // Layer-2, §13.5
     *   assert invariants §6.4
     * </pre>
     */
    void save();
}
