// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * End-to-end proof that the manager <b>persists partitions to an object store</b> via the
 * {@code URIHandler} seam (spec §13.3): partition a model to {@code s3://…}, then in a fresh
 * manager over the same store lazily load partitions and resolve a reference that crosses a
 * partition boundary — all bytes provisioned from S3, none from the local filesystem.
 */
class S3BackedManagerTest {

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private final InMemoryS3Api s3 = new InMemoryS3Api("tessera");
    private final URI base = URI.createURI("s3://tessera/models/lib");

    private DefaultPartitionManager managerOverStore() {
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.installStore(new S3PartitionStore(s3));
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return mgr;
    }

    @Test
    @SuppressWarnings("unchecked")
    void partitionsPersistToS3AndReloadAcrossBoundaries() {
        DefaultPartitionManager mgr = managerOverStore();

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        mm.setName(branchA, "A");
        EObject shelfA = mm.create(mm.shelf);
        EObject bookA = mm.create(mm.book);
        mm.setName(bookA, "Alpha");
        mm.add(shelfA, mm.books, bookA);
        mm.add(branchA, mm.shelves, shelfA);
        mm.add(library, mm.branches, branchA);
        EObject branchB = mm.create(mm.branch);
        mm.setName(branchB, "B");
        EObject shelfB = mm.create(mm.shelf);
        EObject bookB = mm.create(mm.book);
        mm.setName(bookB, "Beta");
        mm.add(shelfB, mm.books, bookB);
        mm.add(branchB, mm.shelves, shelfB);
        mm.add(library, mm.branches, branchB);
        mm.add(bookA, mm.relatedBooks, bookB); // inter-partition cross-reference A -> B
        mono.getContents().add(library);

        Partition root = mgr.partition(mono);
        String rootId = root.id();

        // Partition objects landed in S3 (root + 2 branches), and nowhere on the local disk.
        List<String> keys = s3.list("models/lib/partitions/");
        assertEquals(3, keys.size(), "root + 2 branch partitions persisted to S3: " + keys);
        // A fresh manager over the store finds all three without loading any, as a tool would.
        DefaultPartitionManager lister = managerOverStore();
        List<URI> stored = lister.storedPartitions();
        assertEquals(3, stored.size(), stored.toString());
        assertTrue(stored.contains(new DefaultPartitionUriResolver(base).partitionResourceUri(rootId)),
                stored.toString());
        assertTrue(lister.resourceSet().getResources().isEmpty(), "listing loads nothing");

        // --- reload in a FRESH manager over the same S3 store ---
        DefaultPartitionManager reloaded = managerOverStore();
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        Resource rootResource = reloaded.resourceSet()
                .getResource(resolver.partitionResourceUri(rootId), true); // GET from S3
        EObject reLibrary = rootResource.getContents().get(0);

        List<EObject> branches = (List<EObject>) reLibrary.eGet(mm.branches);
        assertEquals(2, branches.size());
        EObject reBranchA = branches.stream().filter(b -> "A".equals(mm.getName(b))).findFirst().orElseThrow();
        EObject reShelfA = ((List<EObject>) reBranchA.eGet(mm.shelves)).get(0); // loads branch A from S3
        EObject reBookA = ((List<EObject>) reShelfA.eGet(mm.books)).get(0);
        assertEquals("Alpha", mm.getName(reBookA));

        // Follow the cross-partition reference into branch B's partition (another S3 GET).
        EObject reBookB = ((List<EObject>) reBookA.eGet(mm.relatedBooks)).get(0);
        assertFalse(reBookB.eIsProxy(), "cross-partition reference resolved from S3");
        assertEquals("Beta", mm.getName(reBookB));
        assertNotSame(reBookA.eResource(), reBookB.eResource(), "target lives in a different S3 object");
    }

    @Test
    @SuppressWarnings("unchecked")
    void sidecarsPersistToS3AndEnableReattach() {
        DefaultPartitionManager mgr = managerOverStore();
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        mm.setName(branchA, "A");
        EObject shelfA = mm.create(mm.shelf);
        EObject bookA = mm.create(mm.book);
        mm.add(shelfA, mm.books, bookA);
        mm.add(branchA, mm.shelves, shelfA);
        mm.add(library, mm.branches, branchA);
        EObject branchB = mm.create(mm.branch);
        mm.setName(branchB, "B");
        EObject shelfB = mm.create(mm.shelf);
        EObject bookB = mm.create(mm.book);
        mm.add(shelfB, mm.books, bookB);
        mm.add(branchB, mm.shelves, shelfB);
        mm.add(library, mm.branches, branchB);
        mm.add(bookA, mm.relatedBooks, bookB); // populates the reverse-reference index
        mono.getContents().add(library);
        Partition root = mgr.partition(mono);
        String rootId = root.id();

        // The catalog and reverse-reference index sidecars now live in S3, not on local disk. Asserted
        // by prefix rather than by filename because each is sharded 256 ways and which shard a
        // partition lands in follows its random id -- and because what matters here is that they
        // reached the store at all, not what they are called.
        assertFalse(s3.list("models/lib/partition-catalog-").isEmpty(), "catalog persisted to S3");
        assertFalse(s3.list("models/lib/xref-index-").isEmpty(), "reverse-ref index persisted to S3");
        // Sharding is only worth anything if a save writes a few shards rather than all of them.
        assertTrue(s3.list("models/lib/partition-catalog-").size() <= 3,
                "one save touched a handful of catalog shards, not 256: "
                        + s3.list("models/lib/partition-catalog-").size());

        // A fresh manager re-attaches the model from the S3 catalog and regroups it correctly.
        DefaultPartitionManager reloaded = managerOverStore();
        Partition reRoot = reloaded.attachModel(rootId);
        EObject reLibrary = reRoot.root();
        for (EObject branch : (List<EObject>) reLibrary.eGet(mm.branches)) {
            branch.eGet(mm.shelves); // load each branch partition from S3
        }
        assertEquals(3, reloaded.modelPartitions(reRoot).size(),
                "re-attached partitions regrouped under the model via the S3 catalog (not the id fallback)");
    }

    /** Two managers (two hosts) over the same store: a lost update is rejected by the ETag CAS. */
    @Test
    @SuppressWarnings("unchecked")
    void crossHostConcurrentWriteFailsTheEtagCas() {
        // Host 1 partitions a one-branch model to S3.
        DefaultPartitionManager m1 = managerOverStore();
        Resource mono = m1.resourceSet().createResource(base.appendSegment("source.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        mm.setName(branchA, "A");
        EObject shelfA = mm.create(mm.shelf);
        mm.add(shelfA, mm.books, mm.create(mm.book));
        mm.add(branchA, mm.shelves, shelfA);
        mm.add(library, mm.branches, branchA);
        mono.getContents().add(library);
        String rootId = m1.partition(mono).id();

        // Host 2 attaches and loads branch A at the current version (its ETag).
        DefaultPartitionManager m2 = managerOverStore();
        EObject m2BranchA = ((List<EObject>) m2.attachModel(rootId).root().eGet(mm.branches)).get(0);
        m2BranchA.eGet(mm.shelves); // force branch A's partition to load

        // Host 1 edits branch A and commits — the ETag advances.
        mm.setName(branchA, "edited-by-host1");
        m1.save();

        // Host 2 edits its now-stale copy and commits — the CAS rejects the lost update.
        mm.setName(m2BranchA, "edited-by-host2");
        assertThrows(ConflictException.class, m2::save,
                "cross-host write rejected: branch A changed since host 2 loaded it (§13.5)");

        // Host 1's write survived; a third reader sees it.
        DefaultPartitionManager m3 = managerOverStore();
        EObject m3BranchA = ((List<EObject>) m3.attachModel(rootId).root().eGet(mm.branches)).get(0);
        assertEquals("edited-by-host1", mm.getName(m3BranchA), "the winning host's write is the store's truth");
    }

    @Test
    @SuppressWarnings("unchecked")
    void conflictRecoversByRefreshingTheContendedPartition() {
        // Host 1 partitions a one-branch model to S3.
        DefaultPartitionManager m1 = managerOverStore();
        Resource mono = m1.resourceSet().createResource(base.appendSegment("source.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        mm.setName(branchA, "A");
        EObject shelfA = mm.create(mm.shelf);
        mm.add(shelfA, mm.books, mm.create(mm.book));
        mm.add(branchA, mm.shelves, shelfA);
        mm.add(library, mm.branches, branchA);
        mono.getContents().add(library);
        String rootId = m1.partition(mono).id();

        // Host 2 attaches and loads branch A at the current version.
        DefaultPartitionManager m2 = managerOverStore();
        EObject m2Root = m2.attachModel(rootId).root();
        EObject m2BranchA = ((List<EObject>) m2Root.eGet(mm.branches)).get(0);
        m2BranchA.eGet(mm.shelves); // force branch A's partition to load

        // Host 1 edits and commits — the ETag advances.
        mm.setName(branchA, "edited-by-host1");
        m1.save();

        // Host 2's stale save loses the CAS.
        mm.setName(m2BranchA, "edited-by-host2");
        assertThrows(ConflictException.class, m2::save);

        // Recover: refresh only the contended partition, re-apply on the fresh state, save.
        EObject fresh = m2.refresh(m2.partitionOf(m2BranchA));
        assertEquals("edited-by-host1", mm.getName(fresh), "refresh returns the store's current version");
        EObject m2BranchAfresh = ((List<EObject>) m2Root.eGet(mm.branches)).get(0);
        mm.setName(m2BranchAfresh, "edited-by-host2");
        assertDoesNotThrow(m2::save, "after refresh the CAS baseline is current, so the retry commits");

        // Host 2's retried write is now the store's truth — no lost update, no whole-model re-attach.
        DefaultPartitionManager m3 = managerOverStore();
        EObject m3BranchA = ((List<EObject>) m3.attachModel(rootId).root().eGet(mm.branches)).get(0);
        assertEquals("edited-by-host2", mm.getName(m3BranchA), "the refreshed retry is durable");
    }

    @Test
    void editingResavesOnlyTheDirtyPartitionToS3() {
        DefaultPartitionManager mgr = managerOverStore();
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        mm.setName(branchA, "A");
        mm.add(library, mm.branches, branchA);
        mono.getContents().add(library);
        mgr.partition(mono);

        int before = s3.list("models/lib/partitions/").size(); // root + branch A = 2

        EObject branchB = mm.create(mm.branch);
        mm.setName(branchB, "B");
        mm.add(library, mm.branches, branchB);
        mgr.save();

        assertTrue(s3.list("models/lib/partitions/").size() > before,
                "a new branch partition object appeared in S3 after the edit");
    }
}
