// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.batch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.PartitionWalk;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A batch job with no UI, under an eviction budget: an import that adds 120 branches (a partition each, 1,200 books)
 * to a stored library, and a transformation that renames every book. The example in the batch jobs guide.
 *
 * <p>Each test measures what the job keeps in memory: the partitions loaded, and the objects in loaded resources,
 * counted without loading anything. What bounds them: new objects become partitions only when saved, so an import
 * saves each batch; and a changed partition stays loaded until its operation ends, so a transformation runs one
 * operation per part of the model. An object the job writes to in every batch is held.
 */
class BatchJobExampleTest {

    private static final int BUDGET = 4;
    private static final int BRANCHES = 120;
    private static final int BATCH = 10;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;
    private long peakPartitions;
    private long peakObjects;

    /** The library as stored before the job: one branch, "Reference", whose one book the import links to. */
    @BeforeEach
    void storeTheLibrary() {
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("library.xmi"));
        EObject library = mm.create(mm.library);
        EObject reference = mm.create(mm.branch);
        mm.setName(reference, "Reference");
        EObject shelf = mm.create(mm.shelf);
        EObject index = mm.create(mm.book);
        mm.setName(index, "Index");
        mm.add(shelf, mm.books, index);
        mm.add(reference, mm.shelves, shelf);
        mm.add(library, mm.branches, reference);
        monolith.getContents().add(library);
        rootId = builder.partition(monolith).id();
        builder.save();
    }

    private DefaultPartitionManager open() {
        DefaultPartitionManager manager = LibraryManagers.branchFragmenting(base, mm);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(BUDGET);
        manager.installEviction(eviction);
        return manager;
    }

    /** One record of the input: a branch with two shelves of five books. */
    private EObject read(int record) {
        EObject branch = mm.create(mm.branch);
        mm.setName(branch, "Branch " + record);
        for (int s = 0; s < 2; s++) {
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            for (int b = 0; b < 5; b++) {
                EObject book = mm.create(mm.book);
                mm.setName(book, "Book " + record + "." + s + "." + b);
                mm.add(shelf, mm.books, book);
            }
        }
        return branch;
    }

    private EObject firstBook(EObject branch) {
        return mm.many(mm.many(branch, mm.shelves).get(0), mm.books).get(0);
    }

    private EObject index(EObject library) {
        return firstBook(mm.many(library, mm.branches).get(0));
    }

    private void importInBatches(DefaultPartitionManager manager, boolean saveEachBatch) {
        EObject library = manager.attachModel(rootId).root();
        EObject index = index(library);
        // snippet:start batch-import
        try (DefaultEvictionManager.Hold held = manager.hold(index)) { // written in every batch: keep it live
            for (int start = 0; start < BRANCHES; start += BATCH) {
                try (DefaultEvictionManager.Operation operation = manager.operation()) {
                    for (int record = start; record < Math.min(BRANCHES, start + BATCH); record++) {
                        EObject branch = read(record);
                        mm.add(library, mm.branches, branch);
                        mm.add(index, mm.relatedBooks, firstBook(branch));
                        sample(manager); // snippet:hide
                    }
                }
                if (saveEachBatch) { // snippet:hide
                manager.save(); // the batch's branches become partitions, which eviction can then let go
                } // snippet:hide
                sample(manager); // snippet:hide
            }
        }
        manager.save();
        // snippet:end batch-import
    }

    @Test
    void anImportThatSavesEachBatchKeepsOneBatchInMemory() {
        importInBatches(open(), true);

        assertTrue(peakObjects < 300, "about one batch of 130 objects, and the root's list: " + peakObjects);
        assertTrue(peakPartitions <= BUDGET, "loaded partitions: " + peakPartitions);
        assertStored(BRANCHES * 10 + 1, BRANCHES);
    }

    @Test
    void anImportSavedOnlyAtTheEndKeepsEverythingInMemory() {
        importInBatches(open(), false);

        assertTrue(peakObjects > BRANCHES * 13, "every imported object, in the root's resource: " + peakObjects);
        assertTrue(peakPartitions <= 2, "nothing became a partition before the save: " + peakPartitions);
        assertStored(BRANCHES * 10 + 1, BRANCHES);
    }

    private void transform(DefaultPartitionManager manager) {
        EObject library = manager.attachModel(rootId).root();
        // snippet:start batch-transform
        int branches = mm.many(library, mm.branches).size();
        for (int b = 0; b < branches; b++) {
            try (DefaultEvictionManager.Operation operation = manager.operation()) { // one branch's changes
                EObject branch = mm.many(library, mm.branches).get(b);
                try (PartitionWalk walk = manager.walk(branch)) {
                    while (walk.hasNext()) {
                        EObject object = walk.next();
                        if (object.eClass() == mm.book) {
                            mm.setName(object, mm.getName(object).toUpperCase());
                            sample(manager); // snippet:hide
                        }
                    }
                }
            } // closing it lets the pass save the branch and evict it
        }
        manager.save();
        // snippet:end batch-transform
    }

    @Test
    void aTransformationWithAnOperationPerBranchStaysWithinTheBudget() {
        importInBatches(open(), true);
        peakPartitions = 0;
        peakObjects = 0;

        transform(open());

        assertTrue(peakPartitions <= BUDGET + 1, "the budget, and the branch being changed: " + peakPartitions);
        assertTrue(peakObjects < 300, "objects: " + peakObjects);
        assertEquals(BRANCHES * 10 + 1, storedBooks(true));
    }

    @Test
    void aTransformationInOneOperationKeepsEveryChangedPartition() {
        importInBatches(open(), true);
        peakPartitions = 0;
        DefaultPartitionManager manager = open();
        EObject library = manager.attachModel(rootId).root();

        try (DefaultEvictionManager.Operation operation = manager.operation();
                PartitionWalk walk = manager.walk(library)) {
            while (walk.hasNext()) {
                EObject object = walk.next();
                if (object.eClass() == mm.book) {
                    mm.setName(object, mm.getName(object).toUpperCase());
                    sample(manager);
                }
            }
        }
        manager.save();

        assertEquals(BRANCHES + 2, peakPartitions, "every partition: the 121 branches, all changed, and the root");
        assertEquals(BRANCHES * 10 + 1, storedBooks(true));
    }

    private void sample(DefaultPartitionManager manager) {
        peakPartitions = Math.max(peakPartitions,
                manager.partitions().stream().filter(Partition::isLoaded).count());
        long objects = 0;
        for (Resource resource : List.copyOf(manager.resourceSet().getResources())) {
            if (resource.isLoaded()) {
                for (Iterator<EObject> it = EcoreUtil.getAllProperContents(resource, false); it.hasNext(); it.next()) {
                    objects++; // proper contents, unresolved: counting loads nothing
                }
            }
        }
        peakObjects = Math.max(peakObjects, objects);
    }

    private void assertStored(int books, int linked) {
        assertEquals(books, storedBooks(false));
        DefaultPartitionManager reader = open();
        EObject index = index(reader.attachModel(rootId).root());
        assertEquals(linked, mm.many(index, mm.relatedBooks).size(), "every batch's link to the index was stored");
    }

    private int storedBooks(boolean upperCaseOnly) {
        DefaultPartitionManager reader = open();
        int books = 0;
        try (PartitionWalk walk = reader.walk(reader.attachModel(rootId).root())) {
            while (walk.hasNext()) {
                EObject object = walk.next();
                if (object.eClass() == mm.book
                        && (!upperCaseOnly || mm.getName(object).equals(mm.getName(object).toUpperCase()))) {
                    books++;
                }
            }
        }
        return books;
    }
}
