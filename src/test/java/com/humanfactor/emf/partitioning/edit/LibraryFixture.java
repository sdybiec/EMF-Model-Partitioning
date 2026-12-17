// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.edit.provider.ComposedAdapterFactory;
import org.eclipse.emf.edit.provider.ReflectiveItemProviderAdapterFactory;

/**
 * A library of {@value #BRANCHES} branches, each a partition with one shelf of one book, stored; and managers over it,
 * with or without an eviction budget.
 */
public final class LibraryFixture {

    public static final int BRANCHES = 6;

    public final LibraryMetamodel mm = new LibraryMetamodel();
    public final URI base;
    public final String rootId;
    public final List<String> branchIds = new ArrayList<>();

    public LibraryFixture(Path dir) {
        base = URI.createFileURI(dir.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = model(mm);
        monolith.getContents().add(library);
        rootId = builder.partition(monolith).id();
        builder.save();
        mm.many(library, mm.branches).forEach(branch -> branchIds.add(builder.partitionOf(branch).id()));
    }

    /** The library model, in memory: each branch with one shelf of one book. */
    public static EObject model(LibraryMetamodel mm) {
        EObject library = mm.create(mm.library);
        for (int b = 0; b < BRANCHES; b++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "Branch " + b);
            EObject shelf = mm.create(mm.shelf);
            EObject book = mm.create(mm.book);
            mm.setName(book, "Book " + b);
            mm.add(shelf, mm.books, book);
            mm.add(branch, mm.shelves, shelf);
            mm.add(library, mm.branches, branch);
        }
        return library;
    }

    /** A manager over the library; with an eviction manager keeping {@code budget} partitions, if above 0. */
    public DefaultPartitionManager open(int budget) {
        DefaultPartitionManager manager = LibraryManagers.branchFragmenting(base, mm);
        if (budget > 0) {
            DefaultEvictionManager eviction = new DefaultEvictionManager();
            eviction.setResidentBudget(budget);
            manager.installEviction(eviction);
        }
        return manager;
    }

    public EObject root(DefaultPartitionManager manager) {
        return manager.attachModel(rootId).root();
    }

    public EObject branch(EObject root, int b) {
        return mm.many(root, mm.branches).get(b);
    }

    /** Reads branch {@code b}'s name, loading its partition. */
    public String read(EObject root, int b) {
        return mm.getName(branch(root, b));
    }

    public boolean loaded(DefaultPartitionManager manager, int b) {
        Partition partition = manager.partitionById(branchIds.get(b));
        return partition != null && partition.isLoaded();
    }

    public EAttribute name(EObject object) {
        return (EAttribute) object.eClass().getEStructuralFeature("name");
    }

    public static ComposedAdapterFactory adapterFactory() {
        return new ComposedAdapterFactory(new ReflectiveItemProviderAdapterFactory());
    }
}
