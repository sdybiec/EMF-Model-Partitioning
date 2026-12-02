// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    @BeforeEach
    void persistModel() {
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

    // --- helpers ------------------------------------------------------------------------------------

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
