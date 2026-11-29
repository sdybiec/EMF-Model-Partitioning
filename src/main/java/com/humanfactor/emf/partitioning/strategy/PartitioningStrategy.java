// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.strategy;

import java.util.Set;

import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;

/**
 * Decides where the containment hierarchy is broken into partitions (spec §4).
 *
 * <p>Only containment references may be fragmenting; cross-references never define
 * partitions (§4.3). Designations from Ecore {@code EAnnotation}s (§4.1) and the
 * programmatic {@link Builder} (§4.2) are <em>unioned</em>; the builder may also
 * <em>suppress</em> an annotated feature.
 *
 * <p>Two trivial strategies bound the space (§2): <em>no partitioning</em> (no
 * feature is fragmenting) and <em>total partitioning</em> (every containment
 * feature is fragmenting).
 */
public interface PartitioningStrategy {

    /**
     * Whether {@code containmentFeature} is a fragmenting edge — an object placed
     * through it becomes the fragment root of a new partition.
     *
     * <p>Contract (pseudo-code):
     * <pre>
     *   require containmentFeature.isContainment()          // §4.3
     *   return (isAnnotated(containmentFeature) OR includedByApi(containmentFeature))
     *          AND NOT isSuppressed(containmentFeature)
     * </pre>
     *
     * @param containmentFeature a containment {@code EReference}
     * @return {@code true} if the feature fragments the containment tree
     */
    boolean isFragmenting(EReference containmentFeature);

    /** @return every fragmenting feature known to this strategy. */
    Set<EReference> fragmentingFeatures();

    /** @return a new builder for the programmatic designation API (spec §4.2). */
    static Builder newBuilder() {
        return new DefaultPartitioningStrategyBuilder();
    }

    /**
     * Fluent builder for the programmatic designation API (spec §4.2). A concrete
     * builder is supplied by the framework implementation.
     */
    interface Builder {

        /** Mark a containment reference as fragmenting. */
        Builder fragmentOn(EReference containmentFeature);

        /** Remove/override a feature that was annotated as fragmenting (§4.2). */
        Builder suppress(EReference containmentFeature);

        /**
         * Union in every feature annotated per {@link PartitioningAnnotations}
         * in the given packages (§4.1).
         */
        Builder includeAnnotated(EPackage... packages);

        /** @return an immutable strategy reflecting the accumulated designations. */
        PartitioningStrategy build();
    }
}
