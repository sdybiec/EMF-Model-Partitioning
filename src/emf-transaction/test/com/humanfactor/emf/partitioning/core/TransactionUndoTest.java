// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.command.CommandStack;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.transaction.RecordingCommand;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalCommandStack;
import org.eclipse.emf.transaction.TransactionalEditingDomain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Undo and redo of an application's commands under the EMF Transaction access strategy (spec §11.3).
 *
 * Tessera's own writes (a save's maintenance and the save, a split, a merge) are not commands on the
 * application's undo stack: an application's {@code undo()} undoes its own last command, not Tessera's work.
 * They were, and after a save or a split the application's undo undid the manager's write instead of its edit.
 *
 * <p>The model: branches A, B and C, a partition each, one shelf each, one book on each shelf ("A", "B", "C").
 * Compiled and run only under the {@code emf-transaction} Maven profile.
 */
class TransactionUndoTest {

    private static final int A = 0;
    private static final int B = 1;
    private static final int C = 2;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;
    private String[] branchIds;

    private DefaultPartitionManager session;
    private EmfTransactionModelAccessStrategy access;
    private TransactionalEditingDomain domain;
    private CommandStack stack;
    private EObject root;
    private org.eclipse.emf.ecore.EReference cites;

    @BeforeEach
    void persistModel() {
        cites = mm.addOppositeReferences(mm.book, "cites", mm.book, "citedBy");
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < 3; i++) {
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

        session = LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        access = (EmfTransactionModelAccessStrategy) session.accessStrategy();
        domain = access.editingDomain();
        stack = domain.getCommandStack();
        root = session.attachModel(rootId).root();
    }

    @Test
    void anUndoRevertsTheApplicationsLastCommand() {
        command("rename", () -> mm.setName(book(A), "renamed"));
        stack.undo();
        assertEquals("A", mm.getName(book(A)));
        stack.redo();
        assertEquals("renamed", mm.getName(book(A)));
    }

    /** A save runs Tessera's maintenance and writes; neither is a command the application could undo. */
    @Test
    void afterASaveTheApplicationsUndoUndoesItsOwnCommand() {
        command("move", () -> mm.add(shelf(C), mm.books, book(A)));
        session.save();
        assertEquals("move", stack.getUndoCommand().getLabel(), "the top of the undo stack is the application's");

        stack.undo();
        assertEquals(List.of("A"), names(shelf(A)), "the book is back on A's shelf");
        assertEquals(List.of("C"), names(shelf(C)));
        session.save();
        assertEquals(List.of("A"), coldNames(A), "and saved there");
        assertEquals(List.of("C"), coldNames(C));
    }

    /** A split is Tessera's work, not the application's: the application's undo undoes the command before it. */
    @Test
    void afterASplitTheApplicationsUndoUndoesItsOwnCommand() {
        command("rename", () -> mm.setName(book(B), "renamed"));
        EObject promoted = book(A);
        session.promoteToPartition(promoted);
        assertEquals("rename", stack.getUndoCommand().getLabel(), "the split is not on the undo stack");

        stack.undo();
        assertEquals("B", mm.getName(book(B)), "the rename is undone");
        assertTrue(session.partitionOf(promoted).id().equals(session.partitionOf(book(A)).id())
                && !session.partitionOf(promoted).id().equals(branchIds[A]), "and book A keeps its partition");
        session.save();
        assertEquals(List.of("B"), coldNames(B));
    }

