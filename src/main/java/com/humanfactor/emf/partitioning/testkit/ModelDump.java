// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.testkit;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;

/**
 * A model written as text, one line per object, for comparing a model in one resource with the same model under
 * Tessera: each object by its containment path from the root, with its class, its attribute values and its
 * references, a reference by its target's path. IDs, resources and partitions do not appear, so two stores of the same
 * logical model give the same lines.
 */
final class ModelDump {

    private ModelDump() {
    }

    /** The model under {@code root}, read whole: containment proxies are resolved, loading what they name. */
    static List<String> of(EObject root) {
        Map<EObject, String> paths = new IdentityHashMap<>();
        List<EObject> order = new ArrayList<>();
        collect(root, "/", paths, order);
        List<String> lines = new ArrayList<>(order.size());
        for (EObject object : order) {
            lines.add(line(object, paths));
        }
        return lines;
    }

    /** The packages of the classes in the model under {@code root}, by namespace URI. */
    static Map<String, EPackage> packagesOf(EObject root) {
        Map<String, EPackage> packages = new LinkedHashMap<>();
        add(packages, root);
        root.eAllContents().forEachRemaining(object -> add(packages, object));
        return packages;
    }

    private static void add(Map<String, EPackage> packages, EObject object) {
        EPackage ePackage = object.eClass().getEPackage();
        packages.putIfAbsent(ePackage.getNsURI(), ePackage);
    }

    private static void collect(EObject object, String path, Map<EObject, String> paths, List<EObject> order) {
        paths.put(object, path);
        order.add(object);
        for (EReference containment : object.eClass().getEAllContainments()) {
            if (containment.isTransient() || containment.isDerived()) {
                continue;
            }
            String prefix = (path.equals("/") ? "/" : path + "/") + containment.getName();
            if (containment.isMany()) {
                List<?> children = (List<?>) object.eGet(containment, true);
                for (int i = 0; i < children.size(); i++) {
                    collect((EObject) children.get(i), prefix + "[" + i + "]", paths, order);
                }
            } else {
                EObject child = (EObject) object.eGet(containment, true);
                if (child != null) {
                    collect(child, prefix, paths, order);
                }
            }
        }
    }

    private static String line(EObject object, Map<EObject, String> paths) {
        StringBuilder line = new StringBuilder(paths.get(object)).append(" : ").append(object.eClass().getName());
        for (EAttribute attribute : object.eClass().getEAllAttributes()) {
            if (stored(attribute) && object.eIsSet(attribute)) {
                line.append(" | ").append(attribute.getName()).append('=').append(object.eGet(attribute));
            }
        }
        for (EReference reference : object.eClass().getEAllReferences()) {
            if (reference.isContainment() || reference.isContainer() || !stored(reference)
                    || !object.eIsSet(reference)) {
                continue;
            }
            line.append(" | ").append(reference.getName()).append("->");
            if (reference.isMany()) {
                List<String> targets = new ArrayList<>();
                for (Object target : (List<?>) object.eGet(reference, true)) {
                    targets.add(target((EObject) target, paths));
                }
                line.append(targets);
            } else {
                line.append(target((EObject) object.eGet(reference, true), paths));
            }
        }
        return line.toString();
    }

    private static boolean stored(EStructuralFeature feature) {
        return !feature.isTransient() && !feature.isDerived() && !feature.isVolatile();
    }

    private static String target(EObject target, Map<EObject, String> paths) {
        if (target == null) {
            return "null";
        }
        String path = paths.get(target);
        if (path != null) {
            return path;
        }
        return target.eIsProxy() ? "(unresolved " + target.eClass().getName() + ")"
                : "(outside the model: " + target.eClass().getName() + ")";
    }
}
