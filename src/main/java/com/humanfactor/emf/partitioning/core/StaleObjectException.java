// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

/**
 * A write to a dead copy: an object of a partition that was unloaded (evicted, refreshed or released) while the
 * application kept a reference to it. EMF's unload turns the objects into proxies in place; a write to one changes
 * nothing that is saved, so it would be lost without a trace (docs/research/design-review.md, item 5).
 * Re-navigate from a live root to the object's live copy, or hold its partition while you keep the object
 * ({@code DefaultPartitionManager.hold}). {@link StaleWritePolicy#IGNORE} restores the silent loss.
 */
public class StaleObjectException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /** For a write described by {@code message}. */
    public StaleObjectException(String message) {
        super(message);
    }
}
