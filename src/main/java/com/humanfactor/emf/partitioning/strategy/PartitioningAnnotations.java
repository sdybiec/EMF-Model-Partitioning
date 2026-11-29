// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.strategy;

/**
 * Constants for the Ecore {@code EAnnotation} that designates a containment
 * {@code EReference} as fragmenting (spec §4.1).
 *
 * <p>Example annotation on a reference:
 * <pre>
 *   source = "http://humanfactor.com/emf/partitioning"
 *   details: fragments = "true"
 *            [strategy   = "&lt;named-strategy&gt;"]   // optional override
 *            [granularity = "aggregate" | "object"]  // optional tuning hint
 * </pre>
 */
public final class PartitioningAnnotations {

    /** Annotation source URI: {@value}. */
    public static final String SOURCE = "http://humanfactor.com/emf/partitioning";

    /** Detail key; value {@code "true"} makes the containment reference fragmenting. */
    public static final String KEY_FRAGMENTS = "fragments";

    /** Optional detail key naming a strategy override for this feature. */
    public static final String KEY_STRATEGY = "strategy";

    /** Optional detail key hinting granularity (e.g. {@code aggregate}, {@code object}). */
    public static final String KEY_GRANULARITY = "granularity";

    private PartitioningAnnotations() {
        // constants only
    }
}
