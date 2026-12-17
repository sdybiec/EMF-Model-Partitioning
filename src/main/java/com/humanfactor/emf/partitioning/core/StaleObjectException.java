// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;

/**
 * A write to a dead copy: an object of a partition that was unloaded (evicted, refreshed or released) while the
 * application kept a reference to it. EMF's unload turns the objects into proxies in place; a write to one changes
 * nothing that is saved, so it would be lost without a trace (docs/research/design-review.md, item 5).
 * Re-navigate from a live root to the object's live copy, or hold its partition while you keep the object
 * ({@code DefaultPartitionManager.hold}). {@link StaleWritePolicy#IGNORE} restores the silent loss.
 */
public class StaleObjectException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /** The dead copy written to, or null; not serialized. */
    private final transient EObject object;

    /** The feature written, or null; not serialized. */
    private final transient EStructuralFeature feature;

    /** For a write described by {@code message}. */
    public StaleObjectException(String message) {
        this(message, null, null);
    }

    /**
     * For a write described by {@code message} to {@code feature} of the dead copy {@code object}.
     *
     * @since 2.5.0
     */
    public StaleObjectException(String message, EObject object, EStructuralFeature feature) {
        super(message);
        this.object = object;
        this.feature = feature;
    }

    /**
     * The dead copy the write was made to, or null if it is not known. It is a proxy: its {@code eProxyURI} names
     * the object, and {@code PartitionManager.current} gives its live copy, so an application can say which element
     * the lost change was for, or make the change again on the live copy.
     *
     * @since 2.5.0
     */
    public EObject object() {
        return object;
    }

    /**
     * The feature written, or null if it is not known.
     *
     * @since 2.5.0
     */
    public EStructuralFeature feature() {
        return feature;
    }
}
