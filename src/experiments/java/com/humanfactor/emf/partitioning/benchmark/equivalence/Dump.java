// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.InternalEList;

/**
 * The canonical dump the arms are compared on (docs/research/experiment-plan.md, workstream 5,
 * "Checkpoints"): one line per object, sorted by ID. A line holds the object's class; its container's
 * ID, containment feature and index; every attribute as a canonical string; and every non-containment
 * reference as the ordered list of target IDs.
 *
 * <p>The in-memory dump reads references without resolving them, so it loads only what containment needs,
 * and names an unloaded target by its proxy's ID. A proxy's ID is right even when its location is stale
 * (a target that moved to another file), so the dump after every reopen also <b>resolves</b> every
 * reference: a target that no longer resolves is written {@code !id}, and the arms must agree on that
 * too.
 */
final class Dump {

    private Dump() {
    }

    /** The dump of everything under {@code root}, walking containment (which loads every partition). */
    static List<String> of(EObject root) {
        return of(root, false);
    }

    /** As {@link #of(EObject)}; with {@code resolve}, every reference is resolved, and a dangling one marked. */
    static List<String> of(EObject root, boolean resolve) {
        Map<String, String> lines = new TreeMap<>();
        visit(root, null, null, -1, lines, resolve);
        return new ArrayList<>(lines.values());
    }

    private static String target(Object value, boolean resolve) {
        EObject target = (EObject) value;
        if (resolve && target != null && target.eIsProxy()) {
            return "!" + Arm.idOf(target); // still a proxy after resolving: the reference dangles
        }
        return Arm.idOf(target);
    }

    private static void visit(EObject object, String containerId, String feature, int index, Map<String, String> lines,
                              boolean resolve) {
        String id = Arm.idOf(object);
        StringBuilder line = new StringBuilder(id).append(" | ").append(object.eClass().getName())
                .append(" | in ").append(containerId).append('.').append(feature).append('[').append(index).append(']');
        for (EAttribute attribute : object.eClass().getEAllAttributes()) {
            if (attribute.isTransient() || attribute.isDerived()) {
                continue;
            }
            line.append(" | ").append(attribute.getName()).append('=');
            if (!object.eIsSet(attribute)) {
                line.append('-');
            } else if (attribute.isMany()) {
                List<String> values = new ArrayList<>();
                for (Object value : (List<?>) object.eGet(attribute)) {
                    values.add(EcoreUtil.convertToString(attribute.getEAttributeType(), value));
                }
                line.append(values);
            } else {
                line.append(EcoreUtil.convertToString(attribute.getEAttributeType(), object.eGet(attribute)));
            }
        }
        for (EReference reference : object.eClass().getEAllReferences()) {
            if (reference.isContainment() || reference.isContainer() || reference.isTransient() || reference.isDerived()) {
                continue;
            }
            line.append(" | ").append(reference.getName()).append("->");
            if (reference.isMany()) {
                List<String> targets = new ArrayList<>();
                List<?> values = resolve ? (List<?>) object.eGet(reference)
                        : ((InternalEList<?>) object.eGet(reference, false)).basicList();
                for (int i = 0; i < values.size(); i++) {
                    // Read each target's ID as soon as it resolves: resolving the next one may load a
                    // partition and evict this one's, turning it back into a proxy.
                    targets.add(target(values.get(i), resolve));
                }
                line.append(targets);
            } else {
                line.append(target(object.eGet(reference, resolve), resolve));
            }
        }
        String previous = lines.put(id, line.toString());
        if (previous != null) {
            lines.put(id, previous + " || DUPLICATE ID " + line);
        }
        for (EReference containment : object.eClass().getEAllContainments()) {
            if (containment.isMany()) {
                List<?> children = (List<?>) object.eGet(containment);
                for (int i = 0; i < children.size(); i++) {
                    visit((EObject) children.get(i), id, containment.getName(), i, lines, resolve);
                }
            } else if (object.eGet(containment) instanceof EObject child) {
                visit(child, id, containment.getName(), 0, lines, resolve);
            }
        }
    }

    /** The first line where two dumps differ, as a two-line diff, or {@code null} if they are equal. */
    static String firstDifference(List<String> expected, List<String> actual) {
        int n = Math.min(expected.size(), actual.size());
        for (int i = 0; i < n; i++) {
            if (!expected.get(i).equals(actual.get(i))) {
                return "- " + expected.get(i) + "\n+ " + actual.get(i);
            }
        }
        if (expected.size() != actual.size()) {
            return expected.size() > actual.size() ? "- " + expected.get(n) + "\n+ (missing)" : "- (missing)\n+ " + actual.get(n);
        }
        return null;
    }
}
