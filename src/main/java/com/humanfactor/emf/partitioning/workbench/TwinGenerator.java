// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workbench;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.util.EcoreUtil;

/**
 * Builds a synthetic model, a <em>twin</em>, with the {@link ModelStatistics statistics} of a real one: the same
 * containment fan-outs and child classes, the same number of cross-reference targets per object and how far they
 * reach, and the same string lengths. No value of the real model is copied; strings are random letters.
 *
 * <p>The twin can be larger or smaller than the original: the scale multiplies how many children each root holds, and
 * everything below follows the measured distributions. Fan-outs are drawn from the distribution of owners at the same
 * containment level, so a recursive containment keeps its shape level by level. The same statistics, scale and seed always give the same twin.
 *
 * <p>The structural rules of the metamodel hold: multiplicity upper bounds, concrete classes (children take the
 * classes seen in the real model), and opposite references, of which only one side is generated so EMF keeps the
 * other. Constraints beyond the structure, such as a domain's own validators, are not enforced. The twin is built in
 * memory, so its size is bounded by the heap; generating straight into a store is a later step.
 *
 * @since 2.3.0
 */
public final class TwinGenerator {

    private static final String LETTERS = "abcdefghijklmnopqrstuvwxyz";

    private final ModelStatistics stats;
    private final double scale;
    private final Random random;

    /**
     * A generator.
     *
     * @param stats the statistics to match
     * @param scale how many times the original's size to make, through the roots' children; above 0
     * @param seed  the random seed
     */
    public TwinGenerator(ModelStatistics stats, double scale, long seed) {
        if (!(scale > 0)) {
            throw new IllegalArgumentException("scale must be above 0, got " + scale);
        }
        this.stats = stats;
        this.scale = scale;
        this.random = new Random(seed);
    }

    /**
     * Whether a twin generates this cross-reference. Derived, transient, container and unchangeable references are
     * left out, and of a pair of opposites only one side is generated, the single-valued one where there is one: EMF
     * sets the other.
     *
     * @param reference a non-containment reference
     * @return whether it is generated
     */
    static boolean generates(EReference reference) {
        if (reference.isContainment() || reference.isContainer() || reference.isDerived() || reference.isTransient()
                || !reference.isChangeable()) {
            return false;
        }
        EReference opposite = reference.getEOpposite();
        if (opposite == null || opposite.isContainment() || opposite.isContainer() || opposite.isDerived()
                || opposite.isTransient() || !opposite.isChangeable()) {
            return true;
        }
        if (reference.isMany() != opposite.isMany()) {
            // One-to-many: each target of the single-valued side has exactly one, which picking it keeps. Filling
            // the many side instead would take objects from each other, as EMF moves an object to its new owner.
            return !reference.isMany();
        }
        return StructureProfiler.label(reference).compareTo(StructureProfiler.label(opposite)) < 0;
    }

    /**
     * Builds the twin.
     *
     * @return its root objects
     */
    public List<EObject> generate() {
        List<EObject> roots = new ArrayList<>();
        List<EObject> preorder = new ArrayList<>();
        Map<EObject, Integer> depth = new IdentityHashMap<>();
        for (Map.Entry<EClass, Integer> entry : stats.rootClasses.entrySet()) {
            for (int i = 0; i < entry.getValue(); i++) {
                EObject root = EcoreUtil.create(entry.getKey());
                roots.add(root);
                build(root, 0, preorder, depth);
            }
        }
        Map<EObject, Integer> start = new IdentityHashMap<>();
        Map<EObject, Integer> end = new IdentityHashMap<>();
        for (int i = 0; i < preorder.size(); i++) {
            start.put(preorder.get(i), i);
        }
        for (int i = preorder.size() - 1; i >= 0; i--) {
            EObject o = preorder.get(i);
            int last = i + 1;
            for (EObject child : o.eContents()) {
                last = Math.max(last, end.get(child));
            }
            end.put(o, last);
        }
        Map<EClass, List<Integer>> byType = new HashMap<>();
        for (EObject source : preorder) {
            for (EReference reference : source.eClass().getEAllReferences()) {
                ModelStatistics.Histogram counts = stats.targets.get(reference);
                ModelStatistics.Histogram reach = stats.reach.get(reference);
                if (counts == null || reach == null || !generates(reference)) {
                    continue;
                }
                int k = counts.sample(random.nextDouble());
                k = Math.min(k, reference.isMany() ? bound(reference) : 1);
                List<Integer> candidates = byType.computeIfAbsent(reference.getEReferenceType(),
                        t -> indexOf(preorder, t));
                if (k == 0 || candidates.isEmpty()) {
                    continue;
                }
                Set<EObject> chosen = new LinkedHashSet<>(); // insertion order keeps a seed's twin the same
                for (int n = 0, tries = 0; n < k && tries < 4 * k; tries++) {
                    int level = depth.get(source);
                    int wanted = Math.min(reach.sample(random.nextDouble()), level);
                    EObject target = pick(candidates, preorder, start, end, source, level, wanted);
                    if (target != null && chosen.add(target)) {
                        n++;
                    }
                }
                if (reference.isMany()) {
                    @SuppressWarnings("unchecked")
                    List<EObject> list = (List<EObject>) source.eGet(reference);
                    list.addAll(chosen);
                } else {
                    source.eSet(reference, chosen.iterator().next());
                }
            }
        }
        return roots;
    }

