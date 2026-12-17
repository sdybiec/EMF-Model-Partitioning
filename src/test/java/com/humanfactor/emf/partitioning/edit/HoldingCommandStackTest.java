// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.StaleObjectException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.edit.command.SetCommand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Undo and redo after an eviction, with the history's holds within a limit. */
class HoldingCommandStackTest {

    @TempDir
    Path dir;

    private LibraryFixture library;
    private final List<Integer> trimmed = new ArrayList<>();

    @BeforeEach
    void store() {
        library = new LibraryFixture(dir);
    }

    private HoldingCommandStack stack(DefaultPartitionManager manager, int limit) {
        return new HoldingCommandStack(manager, limit, exception -> {
            throw exception instanceof RuntimeException runtime ? runtime : new IllegalStateException(exception);
        }, trimmed::add);
    }

    private void rename(TesseraEditingDomain domain, EObject object, String name) {
        domain.getCommandStack().execute(SetCommand.create(domain, object, library.name(object), name));
    }

    private void browseTheOthers(EObject root) {
        for (int b = 1; b < LibraryFixture.BRANCHES; b++) {
            library.read(root, b);
        }
    }

    private String stored(int branch) {
        return library.read(library.root(library.open(0)), branch);
    }

    @Test
    void withoutHoldsAnUndoAfterAnEvictionFails() {
        DefaultPartitionManager manager = library.open(2);
        EObject root = library.root(manager);
        TesseraEditingDomain domain = new TesseraEditingDomain(LibraryFixture.adapterFactory(),
                ReportingCommandStack.rethrowing(), manager);
        rename(domain, library.branch(root, 0), "Renamed");
        manager.save();
        browseTheOthers(root);
        assertFalse(library.loaded(manager, 0));
        assertThrows(StaleObjectException.class, () -> domain.getCommandStack().undo());
    }

    @Test
    void anUndoAfterBrowsingElsewhereRestoresTheStoredModel() {
        DefaultPartitionManager manager = library.open(2);
        EObject root = library.root(manager);
        // snippet:start holding-command-stack
        HoldingCommandStack stack = new HoldingCommandStack(manager, 8, // hold at most 8 partitions for undo
                this::showError, dropped -> showNotice(dropped + " oldest edits can no longer be undone"));
        TesseraEditingDomain domain = new TesseraEditingDomain(LibraryFixture.adapterFactory(), stack, manager);
        // snippet:end holding-command-stack
        rename(domain, library.branch(root, 0), "Renamed");
        manager.save();
        browseTheOthers(root);
        assertTrue(library.loaded(manager, 0), "the history holds the renamed branch's partition");

        stack.undo();
        manager.save();
        assertEquals("Branch 0", stored(0), "undone and stored");
        stack.redo();
        manager.save();
        assertEquals("Renamed", stored(0), "redone and stored");
        assertTrue(errors.isEmpty(), errors.toString());
        assertTrue(notices.isEmpty(), "within the limit: nothing dropped");
    }

    private final List<Exception> errors = new ArrayList<>();
    private final List<String> notices = new ArrayList<>();

    private void showError(Exception exception) {
        errors.add(exception);
    }

    private void showNotice(String notice) {
        notices.add(notice);
    }

    @Test
    void pastTheLimitTheOldestEditsAreDropped() {
        DefaultPartitionManager manager = library.open(2);
        EObject root = library.root(manager);
        HoldingCommandStack stack = stack(manager, 2); // a rename holds the branch's partition and the root's
        TesseraEditingDomain domain = new TesseraEditingDomain(LibraryFixture.adapterFactory(), stack, manager);
        rename(domain, library.branch(root, 0), "First");
        assertTrue(trimmed.isEmpty());
        rename(domain, library.branch(root, 1), "Second");

        assertEquals(List.of(1), trimmed, "the oldest edit was dropped, and the application told");
        assertFalse(stack.heldPartitionIds().contains(library.branchIds.get(0)), "and its partition released");
        assertTrue(stack.heldPartitionIds().contains(library.branchIds.get(1)));
        stack.undo();
        assertFalse(stack.canUndo(), "only the newest edit is left to undo");
        manager.save();
        assertEquals("First", stored(0));
        assertEquals("Branch 1", stored(1));
    }

    @Test
    void aNewEditAfterAnUndoReleasesTheDiscardedRedo() {
        DefaultPartitionManager manager = library.open(0);
        EObject root = library.root(manager);
        HoldingCommandStack stack = stack(manager, 8);
        TesseraEditingDomain domain = new TesseraEditingDomain(LibraryFixture.adapterFactory(), stack, manager);
        rename(domain, library.branch(root, 0), "First");
        stack.undo();
        assertTrue(stack.heldPartitionIds().contains(library.branchIds.get(0)), "held while it can be redone");
        rename(domain, library.branch(root, 1), "Second");
        assertFalse(stack.canRedo());
        assertFalse(stack.heldPartitionIds().contains(library.branchIds.get(0)), "released with the redo");
    }

    @Test
    void flushReleasesEverything() {
        DefaultPartitionManager manager = library.open(2);
        EObject root = library.root(manager);
        HoldingCommandStack stack = stack(manager, 8);
        TesseraEditingDomain domain = new TesseraEditingDomain(LibraryFixture.adapterFactory(), stack, manager);
        rename(domain, library.branch(root, 0), "Renamed");
        manager.save();
        stack.flush();
        assertTrue(stack.heldPartitionIds().isEmpty());
        browseTheOthers(root);
        assertFalse(library.loaded(manager, 0), "nothing holds the branch any more");
    }

    @Test
    void aCommandThatCannotExecuteHoldsNothing() {
        DefaultPartitionManager manager = library.open(0);
        HoldingCommandStack stack = stack(manager, 8);
        stack.execute(org.eclipse.emf.common.command.UnexecutableCommand.INSTANCE);
        assertFalse(stack.canUndo());
        assertTrue(stack.heldPartitionIds().isEmpty());
    }
}