    /**
     * Book A cites book B, across partitions, and its {@code cites} holds B as a proxy until something resolves it.
     * A command removes the citation from B's side: the inverse update removes B from A's list, matching B to the
     * proxy. Undoing it restores both sides, and A must cite B once, as the live book. EMF's recorder recorded the
     * proxy as what A's list lost, and the undo put it back beside the live book the opposite end re-added.
     */
    @Test
    void undoingAnEditOfACrossPartitionOppositeRestoresItOnce() {
        command("cite", () -> mm.add(book(A), cites, book(B)));
        session.save();
        DefaultPartitionManager cold = LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        EmfTransactionModelAccessStrategy coldAccess = (EmfTransactionModelAccessStrategy) cold.accessStrategy();
        TransactionalEditingDomain coldDomain = coldAccess.editingDomain();
        EObject coldRoot = cold.attachModel(rootId).root();
        EObject a = coldAccess.read(() -> mm.many(mm.many(mm.many(coldRoot, mm.branches).get(A), mm.shelves).get(0), mm.books).get(0));
        assertTrue(((org.eclipse.emf.ecore.util.InternalEList<?>) a.eGet(cites, false)).basicGet(0)
                instanceof EObject proxy && proxy.eIsProxy(), "A holds B as a proxy");
        execute(coldDomain, "uncite", () -> {
            EObject b = mm.many(mm.many(mm.many(coldRoot, mm.branches).get(B), mm.shelves).get(0), mm.books).get(0);
            java.util.List<?> citedBy = (java.util.List<?>) b.eGet(mm.book.getEStructuralFeature("citedBy"));
            assertEquals(a, citedBy.get(0), "B's citedBy resolves to A"); // B's side holds A as a proxy too
            citedBy.remove(a);
        });
        assertTrue(mm.many(a, cites).isEmpty(), "A cites nothing");

        coldDomain.getCommandStack().undo();
        assertEquals(List.of("B"), coldAccess.read(() -> mm.many(a, cites).stream().map(mm::getName).toList()),
                "A cites B once again");
    }

    /**
     * An edit made through an unresolved proxy whose target is loaded: A cites B, B's partition is loaded, and A's
     * {@code cites} still holds B as a proxy. Removing the citation from A's side updates the proxy's
     * {@code citedBy}, not loaded B's, so the undo must leave loaded B as it was. Tessera's recorder recorded the
     * removed proxy as loaded B, and the undo added A to B's {@code citedBy} beside the proxy B already held for it:
     * B was cited by A twice (docs/research/experiment-plan.md, finding 54).
     */
    @Test
    void undoingAnEditMadeThroughAnUnresolvedProxyLeavesItsLoadedTargetAsItWas() {
        command("cite", () -> mm.add(book(A), cites, book(B)));
        session.save();
        DefaultPartitionManager cold = LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        EmfTransactionModelAccessStrategy coldAccess = (EmfTransactionModelAccessStrategy) cold.accessStrategy();
        TransactionalEditingDomain coldDomain = coldAccess.editingDomain();
        EObject coldRoot = cold.attachModel(rootId).root();
        EObject a = coldAccess.read(() -> mm.many(mm.many(mm.many(coldRoot, mm.branches).get(A), mm.shelves).get(0), mm.books).get(0));
        EObject b = coldAccess.read(() -> mm.many(mm.many(mm.many(coldRoot, mm.branches).get(B), mm.shelves).get(0), mm.books).get(0));
        org.eclipse.emf.ecore.EReference citedBy = (org.eclipse.emf.ecore.EReference) mm.book.getEStructuralFeature("citedBy");
        assertTrue(((org.eclipse.emf.ecore.util.InternalEList<?>) a.eGet(cites, false)).basicGet(0)
                instanceof EObject proxy && proxy.eIsProxy(), "A holds B, loaded, as a proxy");

        execute(coldDomain, "uncite", () -> ((List<?>) a.eGet(cites, false)).remove(0));
        assertEquals(1, ((org.eclipse.emf.ecore.util.InternalEList<?>) b.eGet(citedBy, false)).basicList().size(),
                "the removal went through the proxy: loaded B still holds A");

        coldDomain.getCommandStack().undo();
        assertEquals(List.of("B"), coldAccess.read(() -> mm.many(a, cites).stream().map(mm::getName).toList()),
                "A cites B once again");
        assertEquals(List.of("A"), coldAccess.read(() -> mm.many(b, citedBy).stream().map(mm::getName).toList()),
                "and B is cited by A once");
    }

