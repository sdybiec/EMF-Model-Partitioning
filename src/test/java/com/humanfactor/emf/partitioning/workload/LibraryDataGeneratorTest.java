// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.workload.LibraryDataGenerator.Config;
import com.humanfactor.emf.partitioning.workload.LibraryDataGenerator.GeneratedModel;

/** The generator is deterministic, keeps referential integrity, and produces cross-partition refs. */
class LibraryDataGeneratorTest {

    private final ExtendedLibraryMetamodel mm = new ExtendedLibraryMetamodel();
    private final LibraryDataGenerator generator = new LibraryDataGenerator(mm);

    @Test
    void deterministicForAGivenSeed() {
        Config config = Config.scale(42, 3);
        GeneratedModel a = generator.generate(config);
        GeneratedModel b = generator.generate(config); // same metamodel instance → comparable

        assertEquals(a.stats(), b.stats(), "same seed → same statistics");
        assertTrue(EcoreUtil.equals(a.system(), b.system()), "same seed → structurally identical model");
    }

    @Test
    void statisticsMatchTheGeneratedTree() {
        GeneratedModel model = generator.generate(Config.scale(1, 4));
        var stats = model.stats();
        assertEquals(4, stats.branches());
        assertEquals(4L * 40, stats.books(), "booksPerBranch × branches");
        assertEquals(4L * 25, stats.loans());
        assertTrue(stats.crossPartitionRefs() > 0, "some references cross a partition boundary");
        assertEquals(stats.totalObjects(), (int) count(model.system()), "object count matches the tree");
    }

    @Test
    @SuppressWarnings("unchecked")
    void referencesPointAtLiveObjects() {
        GeneratedModel model = generator.generate(Config.scale(7, 2));
        EObject system = model.system();
        for (EObject branch : mm.many(system, mm.branches)) {
            for (EObject book : mm.many(branch, mm.books)) {
                assertTrue(mm.get(book, mm.bookAuthor) instanceof EObject, "every book has a live author");
            }
            for (EObject loan : mm.many(branch, mm.loans)) {
                assertTrue(mm.get(loan, mm.loanItem) instanceof EObject, "every loan references a live book");
                assertTrue(mm.get(loan, mm.loanBorrower) instanceof EObject, "every loan has a live borrower");
            }
        }
    }

    private static long count(EObject root) {
        long n = 1;
        for (var it = root.eAllContents(); it.hasNext(); it.next()) {
            n++;
        }
        return n;
    }
}
