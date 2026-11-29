// SPDX-License-Identifier: EPL-2.0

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
 *
 * <p><b>A provider is half of a pair.</b> It is the write side; the read side is the
 * {@link PartitionUriResolver}, which is all a load has to go on, because a partition's location is
 * derived from its fragment-root id and not recorded anywhere (ADR 0005). So a provider must name
 * exactly {@code resolver.partitionResourceUri(stableId(fragmentRoot))} — install the two together
 * (see {@code DefaultPartitionManager}'s four-argument constructor), which checks they agree on every
 * partition it creates. Two consequences worth stating: a custom layout is a change to the resolver
 * that the provider follows, not the other way round; and no provider can put two fragment roots in
 * one resource, because §9.2 names the file after the target root's own id.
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