    /**
     * A command whose read fails: it navigates to a branch whose partition cannot be read, and renames a book. EMF
     * gives back an unresolved proxy, and the command would commit what it made without the branch. It rolls back,
     * and the application is told, by a {@link PartitionReadException} with the {@code RollbackException} beside it,
     * and makes the command again (docs/research/experiment-plan.md, findings 53 and 55).
     */
    @Test
    void aCommandWhoseReadFailsRollsBackAndSaysSo() {
        DefaultPartitionManager cold = LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        java.util.concurrent.atomic.AtomicBoolean failNextPartitionRead = new java.util.concurrent.atomic.AtomicBoolean();
        cold.resourceSet().getURIConverter().getURIHandlers().add(0, new org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl() {
            @Override
            public java.io.InputStream createInputStream(URI uri, Map<?, ?> options) throws java.io.IOException {
                if (uri.lastSegment().endsWith(".xmi") && failNextPartitionRead.getAndSet(false)) {
                    throw new java.io.IOException("injected: the read of " + uri.lastSegment() + " failed");
                }
                return super.createInputStream(uri, options);
            }
        });
        EmfTransactionModelAccessStrategy coldAccess = (EmfTransactionModelAccessStrategy) cold.accessStrategy();
        TransactionalEditingDomain coldDomain = coldAccess.editingDomain();
        EObject coldRoot = cold.attachModel(rootId).root();
        EObject a = coldAccess.read(() -> mm.many(mm.many(mm.many(coldRoot, mm.branches).get(A), mm.shelves).get(0), mm.books).get(0));
        Runnable edit = () -> {
            mm.setName(a, "renamed");
            mm.many(coldRoot, mm.branches).get(C); // C's partition: its read fails, and EMF hides it
        };

        failNextPartitionRead.set(true);
        PartitionReadException reported = assertThrows(PartitionReadException.class,
                () -> execute(coldDomain, "rename", edit));
        assertTrue(java.util.Arrays.stream(reported.getSuppressed())
                        .anyMatch(e -> e instanceof org.eclipse.emf.transaction.RollbackException),
                "the command rolled back, and the report says so");
        assertEquals("A", coldAccess.read(() -> mm.getName(a)), "nothing of the command is left");

        execute(coldDomain, "rename", edit);
        assertEquals("renamed", coldAccess.read(() -> mm.getName(a)), "made again, it succeeds");
        assertEquals(List.of("C"), coldAccess.read(() -> mm.many(mm.many(mm.many(coldRoot, mm.branches).get(C),
                mm.shelves).get(0), mm.books).stream().map(mm::getName).toList()));
    }

    /**
     * A command removes branch B; the save deletes its partition; the application undoes the removal. The branch must
     * come back whole, and the next save make it a partition again: the save had unloaded the removed partition,
     * turning the very objects the undo puts back into proxies.
     */
    @Test
    void undoingARemovalAfterTheSaveDeletedItsPartitionBringsItBack() {
        EObject removed = read(() -> mm.many(root, mm.branches).get(B));
        command("remove", () -> mm.many(root, mm.branches).remove(removed));
        session.save();
        assertFalse(java.nio.file.Files.exists(partitionFile(branchIds[B])), "the save deleted B's partition");

        stack.undo();
        assertEquals(List.of("B"), names(shelf(B)), "B is back, with its book");
        session.save();
        assertTrue(java.nio.file.Files.exists(partitionFile(branchIds[B])), "and is a partition again");
        assertEquals(List.of("B"), coldNames(B));
    }

