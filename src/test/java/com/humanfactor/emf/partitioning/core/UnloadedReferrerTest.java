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
 * The persisted reverse-reference index (spec §9.4) fixes referrers that are
 * <em>unloaded</em> when an object is re-homed — the case the loaded-only scan
 * could not reach.
 */
class UnloadedReferrerTest {

    @TempDir
    Path tmp;

    @Test
    @SuppressWarnings("unchecked")
    void rehomingUpdatesAnUnloadedReferrerViaTheIndex() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        EObject branchC = mm.create(mm.branch);
        mm.add(library, mm.branches, branchA);
        mm.add(library, mm.branches, branchC);
        EObject shelfA = mm.create(mm.shelf);
        EObject shelfC = mm.create(mm.shelf);
        mm.add(branchA, mm.shelves, shelfA);
        mm.add(branchC, mm.shelves, shelfC);
        EObject bookA = mm.create(mm.book);
        EObject bookC = mm.create(mm.book);
        mm.setName(bookA, "A");
        mm.add(shelfA, mm.books, bookA);
        mm.add(shelfC, mm.books, bookC);
        mm.add(bookC, mm.relatedBooks, bookA); // branch C references bookA in branch A
        mono.getContents().add(library);

        mgr.partition(mono);
        Partition branchCPartition = mgr.partitionOf(branchC);
        String branchCId = branchCPartition.id();

        // The reverse-reference index is persisted. By prefix, not by filename: it is sharded 256
        // ways and which shard a partition lands in follows its random id.
        assertTrue(indexShards() > 0, "index persisted");

        // Evict the referrer, THEN re-home bookA by promoting its shelf.
        branchCPartition.resource().unload();
        assertFalse(branchCPartition.isLoaded(), "referrer is unloaded");
        mgr.promoteToPartition(shelfA); // bookA moves to shelf A's new partition (id preserved)
        mgr.save();

        // Reload branch C in a fresh manager and follow its cross-reference.
        DefaultPartitionManager reloaded = new DefaultPartitionManager(base);
        reloaded.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        EObject reBranchC = reloaded.resourceSet()
                .getResource(resolver.partitionResourceUri(branchCId), true).getContents().get(0);
        EObject reShelfC = ((List<EObject>) reBranchC.eGet(mm.shelves)).get(0);
        EObject reBookC = ((List<EObject>) reShelfC.eGet(mm.books)).get(0);
        EObject reBookA = ((List<EObject>) reBookC.eGet(mm.relatedBooks)).get(0);

        assertFalse(reBookA.eIsProxy(), "unloaded referrer's proxy was rewritten to bookA's new partition (§9.4)");
        assertEquals("A", mm.getName(reBookA));
    }

    /** How many reverse-reference index shards exist on disk. */
    private int indexShards() {
        File[] files = tmp.toFile().listFiles(
                (dir, name) -> name.startsWith("xref-index-")); // in whichever format the store's sidecars are
        return files == null ? 0 : files.length;
    }
}