    private void build(EObject object, int level, List<EObject> preorder, Map<EObject, Integer> depth) {
        preorder.add(object);
        depth.put(object, level);
        fillStrings(object);
        if (level > stats.maxDepth) {
            return; // a recursive metamodel cannot grow deeper than the original did
        }
        for (EReference reference : object.eClass().getEAllContainments()) {
            // The distribution for owners at this level, where the original had any; else the one over all levels.
            ModelStatistics.Histogram fanOut = stats.fanOutAtLevel.getOrDefault(reference, Map.of())
                    .getOrDefault(level, stats.fanOut.get(reference));
            Map<EClass, Integer> classes = stats.childClassesAtLevel.getOrDefault(reference, Map.of())
                    .getOrDefault(level, stats.childClasses.get(reference));
            if (fanOut == null || classes == null || reference.isDerived() || reference.isTransient()) {
                continue;
            }
            int n = fanOut.sample(random.nextDouble());
            if (level == 0) {
                double scaled = n * scale;
                n = (int) Math.floor(scaled) + (random.nextDouble() < scaled - Math.floor(scaled) ? 1 : 0);
            }
            n = Math.min(n, reference.isMany() ? bound(reference) : 1);
            for (int i = 0; i < n; i++) {
                EObject child = EcoreUtil.create(weighted(classes));
                if (reference.isMany()) {
                    @SuppressWarnings("unchecked")
                    List<EObject> list = (List<EObject>) object.eGet(reference);
                    list.add(child);
                } else {
                    object.eSet(reference, child);
                }
                build(child, level + 1, preorder, depth);
            }
        }
    }

    private void fillStrings(EObject object) {
        for (EAttribute attribute : object.eClass().getEAllAttributes()) {
            ModelStatistics.Histogram lengths = stats.stringLengths.get(attribute);
            if (lengths == null || attribute.isMany() || !attribute.isChangeable()) {
                continue;
            }
            int length = lengths.sample(random.nextDouble());
            StringBuilder value = new StringBuilder(length);
            for (int i = 0; i < length; i++) {
                value.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
            }
            object.eSet(attribute, value.toString());
        }
    }

    private EClass weighted(Map<EClass, Integer> classes) {
        int total = classes.values().stream().mapToInt(Integer::intValue).sum();
        int pick = random.nextInt(total);
        for (Map.Entry<EClass, Integer> entry : classes.entrySet()) {
            pick -= entry.getValue();
            if (pick < 0) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("unreachable");
    }

    private static int bound(EReference reference) {
        int upper = reference.getUpperBound();
        return upper < 0 ? Integer.MAX_VALUE : upper;
    }

    /** The positions, in preorder, of the objects a reference of this type can point to. */
    private static List<Integer> indexOf(List<EObject> preorder, EClass type) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < preorder.size(); i++) {
            if (type.isSuperTypeOf(preorder.get(i).eClass())) {
                out.add(i);
            }
        }
        return out;
    }

    /**
     * A random candidate whose lowest common ancestor with the source is at the wanted level: inside that ancestor's
     * subtree but outside the subtree of its child on the source's path (the source's own subtree, itself included,
     * when the wanted level is the source's). If there is none, the level above is tried, and so on up to the root.
     */
    private EObject pick(List<Integer> candidates, List<EObject> preorder, Map<EObject, Integer> start,
            Map<EObject, Integer> end, EObject source, int level, int wanted) {
        EObject[] path = new EObject[level + 1];
        for (EObject at = source; at != null; at = at.eContainer()) {
            path[--level + 1] = at;
        }
        for (int w = wanted; w >= 0; w--) {
            EObject ancestor = path[w];
            int from = lowerBound(candidates, start.get(ancestor));
            int to = lowerBound(candidates, end.get(ancestor));
            int skipFrom = to;
            int skipTo = to;
            if (w + 1 < path.length) { // leave out the branch the source is in
                skipFrom = lowerBound(candidates, start.get(path[w + 1]));
                skipTo = lowerBound(candidates, end.get(path[w + 1]));
            }
            int size = (to - from) - (skipTo - skipFrom);
            if (size > 0) {
                int i = from + random.nextInt(size);
                if (i >= skipFrom) {
                    i += skipTo - skipFrom;
                }
                return preorder.get(candidates.get(i));
            }
        }
        return null;
    }

    private static int lowerBound(List<Integer> sorted, int key) {
        int lo = 0;
        int hi = sorted.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted.get(mid) < key) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }
}
