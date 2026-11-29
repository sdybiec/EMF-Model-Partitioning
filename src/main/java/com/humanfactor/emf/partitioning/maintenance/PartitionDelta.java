// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.maintenance;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;

/**
 * A single normalized change event that the maintenance core reacts to (spec §6.2).
 *
 * <p>The same delta type carries every row of the events→actions table; the core
 * decides the action from {@link #kind()} plus the strategy and current membership.
 *
 * @param kind             what changed (§6.2)
 * @param object           the object added/removed/moved, or the reference source
 * @param feature          the containment or cross-reference feature involved
 * @param relatedContainer for {@code MOVE}/{@code CONTAINMENT_*}: the (old or new)
 *                         container; for cross-reference kinds: the reference target.
 *                         May be {@code null}.
 */
public record PartitionDelta(
        DeltaKind kind,
        EObject object,
        EStructuralFeature feature,
        EObject relatedContainer) {
}
