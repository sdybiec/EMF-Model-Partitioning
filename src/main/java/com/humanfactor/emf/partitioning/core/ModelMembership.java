// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.xmi.XMLResource;

/**
 * Whether an object is in its model: the one answer the save, the eviction saver and the invariants share
 * (docs/research/design-review.md, §2 and §3). Before it, five places judged this, by three different tests, and
 * disagreed about a partition loaded by its URI.
 *
 * <p>Judged by following the object's containers, resolving nothing, to where they end:
 * <ul>
 *   <li>at a proxy: a persisted parent, not loaded ({@link Standing#UNDER_PERSISTED_PARENT});</li>
 *   <li>at the root of a model ({@link Standing#IN_MODEL});</li>
 *   <li>at the root of another partition, which has no container because it was loaded by its URI (a referrer
 *       being re-homed, {@code resolve(URI)}) and not reached through its parent yet
 *       ({@link Standing#UNLINKED}): navigation links it again;</li>
 *   <li>at an object removed from its container since the last save ({@link Standing#REMOVED}), recognised by
 *       identity, or, for a partition's root evicted and loaded again since, by its id, if it was removed and not
 *       added back (a move); and anywhere that is not the model with such a removal on the way, as EMF
 *       Transaction's change description holds what a redo removed;</li>
 *   <li>anywhere else ({@link Standing#DETACHED}): held by something that is not the model, or by nothing, with
 *       no removal recorded.</li>
 * </ul>
 * A moved object is removed from one container and added to another, so it is among the removals too; that says
 * nothing about where it is now, so a removal counts only where the containers end, not on the way.
 */
final class ModelMembership {

    /** Where an object stands relative to its model. */
    enum Standing {
        /** Its containers lead to the root of its model. */
        IN_MODEL,
        /** Its containers lead to a proxy: a parent that is persisted and not loaded. */
        UNDER_PERSISTED_PARENT,
        /** Its containers lead to the root of a partition loaded by its URI, not yet linked to its parent. */
        UNLINKED,
        /** Its containers lead to an object removed from its container since the last save. */
        REMOVED,
        /** Its containers lead to something that is not the model, or to nothing. */
        DETACHED;

        /** Whether an object standing so is in its model: it stays, and the save keeps its partition. */
        boolean inModel() {
            return this == IN_MODEL || this == UNDER_PERSISTED_PARENT || this == UNLINKED;
        }
    }

    private final Bookkeeping bookkeeping;
    private final Set<EObject> removals = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<String> removedIds = new HashSet<>();

    /**
     * Judging against {@code removals}, the objects removed from a container since the last save, of which
     * {@code moves} were added to another.
     */
    ModelMembership(Bookkeeping bookkeeping, Collection<EObject> removals, Collection<EObject> moves) {
        this.bookkeeping = bookkeeping;
        this.removals.addAll(removals);
        Set<EObject> moved = Collections.newSetFromMap(new IdentityHashMap<>());
        moved.addAll(moves);
        for (EObject removed : removals) {
            String id = moved.contains(removed) ? null : idOf(removed);
            if (id != null) {
                this.removedIds.add(id);
            }
        }
    }

    /** Where {@code object} stands. Resolves nothing. */
    Standing of(EObject object) {
        EObject top = object;
        boolean removalOnTheWay = removals.contains(top);
        for (int depth = 0; depth < 10_000; depth++) {
            InternalEObject container = ((InternalEObject) top).eInternalContainer();
            if (container == null) {
                break;
            }
            if (container.eIsProxy()) {
                return Standing.UNDER_PERSISTED_PARENT;
            }
            top = container;
            removalOnTheWay |= removals.contains(top);
        }
        DefaultPartition owner = bookkeeping.byRoot(top);
        if (removals.contains(top) || owner != null && removedIds.contains(owner.id())) {
            return Standing.REMOVED;
        }
        if (owner != null && owner.id().equals(owner.modelId())) {
            return Standing.IN_MODEL;
        }
        if (owner != null) {
            return Standing.UNLINKED;
        }
        // Not the model: a removal on the way, held by EMF Transaction's change description after a redo, say.
        return removalOnTheWay ? Standing.REMOVED : Standing.DETACHED;
    }

    /** Where {@code partition}'s root stands; a partition not loaded is persisted, so in its model. */
    Standing of(DefaultPartition partition) {
        return partition.isLoaded() ? of(partition.root()) : Standing.UNDER_PERSISTED_PARENT;
    }

    /** An object's id: its proxy's fragment, if it is one; else what its resource records. */
    private static String idOf(EObject object) {
        if (object.eIsProxy()) {
            var uri = ((InternalEObject) object).eProxyURI();
            return uri == null ? null : uri.fragment();
        }
        return object.eResource() instanceof XMLResource xml ? xml.getID(object) : null;
    }
}
