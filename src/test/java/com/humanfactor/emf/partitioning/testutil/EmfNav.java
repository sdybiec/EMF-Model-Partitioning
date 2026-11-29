// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.testutil;

import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;

/**
 * Tiny EMF navigation helpers for tests, concentrating the unchecked cast of a many-valued feature's
 * value into one place so individual tests don't each carry a {@code @SuppressWarnings("unchecked")}.
 */
public final class EmfNav {

    private EmfNav() {
    }

    /** The (live) list held by a many-valued reference/attribute of {@code owner}. */
    @SuppressWarnings("unchecked")
    public static EList<EObject> list(EObject owner, EStructuralFeature feature) {
        return (EList<EObject>) owner.eGet(feature);
    }

    /** The {@code index}-th element of a many-valued feature (resolves a proxy element if present). */
    public static EObject get(EObject owner, EStructuralFeature feature, int index) {
        return list(owner, feature).get(index);
    }
}
