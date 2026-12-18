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
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * The undo history and eviction under the EMF Transaction access strategy (spec §7.3, §11.3).
 *
 * <ul>
 *   <li>The partitions a command in the undo or redo history changed stay resident while it is there: an undo
 *       replays recorded changes onto the objects that were changed, and an evicted partition's objects are
 *       dead copies (EMF's {@code unload()} proxifies in place), where an undo would be silently lost.</li>
 *   <li>The history holds at most a configured number of partitions: past it, the oldest commands are dropped
 *       from the history and their partitions released, and {@code canUndo()} says so.</li>
 * </ul>
 *
 * <p>The model: branches A, B and C, a partition each, one shelf each, one book on each shelf ("A", "B", "C").
 * Compiled and run only under the {@code emf-transaction} Maven profile.
 */
class UndoHistoryHoldsTest {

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

    /**
     * An eviction pass while the rename is in the history keeps B's partition resident, so that the undo changes
     * the live book rather than a dead copy of it.
     */
    @Test
    void anEvictionPassKeepsWhatTheHistoryChanged() {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject renamed = book(B);
        command("rename", () -> mm.setName(renamed, "renamed"));
        assertEquals("A", mm.getName(book(A)), "A is loaded too, by a read");
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertTrue(session.partitionById(branchIds[B]).isLoaded(), "B stays resident while the rename can be undone");
        assertFalse(session.partitionById(branchIds[A]).isLoaded(), "A, which no command changed, is evicted");

        stack.undo();
        assertEquals("B", mm.getName(book(B)), "the undo reverts the live book");
        assertTrue(session.partitionById(branchIds[B]).isLoaded(), "and B stays resident for the redo");
        session.save();
        assertEquals(List.of("B"), coldNames(B));
    }

    /**
     * A command that reads A and C and renames B changed only B, so the history holds only B. Loading a partition
     * sends notifications too (the resource's contents and loaded state, the proxies it resolves), and the history
     * held every partition they came from: a command that read past the budget kept all it read loaded, for an undo
     * that needs none of it.
     */
    @Test
    void aCommandHoldsOnlyThePartitionsItChanged() {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        command("rename after reading", () -> {
            mm.getName(book(A));
            mm.getName(book(C));
            mm.setName(book(B), "renamed");
        });
        assertEquals(java.util.Set.of(branchIds[B]),
                ((com.humanfactor.emf.partitioning.access.HistoryCommandStack) stack).heldPartitionIds(),
                "only the branch it renamed");
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertFalse(session.partitionById(branchIds[A]).isLoaded(), "A, only read, can be evicted");
        assertFalse(session.partitionById(branchIds[C]).isLoaded(), "and C");

        stack.undo();
        assertEquals("B", mm.getName(book(B)), "the undo still reaches the live book");
    }

    /** A move changes two partitions, the one it left and the one it went to: both stay resident for its undo. */
    @Test
    void anEvictionPassKeepsBothEndsOfAMove() {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        command("move", () -> mm.add(shelf(C), mm.books, book(A)));
        assertEquals("B", mm.getName(book(B)), "B is loaded too, by a read");
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertTrue(session.partitionById(branchIds[A]).isLoaded() && session.partitionById(branchIds[C]).isLoaded(),
                "A and C stay resident while the move can be undone");
        assertFalse(session.partitionById(branchIds[B]).isLoaded(), "B is evicted");

        stack.undo();
        assertEquals(List.of("A"), names(shelf(A)), "the undo moves the book back");
        assertEquals(List.of("C"), names(shelf(C)));
        session.save();
        assertEquals(List.of("A"), coldNames(A), "and the save keeps it there");
        assertEquals(List.of("C"), coldNames(C));
    }

    /**
     * A command that loads a partition after another was loaded has an eviction pass to run inside its transaction.
     * An unload there would be recorded with the command, and undoing the command would replay it, putting the dead
     * tree back in place of the live one. The pass waits for the transaction to close.
     */
    @Test
    void noEvictionRunsInsideACommand() {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        eviction.setResidentBudget(2); // the root and one branch
        boolean[] loadedInside = new boolean[1];
        command("rename after reading", () -> {
            assertEquals("A", mm.getName(book(A)));
            assertEquals("C", mm.getName(book(C))); // so that A is no longer the partition loaded last
            mm.setName(book(B), "renamed"); // loading B would evict A, inside the command
            loadedInside[0] = session.partitionById(branchIds[A]).isLoaded();
        });
        assertTrue(loadedInside[0], "A was not evicted inside the command"); // the pass ending it may evict A

        stack.undo();
        assertEquals("A", mm.getName(book(A)), "A reads whole after the undo");
        assertEquals("B", mm.getName(book(B)));
        eviction.onMemoryPressure();
        session.save();
        assertEquals(List.of("A"), coldNames(A));
        assertEquals(List.of("B"), coldNames(B));
    }

    /**
     * A command adds a branch with a book, and another moves the book to A's shelf; the save makes the new branch a
     * partition of its own. The move's undo needs that partition, which did not exist when the move ran: what the
     * history holds follows its objects into the partitions a save, a split or a merge puts them in.
     */
    @Test
    void theHistoryHoldsFollowItsObjectsIntoNewPartitions() {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject[] added = new EObject[2];
        command("add a branch", () -> {
            EObject branch = mm.create(mm.branch);
            mm.add(root, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            EObject book = mm.create(mm.book);
            mm.setName(book, "N");
            mm.add(shelf, mm.books, book);
            added[0] = branch;
            added[1] = book;
        });
        command("move", () -> mm.add(shelf(A), mm.books, added[1]));
        session.save();
        Partition created = session.partitionOf(added[0]);
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertTrue(created.isLoaded(), "the new branch's partition is held for the move's undo");

        stack.undo();
        assertEquals(List.of("A"), names(shelf(A)));
        assertEquals(List.of("N"), read(() -> mm.many(mm.many(added[0], mm.shelves).get(0), mm.books).stream()
                .map(mm::getName).toList()), "the book is back on the new branch's shelf");
        session.save();
        assertEquals(List.of("N"), coldNames(3));
    }

    /** Flushing the history, or a new command discarding undone ones, releases what they held. */
    @Test
    void partitionsAreReleasedWhenTheirCommandsLeaveTheHistory() {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        command("rename B", () -> mm.setName(book(B), "renamed"));
        stack.undo();
        command("rename C", () -> mm.setName(book(C), "renamed")); // discards the undone rename of B
        assertFalse(stack.canRedo());
        eviction.setResidentBudget(1);
        session.operation().close(); // the pass between operations: changed partitions, saved, may go
        assertFalse(session.partitionById(branchIds[B]).isLoaded(), "B is released with the discarded command");
        assertTrue(session.partitionById(branchIds[C]).isLoaded(), "C is still held");

        stack.flush();
        eviction.onMemoryPressure();
        assertFalse(session.partitionById(branchIds[C]).isLoaded(), "C is released when the history is flushed");
    }

    /** Past the limit, the oldest commands leave the history, and their partitions are released. */
    @Test
    void theHistoryHoldsAtMostItsLimitOfPartitions() {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        access.setUndoHistoryPartitionLimit(1);
        command("rename A", () -> mm.setName(book(A), "renamed A"));
        command("rename B", () -> mm.setName(book(B), "renamed B"));

        assertEquals("rename B", stack.getUndoCommand().getLabel());
        stack.undo();
        assertFalse(stack.canUndo(), "the rename of A left the history when the rename of B passed the limit");
        assertEquals("renamed A", mm.getName(book(A)));
        eviction.setResidentBudget(1);
        session.operation().close(); // the pass between operations: changed partitions, saved, may go
        assertTrue(session.partitionById(branchIds[B]).isLoaded(), "B is held for the redo");
        assertFalse(session.partitionById(branchIds[A]).isLoaded(), "A is released");
    }

    /**
     * A command is an operation (since 2.0): the partitions it changes stay loaded until its transaction has
     * committed, and the pass that ends it saves the model and evicts them, if only they are left to bring residency
     * within budget. No pass outside a command evicts a changed partition.
     */
    @Test
    void aCommandIsAnOperation() {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        access.setUndoEnabled(false); // so that no history holds what the command changed
        eviction.setResidentBudget(1);
        command("rename B, reading A and C", () -> {
            mm.setName(book(B), "renamed");
            assertEquals("A", mm.getName(book(A)));
            assertEquals("C", mm.getName(book(C)));
            assertTrue(session.partitionById(branchIds[B]).isLoaded(), "B stays loaded inside the command");
        });
        assertFalse(session.partitionById(branchIds[B]).isLoaded(), "the command's end saved the model and evicted B");
        assertEquals(List.of("renamed"), coldNames(B), "and the rename persisted");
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
