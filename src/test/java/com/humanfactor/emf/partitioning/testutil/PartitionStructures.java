// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.testutil;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.util.EcoreUtil;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Test helpers for canonicalizing a partitioned model's structure in an id-independent way, so tests
 * can compare or assert on the grouping of objects into partitions.
 *
 * <p><b>Membership by resource, not by reachability.</b> A non-resolving
 * {@code EcoreUtil.getAllContents(root, false)} still walks already-loaded cross-resource containment
 * — fragment children stay wired into their parent in memory after a save — so walking from a model
 * root would count a child under both its own partition and its ancestor's. These helpers attribute
 * an object to a partition only when that partition's {@code resource()} actually holds it
 * ({@code object.eResource() == partition.resource()}), which is the correct disjoint grouping. This
 * subtlety was originally duplicated across three test classes; it lives here once.
 */
public final class PartitionStructures {

    private PartitionStructures() {
    }

    /** The value of an object's {@code name} attribute, or {@code null} if it has none / is unset. */
    public static String nameOf(EObject object) {
        EStructuralFeature name = object.eClass().getEStructuralFeature("name");
        return name == null ? null : (String) object.eGet(name);
    }

    /** The sorted names of the named objects this partition's own resource holds. */
    public static List<String> memberNames(Partition partition) {
        List<String> names = new ArrayList<>();
        for (var it = EcoreUtil.getAllContents(partition.root(), false); it.hasNext(); ) {
            EObject object = (EObject) it.next();
            if (object.eResource() != partition.resource()) {
                continue; // belongs to another partition's resource (a loaded fragment child)
            }
            String name = nameOf(object);
            if (name != null) {
                names.add(name);
            }
        }
        names.sort(null);
        return names;
    }

    /** A partition's id-independent signature — its sorted member names, e.g. {@code "[C1, C2]"}. */
    public static String signature(Partition partition) {
        return memberNames(partition).toString();
    }

    /** The set of per-partition signatures across all partitions (order-independent comparison). */
    public static Set<String> signatures(Collection<? extends Partition> partitions) {
        Set<String> signatures = new TreeSet<>();
        for (Partition p : partitions) {
            signatures.add(signature(p));
        }
        return signatures;
    }

    /** Every named object across all partitions, one entry per (partition, object) attribution. */
    public static List<String> allMemberNames(Collection<? extends Partition> partitions) {
        List<String> all = new ArrayList<>();
        for (Partition p : partitions) {
            all.addAll(memberNames(p));
        }
        return all;
    }
}
