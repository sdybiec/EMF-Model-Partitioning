// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workbench;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;

/**
 * The statistics of a model that drive Tessera's costs, measured without keeping any of the model's values: how many
 * children each containment holds and of which classes, how many targets each cross-reference has and how far they
 * reach, and how long string values are. A {@link TwinGenerator} builds synthetic models from them.
 *
 * <p>How far a cross-reference reaches is measured as the depth of the lowest common ancestor of its source and its
 * target in the containment tree: 0 when they share only the root, larger when the target is close by. Partitions are
 * subtrees, so a twin that keeps this distribution keeps the share of references that stay inside a partition under
 * any choice of fragmenting references.
 *
 * <p>Not yet captured: hubs (objects that many others reference) beyond what the depth distribution implies, and
 * values other than string lengths.
 *
 * @since 2.3.0
 */
public final class ModelStatistics {

    /** The model's root classes, with how many roots of each. */
    final Map<EClass, Integer> rootClasses = new LinkedHashMap<>();
    /** For each containment reference, per owner: how many children (a histogram of counts). */
    final Map<EReference, Histogram> fanOut = new LinkedHashMap<>();
    /** For each containment reference, the concrete classes of its children, with how many of each. */
    final Map<EReference, Map<EClass, Integer>> childClasses = new LinkedHashMap<>();
    /**
     * As {@link #fanOut}, for owners at each containment level (the roots at 0). A recursive containment, such as a
     * library of libraries, holds many children near the root and none below: one distribution over every level
     * would give the root a leaf's count.
     */
    final Map<EReference, Map<Integer, Histogram>> fanOutAtLevel = new LinkedHashMap<>();
    /** As {@link #childClasses}, for owners at each containment level. */
    final Map<EReference, Map<Integer, Map<EClass, Integer>>> childClassesAtLevel = new LinkedHashMap<>();
    /** For each cross-reference, per owner: how many targets. */
    final Map<EReference, Histogram> targets = new LinkedHashMap<>();
    /** For each cross-reference, the depth of the source's and target's lowest common ancestor. */
    final Map<EReference, Histogram> reach = new LinkedHashMap<>();
    /** For each string attribute, the lengths of its values. */
    final Map<EAttribute, Histogram> stringLengths = new LinkedHashMap<>();
    /** Objects of each concrete class. */
    final Map<EClass, Integer> classCounts = new LinkedHashMap<>();
    /** Cross-reference values whose target lies outside the measured model; a twin leaves these out. */
    long outside;
    /** The deepest containment level seen, the roots being level 0. */
    int maxDepth;
    /** Containment references held by some object that is not a root. */
    final java.util.Set<EReference> belowRoot = new java.util.HashSet<>();
    /** Classes with an instance that is not a root. */
    final java.util.Set<EClass> nonRootClasses = new java.util.HashSet<>();

    private ModelStatistics() {
    }

    /**
     * Measures a model.
     *
     * @param roots the model's root objects
     * @return its statistics
     */
    public static ModelStatistics of(Collection<? extends EObject> roots) {
        ModelStatistics stats = new ModelStatistics();
        Map<EObject, EObject[]> paths = new IdentityHashMap<>(); // each object's ancestors, root first, itself last
        List<EObject> all = new ArrayList<>();
        for (EObject root : roots) {
            stats.rootClasses.merge(root.eClass(), 1, Integer::sum);
            paths.put(root, new EObject[] {root});
            all.add(root);
            root.eAllContents().forEachRemaining(o -> {
                EObject[] parent = paths.get(o.eContainer());
                EObject[] path = java.util.Arrays.copyOf(parent, parent.length + 1);
                path[parent.length] = o;
                paths.put(o, path);
                stats.maxDepth = Math.max(stats.maxDepth, parent.length);
                all.add(o);
            });
        }
        for (EObject object : all) {
            EClass eClass = object.eClass();
            stats.classCounts.merge(eClass, 1, Integer::sum);
            boolean root = object.eContainer() == null;
            if (!root) {
                stats.nonRootClasses.add(eClass);
            }
            for (EReference reference : eClass.getEAllReferences()) {
                if (reference.isDerived() || reference.isTransient() || reference.isContainer()) {
                    continue;
                }
                List<EObject> values = values(object, reference);
                if (reference.isContainment()) {
                    int level = paths.get(object).length - 1;
                    stats.fanOut.computeIfAbsent(reference, r -> new Histogram()).add(values.size());
                    stats.fanOutAtLevel.computeIfAbsent(reference, r -> new TreeMap<>())
                            .computeIfAbsent(level, l -> new Histogram()).add(values.size());
                    if (!root) {
                        stats.belowRoot.add(reference);
                    }
                    for (EObject child : values) {
                        stats.childClasses.computeIfAbsent(reference, r -> new LinkedHashMap<>())
                                .merge(child.eClass(), 1, Integer::sum);
                        stats.childClassesAtLevel.computeIfAbsent(reference, r -> new TreeMap<>())
                                .computeIfAbsent(level, l -> new LinkedHashMap<>())
                                .merge(child.eClass(), 1, Integer::sum);
                    }
                } else if (TwinGenerator.generates(reference)) {
                    stats.targets.computeIfAbsent(reference, r -> new Histogram()).add(values.size());
                    EObject[] source = paths.get(object);
                    for (EObject target : values) {
                        EObject[] targetPath = paths.get(target);
                        if (targetPath == null || targetPath[0] != source[0]) {
                            stats.outside++;
                            continue;
                        }
                        int common = 0;
                        while (common < source.length && common < targetPath.length
                                && source[common] == targetPath[common]) {
                            common++;
                        }
                        stats.reach.computeIfAbsent(reference, r -> new Histogram()).add(common - 1);
                    }
                }
            }
            for (EAttribute attribute : eClass.getEAllAttributes()) {
                if (attribute.isDerived() || attribute.isTransient()
                        || attribute.getEAttributeType().getInstanceClass() != String.class) {
                    continue;
                }
                for (Object value : attributeValues(object, attribute)) {
                    stats.stringLengths.computeIfAbsent(attribute, a -> new Histogram())
                            .add(((String) value).length());
                }
            }
        }
        return stats;
    }

