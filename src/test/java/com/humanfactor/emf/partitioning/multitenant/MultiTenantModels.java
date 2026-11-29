// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.multitenant;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.xmi.XMLResource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.testutil.EmfNav;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Fixture for the "server hosting many domain models in one {@code ResourceSet}"
 * use case (shape A: a single {@link DefaultPartitionManager} spanning several
 * independent model roots). Builds populated {@code Library} models so the
 * multi-tenant robustness suites — isolation, namespace/identity separation, and
 * thread-safety — can exercise several models side by side.
 */
final class MultiTenantModels {

    final LibraryMetamodel mm = new LibraryMetamodel();
    final DefaultPartitionManager mgr;
    final URI base;

    /** Which model each partition id belongs to (for eviction grouping, §7.3). */
    final Map<String, String> partitionToModel = new HashMap<>();

    /** Partitions per model: 1 root + one per branch (shelf/book are intra-partition). */
    static int partitionsPerModel(int branchCount) {
        return 1 + branchCount;
    }

    MultiTenantModels(URI base) {
        this.base = base;
        this.mgr = LibraryManagers.branchFragmenting(base, mm);
    }

    /** Build and partition one branch-fragmenting model per name (each {@code branches} branches). */
    static MultiTenantModels threeModels(URI base, List<String> names, int branches) {
        MultiTenantModels models = new MultiTenantModels(base);
        // Build every monolith before partitioning any, so maintenance never observes another
        // model's construction.
        Map<String, EObject> roots = new HashMap<>();
        for (String name : names) {
            roots.put(name, models.buildModel(name, branches));
        }
        for (String name : names) {
            models.partitionModel(name, roots.get(name));
        }
        return models;
    }

    /**
     * Build (but do not partition) a monolithic model named {@code name} with
     * {@code branchCount} branches, each holding one shelf and one book. The book
     * cross-references the previous branch's book, giving each model an
     * intra-model boundary-crossing reference. Returns the {@code Library} root.
     */
    EObject buildModel(String name, int branchCount) {
        Resource mono = mgr.resourceSet().createResource(base.appendSegment(name + ".xmi"));
        EObject library = mm.create(mm.library);
        EObject previousBook = null;
        for (int i = 0; i < branchCount; i++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, name + "-B" + i);
            EObject shelf = mm.create(mm.shelf);
            EObject book = mm.create(mm.book);
            mm.setName(book, name + "-Book" + i);
            mm.add(shelf, mm.books, book);
            mm.add(branch, mm.shelves, shelf);
            mm.add(library, mm.branches, branch);
            if (previousBook != null) {
                mm.add(book, mm.relatedBooks, previousBook); // cross-partition ref within this model
            }
            previousBook = book;
        }
        mono.getContents().add(library);
        return library;
    }

    /**
     * Partition the model rooted at {@code root}, recording which partitions belong
     * to model {@code name} in {@link #partitionToModel} so eviction can group by
     * model. Returns the ids of the partitions this model contributed.
     */
    Set<String> partitionModel(String name, EObject root) {
        Set<String> before = new LinkedHashSet<>();
        mgr.partitions().forEach(p -> before.add(p.id()));
        mgr.partition(root.eResource());
        Set<String> added = new LinkedHashSet<>();
        for (Partition p : mgr.partitions()) {
            if (!before.contains(p.id())) {
                added.add(p.id());
                partitionToModel.put(p.id(), name);
            }
        }
        return added;
    }

    /** Force the persisted id of {@code object} (used to provoke cross-model id collisions). */
    void forceId(EObject object, String id) {
        ((XMLResource) object.eResource()).setID(object, id);
    }

    /** The branch children of a library root. */
    List<EObject> branchesOf(EObject library) {
        return new ArrayList<>(EmfNav.list(library, mm.branches));
    }
}
