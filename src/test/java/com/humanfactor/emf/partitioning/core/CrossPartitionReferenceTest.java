// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Hardening for maintenance under re-homing (spec §9.4, §14): when an object
 * moves to a new partition, partitions that cross-reference it must be re-saved
 * so their proxies stay valid; and removing a fragment root deletes its partition.
 */
class CrossPartitionReferenceTest {

    @TempDir
    Path tmp;

    @Test
    @SuppressWarnings("unchecked")
    void splittingARerencedSubtreeKeepsCrossReferencesResolvable() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        EObject branchB = mm.create(mm.branch);
        mm.add(library, mm.branches, branchA);
        mm.add(library, mm.branches, branchB);
        EObject shelfA = mm.create(mm.shelf);
        EObject shelfB = mm.create(mm.shelf);
        mm.add(branchA, mm.shelves, shelfA);
        mm.add(branchB, mm.shelves, shelfB);
        EObject bookA = mm.create(mm.book);
        EObject bookB = mm.create(mm.book);
        mm.setName(bookA, "Alpha");
        mm.setName(bookB, "Beta");
        mm.add(shelfA, mm.books, bookA);
        mm.add(shelfB, mm.books, bookB);
        mm.add(bookA, mm.relatedBooks, bookB); // cross-partition reference A -> B
        mono.getContents().add(library);

        mgr.partition(mono);
        String branchAId = mgr.partitionOf(branchA).id();
        int before = countPartitionFiles();

        // Re-home bookB by promoting shelf B to its own partition.
        mgr.promoteToPartition(shelfB);
        mgr.save();
        assertEquals(before + 1, countPartitionFiles(), "shelf B became its own partition");

        // Reload in a fresh manager and follow branch A's cross-reference.
        DefaultPartitionManager reloaded = new DefaultPartitionManager(base);
        reloaded.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        // With no store, it lists the partition files on disk, the new one among them, loading none.
        assertEquals(countPartitionFiles(), reloaded.storedPartitions().size(), reloaded.storedPartitions().toString());
        assertTrue(reloaded.storedPartitions().contains(new DefaultPartitionUriResolver(base).partitionResourceUri(
                branchAId)));
        assertTrue(reloaded.resourceSet().getResources().isEmpty(), "listing loads nothing");
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        Resource branchAResource = reloaded.resourceSet()
                .getResource(resolver.partitionResourceUri(branchAId), true);

        EObject reBranchA = branchAResource.getContents().get(0);
        EObject reShelfA = ((List<EObject>) reBranchA.eGet(mm.shelves)).get(0);
        EObject reBookA = ((List<EObject>) reShelfA.eGet(mm.books)).get(0);
        EObject reBookB = ((List<EObject>) reBookA.eGet(mm.relatedBooks)).get(0);

        assertFalse(reBookB.eIsProxy(), "cross-partition reference resolved to bookB's new partition (§9.4)");
        assertEquals("Beta", mm.getName(reBookB));
    }

    @Test
    @SuppressWarnings("unchecked")
    void removingFragmentRootDeletesItsPartition() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        mm.setName(branchA, "A");
        mm.add(library, mm.branches, branchA);
        mono.getContents().add(library);

        mgr.partition(mono);
        int before = countPartitionFiles(); // root + branchA = 2

        ((List<EObject>) library.eGet(mm.branches)).remove(branchA);
        assertTrue(mgr.hasPendingMaintenance(), "removal recorded a candidate orphan");

        mgr.save();

        assertEquals(before - 1, countPartitionFiles(), "the removed fragment root's partition was deleted");
    }

    private int countPartitionFiles() {
        File partitionsDir = new File(tmp.toFile(), "partitions");
        File[] files = partitionsDir.listFiles((dir, n) -> n.endsWith(".xmi"));
        return files == null ? 0 : files.length;
    }
}
