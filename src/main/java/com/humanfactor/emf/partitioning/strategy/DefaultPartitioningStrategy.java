// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.strategy;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import org.eclipse.emf.ecore.EReference;

/**
 * Immutable {@link PartitioningStrategy} backed by a fixed set of fragmenting
 * containment references (spec §4). Obtain instances via {@link
 * PartitioningStrategy#newBuilder()}.
 */
final class DefaultPartitioningStrategy implements PartitioningStrategy {

    private final Set<EReference> fragmenting;

    DefaultPartitioningStrategy(Set<EReference> fragmenting) {
        this.fragmenting = Collections.unmodifiableSet(new LinkedHashSet<>(fragmenting));
    }

    @Override
    public boolean isFragmenting(EReference containmentFeature) {
        // The set only ever holds containment references, so a non-containment
        // (or null) feature simply is not a member — no throw needed (§4.3).
        return fragmenting.contains(containmentFeature);
    }

    @Override
    public Set<EReference> fragmentingFeatures() {
        return fragmenting;
    }
}
