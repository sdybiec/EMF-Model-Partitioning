package com.humanfactor.emf.partitioning.multitenant;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.xmi.XMLResource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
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

    /** Partitions per model: 1 root + one per branch (shelf/book are intra-partition). */
    static int partitionsPerModel(int branchCount) {
        return 1 + branchCount;
    }

    MultiTenantModels(URI base) {
        this.base = base;
        this.mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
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

    /** Force the persisted id of {@code object} (used to provoke cross-model id collisions). */
    void forceId(EObject object, String id) {
        ((XMLResource) object.eResource()).setID(object, id);
    }

    /** The branch children of a library root. */
    @SuppressWarnings("unchecked")
    List<EObject> branchesOf(EObject library) {
        return new ArrayList<>((List<EObject>) library.eGet(mm.branches));
    }
}
