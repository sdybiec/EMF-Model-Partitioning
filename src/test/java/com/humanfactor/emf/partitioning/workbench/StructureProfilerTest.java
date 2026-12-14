// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workbench;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * {@link StructureProfiler}: partition counts, sizes and boundary-crossing references, on a library of two branches,
 * each with two shelves of three books. One related-books link stays inside a branch, one crosses to the other.
 */
class StructureProfilerTest {

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private final List<EObject> books = new ArrayList<>();
    private final EObject library = library();

    private EObject library() {
        EObject lib = mm.create(mm.library);
        for (int b = 0; b < 2; b++) {
            EObject branch = mm.create(mm.branch);
            mm.add(lib, mm.branches, branch);
            for (int s = 0; s < 2; s++) {
                EObject shelf = mm.create(mm.shelf);
                mm.add(branch, mm.shelves, shelf);
                for (int k = 0; k < 3; k++) {
                    EObject book = mm.create(mm.book);
                    mm.add(shelf, mm.books, book);
                    books.add(book);
                }
            }
        }
        mm.add(books.get(0), mm.relatedBooks, books.get(1)); // same branch
        mm.add(books.get(0), mm.relatedBooks, books.get(6)); // the other branch
        return lib;
    }

    @Test
    void branchesSplitTheLibraryIntoThreePartitions() {
        StructureProfiler.Profile p = new StructureProfiler().profile("branches", List.of(library),
                Set.of(mm.branches));

        assertEquals(3, p.partitions(), "the root and two branches");
        assertEquals(19, p.objects());
        assertArrayEquals(new int[] {1, 9, 9}, p.sizes(), "a branch, two shelves, six books");
        assertEquals(2, p.references());
        assertEquals(1, p.crossing());
        assertEquals(0, p.outside());
        assertEquals(List.of("Library.branches"), p.fragmenting());
    }

    @Test
    void finerCandidatesMakeMorePartitionsAndMoreCrossings() {
        StructureProfiler.Profile p = new StructureProfiler().profile("books", List.of(library),
                Set.of(mm.branches, mm.books));

        assertEquals(1 + 2 + 12, p.partitions());
        assertEquals(2, p.crossing(), "every book is its own partition");
        assertEquals(1.0, p.crossingShare());
        assertTrue(p.flags().stream().anyMatch(f -> f.startsWith("median partition has 1 object,")), p.flags()
                .toString());
        assertTrue(p.flags().stream().anyMatch(f -> f.contains("cross a partition boundary")), p.flags().toString());
    }

    @Test
    void noFragmentingReferenceMeansOnePartition() {
        StructureProfiler.Profile p = new StructureProfiler().profile("none", List.of(library), Set.of());

        assertEquals(1, p.partitions());
        assertEquals(0, p.crossing());
        assertTrue(p.flags().contains("the model would be a single partition"));
    }

    @Test
    void coarsePartitionsAreFlaggedAgainstTheThreshold() {
        StructureProfiler.Profile p = new StructureProfiler(1, 5).profile("branches", List.of(library),
                Set.of(mm.branches));

        assertEquals(2, p.coarseCount());
        assertTrue(p.flags().stream().anyMatch(f -> f.contains("median partition has 9 objects, over 5")),
                p.flags().toString());
    }

    @Test
    void aReferenceToAnObjectOutsideTheModelCrossesABoundary() {
        EObject stray = mm.create(mm.book);
        mm.add(books.get(2), mm.relatedBooks, stray);

        StructureProfiler.Profile p = new StructureProfiler().profile("branches", List.of(library),
                Set.of(mm.branches));

        assertEquals(1, p.outside());
        assertEquals(2, p.crossing());
    }

    @Test
    void onlyContainmentReferencesCanFragment() {
        assertThrows(IllegalArgumentException.class, () -> new StructureProfiler().profile("bad", List.of(library),
                Set.of(mm.relatedBooks)));
        assertThrows(IllegalArgumentException.class, () -> new StructureProfiler(10, 5));
    }

    @Test
    void percentilesUseNearestRank() {
        StructureProfiler.Profile p = new StructureProfiler().profile("branches", List.of(library),
                Set.of(mm.branches));

        assertEquals(1, p.percentile(0));
        assertEquals(9, p.percentile(50));
        assertEquals(9, p.percentile(100));
        assertEquals(19 / 3.0, p.mean(), 1e-9);
    }
}
