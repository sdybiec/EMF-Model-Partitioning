// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.InternalEList;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * {@link PartitionInvariants}: a session used as documented keeps every rule, and each rule is reported when
 * the state is broken behind the manager's back. The model: branches A to D, a partition each, one shelf each,
 * one book on each shelf.
 */
class PartitionInvariantsTest {

    private static final int LIMIT = 20;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;
    private String[] branchIds;
    private DefaultPartitionManager session;
    private DefaultEvictionManager eviction;
    private EObject root;

    @BeforeEach
    void openPersistedModel() {
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = manager();
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < 4; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            EObject book = mm.create(mm.book);
            mm.setName(book, String.valueOf((char) ('A' + i)));
            mm.add(shelf, mm.books, book);
        }
        mono.getContents().add(library);
        rootId = builder.partition(mono).id();
        branchIds = mm.many(library, mm.branches).stream().map(b -> builder.partitionOf(b).id())
                .toArray(String[]::new);
        builder.save();

        session = manager();
        eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        root = session.attachModel(rootId).root();
    }

    @Test
    void aSessionUsedAsDocumentedKeepsEveryRule() {
        assertEquals(List.of(), PartitionInvariants.saved(session, LIMIT), "just opened");
        EObject a = bookOf(0);
        EObject d = bookOf(3);
        mm.add(a, mm.relatedBooks, d); // a reference across partitions
        mm.add(shelfOf(1), mm.books, bookOf(2)); // a move across partitions
        session.promoteToPartition(shelfOf(0));
        assertEquals(List.of(), PartitionInvariants.atRest(session, LIMIT), "edited, before the save");
        eviction.setResidentBudget(2);
        eviction.onMemoryPressure();
        assertEquals(List.of(), PartitionInvariants.atRest(session, LIMIT), "evicted, before the save");
        session.save();
        assertEquals(List.of(), PartitionInvariants.saved(session, LIMIT), "saved");
        session.inlinePartition(session.partitionOf(shelfOf(0)));
        session.save();
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertEquals(List.of(), PartitionInvariants.saved(session, LIMIT), "merged, saved and evicted");
    }

    @Test
    void r1APartitionNotFoundByItsResource() {
        bookOf(3); // a partition registers once loaded
        Partition d = session.partitionById(branchIds[3]);
        session.inspect(state -> {
            state.bookkeeping().add(new DefaultPartition("p-bogus", rootId, d.resource(), d.root()));
            return null;
        });
        assertReported("R1 partition " + branchIds[3] + " is not found by its resource", false);
    }

    @Test
    void r2ARootCarryingAnotherId() {
        bookOf(0); // loads A
        Partition a = session.partitionById(branchIds[0]);
        ((XMLResource) a.resource()).setID(a.root(), "p-other");
        assertReported("R2 partition " + branchIds[0] + "'s root carries the id p-other", false);
    }

    @Test
    void r3AResourceAtAPartitionUriTheManagerDoesNotKnow() {
        URI uri = new DefaultPartitionUriResolver(base).partitionResourceUri("p-stray");
        session.resourceSet().createResource(uri).getContents().add(mm.create(mm.branch));
        assertReported("R3 resource " + uri + " is loaded at partition p-stray's URI but not managed", false);
    }

    @Test
    void r4APartitionTheCatalogPutsInAnotherModel() {
        bookOf(1);
        session.inspect(state -> {
            state.catalog().put(branchIds[1], "p-elsewhere");
            return null;
        });
        assertReported("R4 partition " + branchIds[1] + " is in model " + rootId + ", the catalog says p-elsewhere",
                false);
    }

    @Test
    void r5ABranchDetachedWithoutNotification() {
        EObject branch = branch(2);
        root.eSetDeliver(false); // no removal reaches maintenance
        try {
            mm.many(root, mm.branches).remove(branch);
        } finally {
            root.eSetDeliver(true);
        }
        assertReported("R5 partition " + branchIds[2] + " is detached from its model", false);
    }

    @Test
    void r5ARemovalPendingUntilTheSaveIsNotAViolation() {
        mm.many(root, mm.branches).remove(branch(2));
        assertEquals(List.of(), PartitionInvariants.atRest(session, LIMIT));
    }

    @Test
    void r5APartitionLoadedByItsUriIsUnlinkedNotDetached() {
        URI d = new DefaultPartitionUriResolver(base).partitionResourceUri(branchIds[3]);
        EObject branchD = session.resourceSet().getResource(d, true).getContents().get(0); // as a referrer is loaded
        assertEquals(null, branchD.eContainer(), "loaded by its URI, not through the library");
        assertEquals(List.of(), PartitionInvariants.atRest(session, LIMIT), "the library holds a proxy for it");
    }

    @Test
    void r6APartitionUnloadedBehindTheEvictionManager() {
        bookOf(1);
        session.partitionById(branchIds[1]).resource().unload();
        assertReported("R6 partition " + branchIds[1] + " is counted against the budget but not loaded", false);
    }

    @Test
    void r7AStructuralHoldLeftOver() {
        bookOf(0);
        eviction.holdResident(session.partitionById(branchIds[0]));
        assertReported("R7 a structural move still holds partitions resident", false);
    }

    @Test
    void r8ANewFragmentRootEvictedBeforeItsPartitionWasMade() {
        EObject added = mm.create(mm.branch);
        mm.add(root, mm.branches, added); // a new fragment root, in the root's partition until the save
        session.partitionById(rootId).resource().unload(); // what eviction must never do before the save
        assertReported("R8 a new fragment root awaiting its partition was evicted", false);
    }

    @Test
    void r8AMovedObjectEvictedWhileALoadedReferrerStillNamesItsOldPartition() {
        mm.add(bookOf(3), mm.relatedBooks, bookOf(2)); // D's book refers to C's
        session.save();
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure(); // D's reference to C's book is a proxy now, naming C
        eviction.setResidentBudget(Long.MAX_VALUE);
        bookOf(3); // D loaded again, its reference still a proxy
        EObject c = bookOf(2);
        mm.add(shelfOf(0), mm.books, c); // C's book moves to A: re-homed at the save, if still loaded
        session.partitionById(branchIds[0]).resource().unload(); // what eviction must never do before the save
        assertReported("R8 object " + ((InternalEObject) c).eProxyURI().fragment() + " moved to partition "
                + branchIds[0] + " and was evicted, but partition " + branchIds[3] + " still names it in partition "
                + branchIds[2], false);
    }

    @Test
    void r9AnIdMapNamingAnObjectOfAnotherPartition() {
        bookOf(0);
        EObject b = bookOf(1);
        ((XMLResource) session.partitionById(branchIds[0]).resource()).setID(b, "p-foreign");
        assertReported("R9 partition " + branchIds[0] + "'s ID map names p-foreign, which is in ", false);
    }

    @Test
    void s1APartitionLeftDirty() {
        mm.setName(bookOf(0), "changed");
        assertEquals(List.of(), PartitionInvariants.atRest(session, LIMIT), "dirty is fine at rest");
        assertReported("S1 partition " + branchIds[0] + " is dirty", true);
    }

    /**
     * A proxy keeps the URI it was made with when its target moves (design review, section 11): one naming the
     * partition its target left is current if it resolves where the target is now, and S2 does not report it.
     */
    @Test
    void s2AReferenceNamingThePartitionItsTargetLeftIsCurrentIfItResolvesThere() {
        EObject a = bookOf(0);
        String bookC = ((XMLResource) bookOf(2).eResource()).getID(bookOf(2));
        EObject stale = EcoreUtil.create(mm.book);
        ((InternalEObject) stale).eSetProxyURI(
                new DefaultPartitionUriResolver(base).proxyUri(branchIds[3], bookC)); // C's book, said to be in D
        @SuppressWarnings("unchecked")
        InternalEList<EObject> related = (InternalEList<EObject>) a.eGet(mm.relatedBooks, false);
        related.addUnique(stale);
        session.save();
        assertTrue(PartitionInvariants.saved(session, LIMIT).stream().noneMatch(each -> each.startsWith("S2")),
                () -> "it resolves to C's book where it is: " + PartitionInvariants.saved(session, LIMIT));
        assertEquals(bookOf(2), EcoreUtil.resolve(stale, a), "and resolving it finds that book");
    }

    @Test
    void s2AReferenceThatResolvesNowhere() {
        EObject a = bookOf(0);
        EObject lost = EcoreUtil.create(mm.book);
        ((InternalEObject) lost).eSetProxyURI(
                new DefaultPartitionUriResolver(base).proxyUri("p-gone", "p-nothing")); // no such object or partition
        @SuppressWarnings("unchecked")
        InternalEList<EObject> related = (InternalEList<EObject>) a.eGet(mm.relatedBooks, false);
        related.addUnique(lost);
        session.save();
        assertReported("S2 partition " + branchIds[0] + " references p-nothing in partition p-gone, which this model"
                + " does not have", true);
    }

    @Test
    void s3APartitionMissingFromTheCatalog() {
        bookOf(1); // registered: known to this session, if not to the catalog
        session.inspect(state -> {
            state.catalog().remove(branchIds[1]);
            return null;
        });
        assertReported("S3 partition " + branchIds[1] + " is not in the catalog", true);
    }

    private void assertReported(String violation, boolean saved) {
        List<String> found = saved ? PartitionInvariants.saved(session, LIMIT)
                : PartitionInvariants.atRest(session, LIMIT);
        assertTrue(found.stream().anyMatch(each -> each.startsWith(violation)),
                () -> "expected «" + violation + "», found " + found);
    }

    private EObject branch(int index) {
        return mm.many(root, mm.branches).get(index);
    }

    private EObject shelfOf(int index) {
        return mm.many(branch(index), mm.shelves).get(0);
    }

    private EObject bookOf(int index) {
        return mm.many(shelfOf(index), mm.books).get(0);
    }

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }
}
