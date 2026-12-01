// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.util.Map;

import org.eclipse.emf.ecore.xmi.XMLResource;

/**
 * The XMI load and save options every mode uses: monolith, hand-split and Tessera
 * (docs/research/experiment-plan.md, "What is held equal across modes"). This is the only place they are
 * written down.
 */
public final class XmiOptions {

    /**
     * Load options: {@link XMLResource#OPTION_DEFER_IDREF_RESOLUTION}. Without it, every reference to an
     * {@code xmi:id} the parser has not reached yet makes EMF scan the whole resource, so loading one
     * resource is quadratic in its objects (see the plan's decision log). The monolith and the hand-split
     * pass these to every load; Tessera gets them as its resource set's default load options, which its
     * read paths use.
     */
    public static final Map<Object, Object> LOAD = Map.of(XMLResource.OPTION_DEFER_IDREF_RESOLUTION, Boolean.TRUE);

    /**
     * Save options: none. Tessera saves every partition with {@code Collections.emptyMap()} internally,
     * which cannot be passed in from outside, so the other modes save with an empty map too.
     * {@code XmiOptionsTest} fails if this ever stops being empty.
     */
    public static final Map<Object, Object> SAVE = Map.of();

    private XmiOptions() {
    }
}
