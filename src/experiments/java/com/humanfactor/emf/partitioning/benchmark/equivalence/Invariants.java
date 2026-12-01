// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;

/**
 * Structural invariants of a model, checked on the Tessera arm beside the comparison with the monolith
 * (docs/research/experiment-plan.md, workstream 5), in the spirit of the workload's
 * {@code LibraryVerifier} but over EMF's reflective API, so they hold for any metamodel:
 * <ul>
 *   <li><b>no dangling references</b>: every non-containment reference resolves to a loaded object;</li>
 *   <li><b>opposites consistent</b>: for every reference with an opposite, each target holds the source
 *       in that opposite.</li>
 * </ul>
 * Resolving loads every partition the references reach, so the caller runs it with eviction suspended
 * ({@link Arm#unbounded}).
 */
final class Invariants {

    private Invariants() {
    }

    /** The violations under {@code root}, at most {@code limit} of them; empty if none. */
    static List<String> violations(EObject root, int limit) {
        List<String> found = new ArrayList<>();
        visit(root, found, limit);
        return found;
    }

    private static void visit(EObject object, List<String> found, int limit) {
        if (found.size() >= limit) {
            return;
        }
        String id = Arm.idOf(object);
        for (EReference reference : object.eClass().getEAllReferences()) {
            if (reference.isContainment() || reference.isContainer() || reference.isTransient()
                    || reference.isDerived()) {
                continue;
            }
            for (EObject target : targets(object, reference)) {
                if (target.eIsProxy()) {
                    found.add("dangling: " + id + "." + reference.getName() + " -> " + Arm.idOf(target));
                    continue;
                }
                EReference opposite = reference.getEOpposite();
                if (opposite != null && !targets(target, opposite).contains(object)) {
                    found.add("opposite: " + id + "." + reference.getName() + " -> " + Arm.idOf(target)
                            + ", but " + Arm.idOf(target) + "." + opposite.getName() + " lacks " + id);
                }
            }
        }
        for (EObject child : object.eContents()) {
            visit(child, found, limit);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<EObject> targets(EObject owner, EReference reference) {
        Object value = owner.eGet(reference, true);
        if (reference.isMany()) {
            return List.copyOf((List<EObject>) value);
        }
        return value == null ? List.of() : List.of((EObject) value);
    }
}