    /**
     * A removal undone and redone before the save deletes the partitions nested in what it removed. Branch B is
     * merged into the root's partition and its book made a partition of its own; B is removed, and the removal
     * undone and redone. After the redo, EMF's change description holds the removed branch, to put it back on
     * another undo: the branch has a container, and the save took it for moved within the model and kept the
     * book's partition, an orphan on disk.
     */
    @Test
    void aRemovalUndoneAndRedoneBeforeTheSaveDeletesThePartitionsInIt() {
        session.inlinePartition(session.partitionOf(read(() -> book(B)))); // B is in the root's partition now
        String bookPartition = session.promoteToPartition(book(B)).id();
        EObject removed = read(() -> mm.many(root, mm.branches).get(B));
        command("remove", () -> mm.many(root, mm.branches).remove(removed));
        stack.undo();
        stack.redo();
        session.save();

        assertFalse(java.nio.file.Files.exists(partitionFile(bookPartition)), "the save deleted the book's partition");
        assertEquals(null, session.partitionById(bookPartition), "and forgot it");
    }

    /**
     * A command adds a branch; it is undone before a save, and redone after. The branch must keep its id: the save
     * made the undone branch, a fragment root added since the last save but no longer in the model, a partition
     * with a new id, and deleted it, and the redo brought the branch back with that id.
     */
    @Test
    void aBranchAddedUndoneSavedAndRedoneKeepsItsId() {
        EObject[] added = new EObject[1];
        command("add a branch", () -> {
            added[0] = mm.create(mm.branch);
            mm.add(root, mm.branches, added[0]);
        });
        String id = ((org.eclipse.emf.ecore.xmi.XMLResource) added[0].eResource()).getID(added[0]);
        stack.undo();
        session.save();
        stack.redo();
        session.save();

        assertEquals(id, session.partitionOf(added[0]).id(), "the redone branch's partition is named for its id");
        EObject again = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        EObject cold = mm.many(again, mm.branches).get(3);
        assertEquals(id, ((org.eclipse.emf.ecore.xmi.XMLResource) cold.eResource()).getID(cold), "and keeps it on disk");
    }

