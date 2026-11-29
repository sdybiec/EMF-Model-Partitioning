// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.granularity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.File;
import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

class GranularityTest {

    @TempDir
    Path tmp;

    private LibraryMetamodel mm;
    private DefaultPartitionManager mgr;
    private EObject library;

    @Test
    void disabledByDefaultNeverActs() {
        setUpLibraryWithOneBranch();
        Partition pa = mgr.partitionOf(firstBranch());

        DefaultGranularityController controller = new DefaultGranularityController(mgr);
        controller.setSplitThreshold(1);
        controller.observe(pa, new PartitionMetrics(100, 10_000, 0, 0, 0.0));

        assertEquals(RepartitionAction.NONE, controller.evaluate(pa), "off by default (§14)");
    }

    @Test
    void largeLowCohesionPartitionSplits() {
        EObject branchA = setUpLibraryWithOneBranch();
        EObject shelfA = firstShelf(branchA);
        Partition pa = mgr.partitionOf(branchA);

        DefaultGranularityController controller = new DefaultGranularityController(mgr);
        controller.setEnabled(true);
        controller.setSplitThreshold(1);
        controller.setCohesionCeiling(0.9);
        controller.observe(pa, new PartitionMetrics(100, 10_000, 0, 0, 0.1)); // big, separable

        assertEquals(RepartitionAction.SPLIT, controller.evaluate(pa));

        int before = countPartitionFiles();
        controller.apply(pa, RepartitionAction.SPLIT);

        assertEquals(before + 1, countPartitionFiles(), "a sub-aggregate became its own partition");
        assertNotSame(mgr.partitionOf(shelfA), mgr.partitionOf(branchA),
                "the promoted shelf is now a separate partition");
    }

    @Test
    void largeButCohesivePartitionIsNotSplit() {
        setUpLibraryWithOneBranch();
        Partition pa = mgr.partitionOf(firstBranch());

        DefaultGranularityController controller = new DefaultGranularityController(mgr);
        controller.setEnabled(true);
        controller.setSplitThreshold(1);
        controller.setCohesionCeiling(0.9);
        controller.observe(pa, new PartitionMetrics(100, 10_000, 0, 0, 0.99)); // cohesive

        assertEquals(RepartitionAction.NONE, controller.evaluate(pa),
                "cohesion gate blocks splitting a tightly-linked partition (§14.4)");
    }

    @Test
    void smallPartitionMergesBackIntoParent() {
        setUpLibraryWithOneBranch();
        EObject branchA = firstBranch();
        Partition pa = mgr.partitionOf(branchA);
        Partition root = mgr.partitionOf(library);

        DefaultGranularityController controller = new DefaultGranularityController(mgr);
        controller.setEnabled(true);
        controller.setMergeThreshold(1_000_000);
        controller.observe(pa, new PartitionMetrics(1, 10, 0, 0, 0.0)); // tiny

        assertEquals(RepartitionAction.MERGE, controller.evaluate(pa));

        int before = countPartitionFiles();
        controller.apply(pa, RepartitionAction.MERGE);

        assertEquals(before - 1, countPartitionFiles(), "the small partition was inlined and deleted");
        assertSame(root, mgr.partitionOf(branchA), "the branch now lives in the root partition");
    }

    // --- fixture ------------------------------------------------------------

    private EObject setUpLibraryWithOneBranch() {
        mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());
        mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(mm.branches)
                .fragmentOn(mm.catalogRef)
                .build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        mm.setName(branchA, "A");
        mm.add(library, mm.branches, branchA);
        EObject shelfA = mm.create(mm.shelf);
        mm.add(branchA, mm.shelves, shelfA);
        for (int i = 0; i < 3; i++) {
            EObject book = mm.create(mm.book);
            mm.setName(book, "book" + i);
            mm.add(shelfA, mm.books, book);
        }
        mono.getContents().add(library);

        mgr.partition(mono);
        return branchA;
    }

    @SuppressWarnings("unchecked")
    private EObject firstBranch() {
        return ((java.util.List<EObject>) library.eGet(mm.branches)).get(0);
    }

    @SuppressWarnings("unchecked")
    private EObject firstShelf(EObject branch) {
        return ((java.util.List<EObject>) branch.eGet(mm.shelves)).get(0);
    }

    private int countPartitionFiles() {
        File partitionsDir = new File(tmp.toFile(), "partitions");
        File[] files = partitionsDir.listFiles((dir, n) -> n.endsWith(".xmi"));
        return files == null ? 0 : files.length;
    }
}
