package com.humanfactor.emf.partitioning.uri;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;

/**
 * Pluggable naming of partition resources (spec §9.1).
 *
 * <p>The default provider derives the file from the fragment root's stable id
 * ({@code partitions/{rootId}.xmi}), giving deterministic, catalog-free layout.
 * Custom providers can fold/namespace directories or target a remote store
 * backend (§13) — the self-describing URI scheme (§9.2) is backend-agnostic, so
 * only the scheme/authority changes.
 */
public interface PartitionUriProvider {

    /**
     * The resource URI that should hold {@code fragmentRoot}'s partition.
     *
     * <p>Default contract (pseudo-code):
     * <pre>
     *   id = stableId(fragmentRoot)                 // §9.3, required
     *   return base.appendSegment("partitions")
     *              .appendSegment(id + ".xmi")
     * </pre>
     */
    URI resourceUriFor(EObject fragmentRoot);
}