    /**
     * With undo turned off, nothing is recorded: no command can be undone, and an edit of a list of proxies loads
     * none of their partitions, as under plain access. Without it, EMF's change recorder reads the list resolved
     * to record its old value.
     */
    @Test
    void withUndoOffNothingIsRecordedAndNothingLoaded() {
        command("link", () -> {
            mm.add(book(A), mm.relatedBooks, book(B));
            mm.add(book(A), mm.relatedBooks, book(C));
        });
        session.save();
        DefaultPartitionManager cold = LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        EmfTransactionModelAccessStrategy coldAccess = (EmfTransactionModelAccessStrategy) cold.accessStrategy();
        coldAccess.setUndoEnabled(false);
        assertFalse(coldAccess.isUndoEnabled());
        EObject coldRoot = cold.attachModel(rootId).root();
        EObject a = coldAccess.read(() -> mm.many(mm.many(mm.many(coldRoot, mm.branches).get(A), mm.shelves).get(0), mm.books).get(0));
        long loaded = cold.partitions().stream().filter(Partition::isLoaded).count();
        TransactionalEditingDomain coldDomain = coldAccess.editingDomain();
        try {
            ((TransactionalCommandStack) coldDomain.getCommandStack()).execute(new RecordingCommand(coldDomain, "unlink") {
                @Override
                protected void doExecute() {
                    ((org.eclipse.emf.common.util.EList<?>) a.eGet(mm.relatedBooks, false)).remove(1);
                }
            }, Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE));
        } catch (InterruptedException | org.eclipse.emf.transaction.RollbackException e) {
            throw new IllegalStateException(e);
        }
        assertEquals(loaded, cold.partitions().stream().filter(Partition::isLoaded).count(),
                "the edit loaded no partition");
        assertFalse(coldDomain.getCommandStack().canUndo(), "and nothing can be undone");
    }

    /**
     * A command removes book A, whose reference to book B is a proxy: B's partition is not loaded. The removed book is
     * kept whole for the undo, its reference as it was. A merge then moves B into the root's partition and deletes
     * B's file, rewriting the proxies in loaded partitions, but not in the removed book. The undo put A back with a
     * reference to the deleted file, and the save wrote it. (A reopen still found B, by looking its ID up in the
     * loaded partitions, but only while the root's partition is loaded.)
     */
    @Test
    void anUndoAfterAMergePutsBackAReferenceToWhereItsTargetIsNow() {
        command("refer", () -> mm.add(book(A), mm.relatedBooks, book(B)));
        session.save();

        DefaultPartitionManager cold = LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        TransactionalEditingDomain coldDomain = ((EmfTransactionModelAccessStrategy) cold.accessStrategy()).editingDomain();
        EObject coldRoot = cold.attachModel(rootId).root();
        EObject shelfA = cold.accessStrategy().read(() -> mm.many(mm.many(coldRoot, mm.branches).get(A), mm.shelves).get(0));
        execute(coldDomain, "remove A", () -> mm.many(shelfA, mm.books).remove(0)); // its reference: a proxy to B's file
        EObject b = cold.accessStrategy().read(() -> mm.many(mm.many(mm.many(coldRoot, mm.branches).get(B), mm.shelves)
                .get(0), mm.books).get(0));
        cold.inlinePartition(cold.partitionOf(b)); // B moves into the root's partition; B's file goes
        coldDomain.getCommandStack().undo();
        cold.save();

        String fileOfB = partitionFile(branchIds[B]).getFileName().toString();
        String written = readString(partitionFile(branchIds[A]));
        assertFalse(written.contains(fileOfB), () -> "A's partition names B's deleted file: " + written);
        EObject again = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        EObject reopened = mm.many(mm.many(mm.many(again, mm.branches).get(A), mm.shelves).get(0), mm.books).get(0);
        EObject referred = mm.many(reopened, mm.relatedBooks).get(0);
        assertFalse(referred.eIsProxy(), () -> "A refers to B again: " + ((org.eclipse.emf.ecore.InternalEObject) referred).eProxyURI());
        assertEquals("B", mm.getName(referred));
    }

    /**
     * Book B is a partition of its own, inside branch B; in a fresh session neither is loaded until the branch is
     * read, and then the book is still a proxy in it. Removing the branch and saving deletes both partitions; undoing
     * the removal must bring the book back. The save deleted the book's file without loading it, and the undo put
     * the branch back with a proxy to that file: the book was lost.
     */
    @Test
    void anUndoAfterTheSaveBringsBackAPartitionNestedInTheRemovedOneThatWasNeverLoaded() {
        session.promoteToPartition(book(B));
        session.save();

        DefaultPartitionManager cold = LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        TransactionalEditingDomain coldDomain = ((EmfTransactionModelAccessStrategy) cold.accessStrategy()).editingDomain();
        EObject coldRoot = cold.attachModel(rootId).root();
        EObject branch = cold.accessStrategy().read(() -> mm.many(coldRoot, mm.branches).get(B)); // the book: a proxy
        execute(coldDomain, "remove B", () -> mm.many(coldRoot, mm.branches).remove(branch));
        cold.save(); // deletes B's partition and its book's
        assertFalse(cold.hasPendingMaintenance(), "loading the book into the removed branch is no edit");
        coldDomain.getCommandStack().undo();
        cold.save();

        assertEquals(List.of("B"), coldNames(B), "B is back with its book");
    }

    /**
     * The same with the book's partition evicted after the branch was removed, so that the proxy in the removed
     * branch is the one the eviction put there, which Tessera records as the partition's root. The save took that
     * proxy for a partition it knew and deleted its file without loading it, and the undo again brought the branch
     * back with a proxy to the deleted file (finding 58, found by the confirmatory equivalence gate).
     */
    @Test
    void anUndoAfterTheSaveBringsBackAPartitionNestedInTheRemovedOneThatWasEvicted() {
        com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager eviction =
                new com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager();
        eviction.setResidentBudget(64);
        session.installEviction(eviction);
        Partition own = session.promoteToPartition(book(B));
        session.save();
        EObject branch = read(() -> mm.many(root, mm.branches).get(B));
        command("remove B", () -> mm.many(root, mm.branches).remove(branch));

        eviction.setResidentBudget(1);
        eviction.onMemoryPressure(); // everything that may go, goes
        eviction.setResidentBudget(64);
        assertFalse(own.isLoaded(), "the book's partition was evicted: a proxy in the removed branch is its root");
        session.save(); // deletes B's partition and its book's
        stack.undo();
        session.save();

        assertEquals(List.of("B"), coldNames(B), "B is back with its book");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
    }

    /**
     * A command adds a branch and fills it, and the save that makes it a partition fails at a later write. The undo history must
     * hold the new partition all the same: it was told of a save's repartitioning only when the save succeeded, so
     * the partition, written and unheld, was evicted, and the undo changed a dead copy. EMF then rolled the undo
     * back and flushed the history, and the partition was left detached from its model (finding 41, found by the
     * exhaustive sequences' failure points).
     */
    @Test
    void afterASaveThatFailedTheUndoOfAnAddedBranchFindsItsPartitionLoaded() {
        com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager eviction =
                new com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager();
        eviction.setResidentBudget(64);
        session.installEviction(eviction);
        boolean[] fail = {false};
        session.resourceSet().getURIConverter().getURIHandlers().add(0,
                new org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl() {
                    @Override
                    public java.io.OutputStream createOutputStream(URI uri, Map<?, ?> options) throws java.io.IOException {
                        if (fail[0] && !uri.toString().contains("/partitions/")
                                && !uri.toString().contains("/journal/")) { // a sidecar in place: after the partitions
                            fail[0] = false;
                            throw new java.io.IOException("disk full");
                        }
                        return super.createOutputStream(uri, options);
                    }
                });
        EObject[] added = new EObject[1];
        command("add a branch with a shelf", () -> {
            added[0] = mm.create(mm.branch);
            mm.add(root, mm.branches, added[0]);
            mm.add(added[0], mm.shelves, mm.create(mm.shelf)); // a change to the branch itself, which the undo reverses
        });
        fail[0] = true;
        session.save(); // committed (ADR 0018): the sidecar write that fails in place is made by the next save
        Partition made = session.partitionOf(added[0]);
        assertTrue(made != null && made.root() == added[0] && !made.isDirty(),
                "the save made the branch a partition and wrote it, before a write in place failed");
        assertTrue(eviction.isHeld(made), "the undo history holds the new partition");

        eviction.setResidentBudget(1);
        eviction.onMemoryPressure(); // everything that may go, goes
        eviction.setResidentBudget(64);
        assertTrue(made.isLoaded(), "so an eviction pass keeps it");
        stack.undo();

        assertEquals(3, read(() -> mm.many(root, mm.branches).size()), "the undo took the branch out again");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
        session.save();
        EObject again = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals(3, mm.many(again, mm.branches).size(), "and the next save stores the model without it");
        assertFalse(java.nio.file.Files.exists(partitionFile(made.id())), "nor its partition");
    }

    /**
     * A command moves book A to B's shelf; the book is then split into a partition of its own, which is evicted.
     * The undo must move the live book back. The history held the partitions of the objects the command changed,
     * the two shelves', but not the moved book's own: evicted, the book the recorded changes refer to was a dead
     * copy, and the undo put that back while taking the live one out, whose partition the next save then deleted
     * (finding 42, found by the exhaustive sequences).
     */
    @Test
    void theUndoOfAMoveFindsTheMovedObjectLoadedAfterItBecameAPartition() {
        com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager eviction =
                new com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager();
        eviction.setResidentBudget(64);
        session.installEviction(eviction);
        EObject a = book(A);
        command("move book A to B's shelf", () -> mm.add(shelf(B), mm.books, a));
        Partition own = session.promoteToPartition(a);
        session.save();
        assertTrue(eviction.isHeld(own), "the undo history holds the moved book's own partition");

        eviction.setResidentBudget(1);
        eviction.onMemoryPressure(); // everything that may go, goes
        eviction.setResidentBudget(64);
        stack.undo();

        assertEquals(List.of("A"), names(shelf(A)), "the undo moved the book back");
        assertEquals(List.of("B"), names(shelf(B)));
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
        session.save();
        assertEquals(List.of("A"), coldNames(A), "and the save stores it there");
        assertEquals(List.of("B"), coldNames(B));
    }

    /**
     * A command renames A's book, the save stores it, and A's partition is refreshed: its objects are new ones, and
     * the command's recorded change is to the old. An undo then changed a dead copy and left the live book renamed,
     * where the model it was undone on had it back (finding 47, found by the exhaustive sequences at depth 4). The
     * history drops the command instead, and every older one.
     */
    @Test
    void aRefreshDropsTheCommandsItCouldNoLongerUndo() {
        command("other", () -> mm.setName(book(B), "B, renamed"));
        command("rename", () -> mm.setName(book(A), "renamed"));
        session.save();
        assertTrue(stack.canUndo());

        session.refresh(session.partitionById(branchIds[A]));
        assertFalse(stack.canUndo(), "the rename touched the refreshed partition, and the older command goes with it");
        assertEquals("renamed", mm.getName(book(A)), "the refreshed book is as stored");
        assertEquals("B, renamed", mm.getName(book(B)));
    }

    /** A command on a partition the refresh did not reload, newer than the one it drops, stays undoable. */
    @Test
    void aRefreshKeepsTheNewerCommandsOnOtherPartitions() {
        command("rename", () -> mm.setName(book(A), "renamed"));
        command("other", () -> mm.setName(book(B), "B, renamed"));
        session.save();

        session.refresh(session.partitionById(branchIds[A]));
        assertTrue(stack.canUndo());
        assertEquals("other", stack.getUndoCommand().getLabel());
        stack.undo();
        assertEquals("B", mm.getName(book(B)));
        assertFalse(stack.canUndo(), "the rename of A's book is gone");
    }

    /** Releasing the model lets its partitions go: the history drops the commands that touched them. */
    @Test
    void releasingTheModelDropsItsCommands() {
        command("rename", () -> mm.setName(book(A), "renamed"));
        session.save();
        session.releaseModel(session.partitionById(rootId));
        assertFalse(stack.canUndo());
    }

    // --- helpers ------------------------------------------------------------------------------------

    private void execute(TransactionalEditingDomain on, String label, Runnable edit) {
        try {
            ((TransactionalCommandStack) on.getCommandStack()).execute(new RecordingCommand(on, label) {
                @Override
                protected void doExecute() {
                    edit.run();
                }
            }, Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE));
        } catch (InterruptedException | org.eclipse.emf.transaction.RollbackException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String readString(Path file) {
        try {
            return java.nio.file.Files.readString(file);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private Path partitionFile(String id) {
        return Path.of(new com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver(base)
                .partitionResourceUri(id).toFileString());
    }

    private void command(String label, Runnable edit) {
        try {
            ((TransactionalCommandStack) stack).execute(new RecordingCommand(domain, label) {
                @Override
                protected void doExecute() {
                    edit.run();
                }
            }, Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE));
        } catch (InterruptedException | org.eclipse.emf.transaction.RollbackException e) {
            throw new IllegalStateException(e);
        }
    }

    private EObject shelf(int branch) {
        return read(() -> mm.many(mm.many(root, mm.branches).get(branch), mm.shelves).get(0));
    }

    private EObject book(int branch) {
        return read(() -> mm.many(shelf(branch), mm.books).get(0));
    }

    private List<String> names(EObject shelf) {
        return read(() -> mm.many(shelf, mm.books).stream().map(mm::getName).toList());
    }

    private <T> T read(java.util.function.Supplier<T> read) {
        return access.read(read);
    }

    private List<String> coldNames(int branch) {
        EObject again = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        return mm.many(mm.many(mm.many(again, mm.branches).get(branch), mm.shelves).get(0), mm.books).stream()
                .map(mm::getName).toList();
    }
}