    @SuppressWarnings("unchecked")
    static List<EObject> values(EObject object, EReference reference) {
        if (!object.eIsSet(reference)) {
            return List.of();
        }
        Object value = object.eGet(reference, false);
        if (reference.isMany()) {
            return (List<EObject>) value;
        }
        return value == null ? List.of() : List.of((EObject) value);
    }

    private static List<?> attributeValues(EObject object, EAttribute attribute) {
        if (!object.eIsSet(attribute)) {
            return List.of();
        }
        Object value = object.eGet(attribute);
        if (attribute.isMany()) {
            return ((List<?>) value).stream().filter(v -> v != null).toList();
        }
        return value == null ? List.of() : List.of(value);
    }

    /** All the objects measured. */
    public long objects() {
        return classCounts.values().stream().mapToLong(Integer::longValue).sum();
    }

    /** Cross-reference values measured, those leaving the model included. */
    public long crossReferences() {
        return reach.values().stream().mapToLong(Histogram::count).sum() + outside;
    }

    /**
     * How a statistic of the {@link #summary()} is expected to change in a twin generated at the given scale: counts
     * of objects and references grow with the scale, except the roots, which a twin keeps; the roots' own fan-outs
     * grow with it; every other mean stays the same.
     *
     * @param key   a key of the summary
     * @param scale the twin's scale
     * @return the expected ratio of the twin's value to the original's
     */
    public double expectedRatio(String key, double scale) {
        for (EClass c : classCounts.keySet()) {
            if (key.equals("objects of " + c.getName())) {
                return nonRootClasses.contains(c) ? scale : 1;
            }
        }
        for (EReference r : fanOut.keySet()) {
            if (key.equals("children per " + StructureProfiler.label(r) + ", mean")) {
                return belowRoot.contains(r) ? 1 : scale;
            }
        }
        return key.endsWith(", mean") || key.endsWith(", mean depth") ? 1 : scale;
    }

    /**
     * A summary of the statistics a twin is meant to match, keyed by a readable name, in a stable order. Two models'
     * summaries can be compared line by line.
     *
     * @return the summary
     */
    public Map<String, Double> summary() {
        Map<String, Double> out = new TreeMap<>();
        out.put("objects", (double) objects());
        out.put("cross-references", (double) crossReferences());
        classCounts.forEach((c, n) -> out.put("objects of " + c.getName(), (double) n));
        fanOut.forEach((r, h) -> out.put("children per " + StructureProfiler.label(r) + ", mean", h.mean()));
        targets.forEach((r, h) -> out.put("targets per " + StructureProfiler.label(r) + ", mean", h.mean()));
        reach.forEach((r, h) -> out.put("reach of " + StructureProfiler.label(r) + ", mean depth", h.mean()));
        stringLengths.forEach((a, h) -> out.put("length of " + a.getEContainingClass().getName() + "."
                + a.getName() + ", mean", h.mean()));
        return out;
    }

    /** A histogram of non-negative whole numbers, sampled in proportion to how often each was seen. */
    static final class Histogram {
        private final TreeMap<Integer, Long> counts = new TreeMap<>();
        private long total;
        private long sum;

        void add(int value) {
            counts.merge(value, 1L, Long::sum);
            total++;
            sum += value;
        }

        long count() {
            return total;
        }

        double mean() {
            return total == 0 ? 0 : (double) sum / total;
        }

        /** A value drawn with the observed frequencies, given a uniform number in [0, 1). */
        int sample(double u) {
            long pick = (long) (u * total);
            for (Map.Entry<Integer, Long> e : counts.entrySet()) {
                pick -= e.getValue();
                if (pick < 0) {
                    return e.getKey();
                }
            }
            return counts.isEmpty() ? 0 : counts.lastKey();
        }
    }
}
