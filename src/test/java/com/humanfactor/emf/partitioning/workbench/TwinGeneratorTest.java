// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workbench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * {@link ModelStatistics} and {@link TwinGenerator} on a library of 60 branches whose related-book links mostly stay
 * inside a branch: a twin keeps the counts, the fan-outs, the string lengths and, through how far links reach, the
 * share of links that cross a partition boundary.
 */
class TwinGeneratorTest {

    private final LibraryMetamodel mm = new LibraryMetamodel();

    /** 60 branches of 1–6 shelves of 1–8 books; 80% of related-book links stay in the branch. */
    private List<EObject> library() {
        Random random = new Random(11);
        EObject library = mm.create(mm.library);
        for (int b = 0; b < 60; b++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "branch " + b);
            mm.add(library, mm.branches, branch);
            List<EObject> books = new ArrayList<>();
            for (int s = 0, shelves = 1 + random.nextInt(6); s < shelves; s++) {
                EObject shelf = mm.create(mm.shelf);
                mm.add(branch, mm.shelves, shelf);
                for (int k = 0, n = 1 + random.nextInt(8); k < n; k++) {
                    EObject book = mm.create(mm.book);
                    mm.setName(book, "x".repeat(5 + random.nextInt(20)));
                    mm.add(shelf, mm.books, book);
                    books.add(book);
                }
            }
            for (EObject book : books) {
                if (random.nextBoolean()) {
                    mm.add(book, mm.relatedBooks, books.get(random.nextInt(books.size())));
                }
            }
        }
        List<EObject> all = new ArrayList<>();
        library.eAllContents().forEachRemaining(all::add);
        List<EObject> books = all.stream().filter(o -> o.eClass() == mm.book).toList();
        Random far = new Random(5);
        for (int i = 0; i < books.size() / 8; i++) { // a fifth of the links, roughly, go anywhere
            mm.add(books.get(far.nextInt(books.size())), mm.relatedBooks, books.get(far.nextInt(books.size())));
        }
        return List.of(library);
    }

    @Test
    void aTwinAtScaleOneMatchesItsOriginal() {
        List<EObject> original = library();
        ModelStatistics stats = ModelStatistics.of(original);
        List<EObject> twin = new TwinGenerator(stats, 1, 7).generate();
        ModelStatistics twinStats = ModelStatistics.of(twin);

        Map<String, Double> a = stats.summary();
        Map<String, Double> b = twinStats.summary();
        assertEquals(a.keySet(), b.keySet());
        assertEquals(60.0, b.get("objects of Branch"), "a single root keeps its fan-out exactly at scale 1");
        for (String key : a.keySet()) {
            if (key.endsWith("mean depth")) {
                assertEquals(a.get(key), b.get(key), WorkbenchReport.DEPTH_TOLERANCE, key);
            } else if (a.get(key) > 0) {
                assertEquals(1.0, b.get(key) / a.get(key), 0.15, key);
            }
        }
    }

    @Test
    void aTwinKeepsTheShareOfLinksThatCrossPartitions() {
        List<EObject> original = library();
        List<EObject> twin = new TwinGenerator(ModelStatistics.of(original), 1, 7).generate();
        StructureProfiler profiler = new StructureProfiler();

        double before = profiler.profile("b", original, Set.of(mm.branches)).crossingShare();
        double after = profiler.profile("b", twin, Set.of(mm.branches)).crossingShare();

        assertTrue(before > 0.1 && before < 0.4, "most links stay in their branch: " + before);
        assertEquals(before, after, 0.06, "the twin keeps how far links reach");
    }

    @Test
    void aTwinGrowsWithItsScale() {
        ModelStatistics stats = ModelStatistics.of(library());
        ModelStatistics twin = ModelStatistics.of(new TwinGenerator(stats, 5, 7).generate());

        assertEquals(300.0, twin.summary().get("objects of Branch"));
        assertEquals(1.0, twin.summary().get("objects of Library"));
        assertEquals(5.0, (double) twin.objects() / stats.objects(), 0.75);
        assertEquals(5.0, stats.expectedRatio("objects of Book", 5));
        assertEquals(1.0, stats.expectedRatio("objects of Library", 5));
        assertEquals(5.0, stats.expectedRatio("children per Library.branches, mean", 5));
        assertEquals(1.0, stats.expectedRatio("children per Shelf.books, mean", 5));
    }

    @Test
    void theSameSeedGivesTheSameTwinAndCopiesNoValues() {
        List<EObject> original = library();
        ModelStatistics stats = ModelStatistics.of(original);

        List<EObject> first = new TwinGenerator(stats, 1, 42).generate();
        List<EObject> second = new TwinGenerator(stats, 1, 42).generate();
        List<EObject> other = new TwinGenerator(stats, 1, 43).generate();

        assertTrue(EcoreUtil.equals(first, second));
        assertFalse(EcoreUtil.equals(first, other));
        List<String> names = new ArrayList<>();
        first.get(0).eAllContents().forEachRemaining(o -> {
            if (o.eClass() == mm.branch) {
                names.add((String) o.eGet(mm.branch.getEStructuralFeature("name")));
            }
        });
        assertFalse(names.contains("branch 0"), "names are random letters, not the original's");
        assertNotEquals(0, names.size());
    }

    @Test
    void onlyOneSideOfAnOppositePairIsGenerated() {
        EReference forward = EcoreFactory.eINSTANCE.createEReference();
        forward.setName("lends");
        forward.setEType(mm.book);
        mm.branch.getEStructuralFeatures().add(forward);
        EReference back = EcoreFactory.eINSTANCE.createEReference();
        back.setName("lentBy");
        back.setEType(mm.branch);
        mm.book.getEStructuralFeatures().add(back);
        forward.setEOpposite(back);
        back.setEOpposite(forward);

        assertTrue(TwinGenerator.generates(back), "Book.lentBy sorts before Branch.lends");
        assertFalse(TwinGenerator.generates(forward));
        assertFalse(TwinGenerator.generates(mm.books), "containments are built, not linked");
        assertTrue(TwinGenerator.generates(mm.relatedBooks));

        EReference many = EcoreFactory.eINSTANCE.createEReference(); // Book.alpha sorts first, but is many-valued
        many.setName("alpha");
        many.setEType(mm.branch);
        many.setUpperBound(-1);
        mm.book.getEStructuralFeatures().add(many);
        EReference single = EcoreFactory.eINSTANCE.createEReference();
        single.setName("beta");
        single.setEType(mm.book);
        mm.branch.getEStructuralFeatures().add(single);
        many.setEOpposite(single);
        single.setEOpposite(many);
        assertTrue(TwinGenerator.generates(single), "of a one-to-many pair, the single-valued side");
        assertFalse(TwinGenerator.generates(many));
    }

    @Test
    void aRecursiveContainmentKeepsItsShapeLevelByLevel() {
        // A library of 30 libraries, each of 4 books and no libraries: one distribution over every library would
        // give the root a leaf's count, 0, almost every time.
        EObject library = mm.create(mm.library);
        EReference nested = EcoreFactory.eINSTANCE.createEReference();
        nested.setName("libraries");
        nested.setEType(mm.library);
        nested.setContainment(true);
        nested.setUpperBound(-1);
        mm.library.getEStructuralFeatures().add(nested);
        EReference held = EcoreFactory.eINSTANCE.createEReference();
        held.setName("held");
        held.setEType(mm.book);
        held.setContainment(true);
        held.setUpperBound(-1);
        mm.library.getEStructuralFeatures().add(held);
        for (int i = 0; i < 30; i++) {
            EObject inner = mm.create(mm.library);
            mm.add(library, nested, inner);
            for (int k = 0; k < 4; k++) {
                mm.add(inner, held, mm.create(mm.book));
            }
        }

        ModelStatistics twin = ModelStatistics.of(new TwinGenerator(ModelStatistics.of(List.of(library)), 1, 3)
                .generate());

        assertEquals(31.0, twin.summary().get("objects of Library"));
        assertEquals(120.0, twin.summary().get("objects of Book"));
    }

    @Test
    void theScaleMustBePositive() {
        ModelStatistics stats = ModelStatistics.of(library());
        assertThrows(IllegalArgumentException.class, () -> new TwinGenerator(stats, 0, 1));
    }
}
