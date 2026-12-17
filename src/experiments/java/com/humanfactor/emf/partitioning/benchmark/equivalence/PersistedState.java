// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.URIConverter;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.InternalEList;

import com.humanfactor.emf.partitioning.benchmark.UuidXmi;
import com.humanfactor.emf.partitioning.core.PersistedSidecars;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * Checks of what Tessera has persisted, read apart from the session under test: the stored partitions,
 * read one by one in a plain resource set through the session's {@code URIConverter} (so through the
 * object store when there is one), without resolving anything, and the persisted sidecars.
 * <ul>
 *   <li><b>The model's partitions are the stored ones.</b> Following the containment {@code href}s from the
 *       root's partition reaches every stored partition (no orphan) and only stored ones (none missing);</li>
 *   <li><b>the catalog lists them</b>, exactly, under the model's ID;</li>
 *   <li><b>the reverse-reference index is complete</b>: every ID a stored partition references in another
 *       partition is in that partition's index entry. Extra entries are harmless, a re-home rewriting a
 *       referrer it need not; a missing one leaves a moved object's referrer with a stale reference.</li>
 * </ul>
 * Run where the persisted state must be consistent: after a save, and after a reopen.
 */
final class PersistedState {

    private PersistedState() {
    }

    /** The violations, at most {@code limit} of them; empty if none. */
    static List<String> violations(Arm.Tessera tessera, int limit) {
        if (tessera.journalPending()) {
            // A save committed and has not finished writing in place: the store is what a fresh open makes of it,
            // which finishes the save first. Judge that, on a copy.
            return tessera.overRecoveredCopy(copy -> {
                copy.manager().attachModel(tessera.rootId()); // the open that finishes the save
                return violations(tessera, copy.manager().resourceSet().getURIConverter(), copy.base(), copy.stored(),
                        limit);
            });
        }
        return violations(tessera, tessera.manager().resourceSet().getURIConverter(), tessera.base(),
                tessera::storedPartitionIds, limit);
    }

    private static List<String> violations(Arm.Tessera tessera, URIConverter converter, URI base,
            java.util.function.Supplier<Set<String>> storedIds, int limit) {
        DefaultPartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        ResourceSet plain = UuidXmi.resourceSet(tessera.mm.pkg);
        plain.setURIConverter(converter);

        List<String> found = new ArrayList<>();
        Set<String> reached = new LinkedHashSet<>();
        Map<String, Set<String>> referenced = new HashMap<>();
        Deque<String> todo = new ArrayDeque<>(List.of(tessera.rootId()));
        while (!todo.isEmpty()) {
            String id = todo.pop();
            if (!reached.add(id)) {
                continue;
            }
            URI uri = resolver.partitionResourceUri(id);
            if (!converter.exists(uri, null)) {
                add(found, limit, "partition " + id + " is in the model (an href names it) but not stored");
                continue;
            }
            Resource resource = plain.getResource(uri, true);
            Set<String> targets = new TreeSet<>();
            for (var it = EcoreUtil.getAllContents(resource, false); it.hasNext(); ) {
                EObject object = (EObject) it.next();
                if (object.eIsProxy()) { // a containment proxy: a partition nested in this one
                    String child = resolver.fragmentRootIdIfPartition(((InternalEObject) object).eProxyURI().trimFragment());
                    if (child != null) {
                        todo.push(child);
                    }
                    continue;
                }
                for (EReference reference : object.eClass().getEAllReferences()) {
                    if (reference.isContainment() || reference.isContainer() || !reference.isChangeable()) {
                        continue;
                    }
                    Object value = object.eGet(reference, false);
                    if (reference.isMany()) {
                        for (var values = ((InternalEList<?>) value).basicIterator(); values.hasNext(); ) {
                            addTarget(values.next(), uri, targets);
                        }
                    } else {
                        addTarget(value, uri, targets);
                    }
                }
            }
            referenced.put(id, targets);
        }

        Set<String> stored = storedIds.get();
        for (String orphan : difference(stored, reached)) {
            add(found, limit, "partition " + orphan + " is stored but not in the model (an orphan)");
        }
        Set<String> cataloged = PersistedSidecars.catalogedPartitions(converter, base, tessera.rootId());
        if (!cataloged.equals(stored)) {
            add(found, limit, "the catalog lists " + difference(cataloged, stored) + " but not stored "
                    + difference(stored, cataloged));
        }
        Map<String, Set<String>> index = PersistedSidecars.indexTargets(converter, base);
        referenced.forEach((partition, targets) -> {
            Set<String> missing = difference(targets, index.getOrDefault(partition, Set.of()));
            if (!missing.isEmpty()) {
                add(found, limit, "the index misses partition " + partition + "'s references to " + missing);
            }
        });
        return found;
    }

    /**
     * A cross-partition target as the index records it: a proxy's fragment. Not a reference within the file:
     * where a many-valued reference holds references into other files too, XMI writes every entry as an
     * {@code href}, and one in the same file as {@code href="#id"}, which loads as a proxy to the file itself.
     */
    private static void addTarget(Object value, URI file, Set<String> targets) {
        if (value instanceof InternalEObject target && target.eIsProxy() && target.eProxyURI().fragment() != null
                && !target.eProxyURI().trimFragment().equals(file)) {
            targets.add(target.eProxyURI().fragment());
        }
    }

    private static Set<String> difference(Set<String> a, Set<String> b) {
        Set<String> rest = new TreeSet<>(a);
        rest.removeAll(b);
        return rest;
    }

    private static void add(List<String> found, int limit, String violation) {
        if (found.size() < limit) {
            found.add(violation);
        }
    }
}
