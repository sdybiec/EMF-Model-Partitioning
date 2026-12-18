// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.StaleObjectException;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.eclipse.emf.common.command.AbstractCommand;
import org.eclipse.emf.common.command.Command;
import org.eclipse.emf.common.command.UnexecutableCommand;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.edit.command.SetCommand;
import org.eclipse.emf.edit.domain.AdapterFactoryEditingDomain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The helpers for EMF.Edit applications, over a library Tessera evicts from. */
class EditHelpersTest {

    @TempDir
    Path dir;

    private LibraryFixture library;

    @BeforeEach
    void store() {
        library = new LibraryFixture(dir);
    }

    /** Keeps branch 0, then reads branches 1 and 2 under a budget of 2: branch 0 becomes a dead copy. */
    private EObject deadBranch(DefaultPartitionManager manager) {
        EObject root = library.root(manager);
        EObject kept = library.branch(root, 0);
        library.read(root, 1);
        library.read(root, 2);
        assertTrue(kept.eIsProxy(), "branch 0 was evicted: the reference kept is a dead copy");
        return kept;
    }

    @Test
    void aPlainEditingDomainsCommandOnADeadCopyFails() {
        DefaultPartitionManager manager = library.open(2);
        EObject kept = deadBranch(manager);
        AdapterFactoryEditingDomain domain = new AdapterFactoryEditingDomain(LibraryFixture.adapterFactory(),
                ReportingCommandStack.rethrowing(), manager.resourceSet());
        Command rename = SetCommand.create(domain, kept, library.name(kept), "Renamed");
        assertThrows(StaleObjectException.class, () -> domain.getCommandStack().execute(rename));
    }

    @Test
    void tesserasEditingDomainActsOnTheLiveObject() {
        DefaultPartitionManager manager = library.open(2);
        EObject kept = deadBranch(manager);
        // snippet:start editing-domain
        TesseraEditingDomain domain = new TesseraEditingDomain(LibraryFixture.adapterFactory(),
                ReportingCommandStack.rethrowing(), manager);
        domain.getCommandStack().execute(SetCommand.create(domain, kept, library.name(kept), "Renamed"));
        // snippet:end editing-domain
        assertTrue(domain.getCommandStack().canUndo(), "the command ran");
        manager.save();
        assertEquals("Renamed", library.read(library.root(library.open(0)), 0), "stored");

        domain.getCommandStack().undo();
        manager.save();
        assertEquals("Branch 0", library.read(library.root(library.open(0)), 0), "undone and stored");
    }

    @Test
    void theLiveObjectOfADeadFragmentRootIsInItsContainer() {
        DefaultPartitionManager manager = library.open(2);
        EObject root = library.root(manager);
        EObject kept = deadBranch(manager);
        EObject live = manager.current(kept);
        assertFalse(live.eIsProxy());
        // EMF.Edit finds an object's parent, and the commands to add siblings, through its container.
        assertSame(root, live.eContainer(), "contained where it was");
        assertSame(live, library.branch(root, 0), "the one navigation returns");
    }

    @Test
    void emfEditFindsTesserasEditingDomainFromTheModel() {
        DefaultPartitionManager manager = library.open(2);
        TesseraEditingDomain domain = new TesseraEditingDomain(LibraryFixture.adapterFactory(),
                ReportingCommandStack.rethrowing(), manager);
        EObject branch = library.branch(library.root(manager), 0);
        // How a property sheet finds the domain to run its change as a command.
        assertSame(domain, AdapterFactoryEditingDomain.getEditingDomainFor(branch));
        TesseraEditingDomain second = new TesseraEditingDomain(LibraryFixture.adapterFactory(),
                ReportingCommandStack.rethrowing(), manager);
        assertSame(domain, AdapterFactoryEditingDomain.getEditingDomainFor(branch), "the first one registered stays");
        assertSame(manager, second.manager());
    }

    @Test
    void aCommandOnAnObjectDeletedSinceIsUnexecutable() {
        DefaultPartitionManager session = library.open(2);
        EObject root = library.root(session);
        EObject shelf = library.mm.many(library.branch(root, 0), library.mm.shelves).get(0);
        EObject book = library.mm.many(shelf, library.mm.books).get(0);
        library.read(root, 1);
        library.read(root, 2);
        assertTrue(book.eIsProxy());

        DefaultPartitionManager other = library.open(0); // another session deletes the shelf and its book
        library.mm.many(library.branch(library.root(other), 0), library.mm.shelves).clear();
        other.save();

        TesseraEditingDomain domain = new TesseraEditingDomain(LibraryFixture.adapterFactory(),
                ReportingCommandStack.rethrowing(), session);
        Command rename = SetCommand.create(domain, book, library.name(book), "Renamed");
        assertSame(UnexecutableCommand.INSTANCE, rename);
        assertFalse(rename.canExecute());
    }

    @Test
    void theReportingCommandStackHandsOnWhatACommandThrows() {
        List<Exception> reported = new ArrayList<>();
        ReportingCommandStack stack = new ReportingCommandStack(reported::add);
        stack.execute(new AbstractCommand() {
            @Override
            protected boolean prepare() {
                return true;
            }

            @Override
            public void execute() {
                throw new IllegalStateException("refused");
            }

            @Override
            public void redo() {
            }
        });
        assertEquals(1, reported.size());
        assertEquals("refused", reported.get(0).getMessage());
        assertFalse(stack.canUndo());
    }

    @Test
    void shownPartitionsReportsWhatIsShownWithoutLoadingIt() {
        DefaultPartitionManager manager = library.open(2);
        ShownPartitions shown = new ShownPartitions(manager);
        EObject kept = deadBranch(manager);
        shown.show(List.of(kept, "not a model object"));
        assertEquals(Set.of(library.branchIds.get(0)), shown.partitionIds(), "the dead copy's partition");
        assertFalse(library.loaded(manager, 0), "and showing it loaded nothing");

        EObject live = library.branch(library.root(manager), 1);
        shown.show(List.of(live));
        assertEquals(Set.of(library.branchIds.get(1)), shown.partitionIds(), "replaced, by a live object's");
        assertTrue(shown.inUse(manager.partitionOf(live)));
    }

    @Test
    void shownPartitionsKeepsTheSelectionLoaded() {
        DefaultPartitionManager manager = library.open(0);
        // snippet:start shown-partitions
        ShownPartitions shown = new ShownPartitions(manager);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(4); // room beyond what is shown, as an advisor needs
        eviction.setAdvisor(shown);
        manager.installEviction(eviction);
        // snippet:end shown-partitions
        EObject root = library.root(manager);
        shown.show(List.of(library.branch(root, 0))); // whenever the selection or the expanded nodes change
        for (int b = 1; b < LibraryFixture.BRANCHES; b++) {
            library.read(root, b);
        }
        assertTrue(library.loaded(manager, 0), "the shown branch stayed");
    }

    @Test
    void theRefresherRunsOneRefreshForManyEvictions() {
        List<Runnable> scheduled = new ArrayList<>();
        int[] refreshes = {0};
        EvictionRefresher refresher = new EvictionRefresher(scheduled::add, () -> refreshes[0]++);
        refresher.evicted(List.of());
        refresher.evicted(List.of());
        refresher.reloaded(null);
        assertEquals(1, scheduled.size(), "one refresh, however many evictions; none for a reload");
        scheduled.remove(0).run();
        assertEquals(1, refreshes[0]);
        refresher.evicted(List.of());
        assertEquals(1, scheduled.size(), "after it ran, the next eviction schedules another");

        EvictionRefresher onReload = new EvictionRefresher(scheduled::add, () -> refreshes[0]++, true);
        scheduled.clear();
        onReload.reloaded(null);
        assertEquals(1, scheduled.size(), "with onReload, a reload schedules one");
    }

    @Test
    void aRefreshThatEvictsDoesNotScheduleAnother() {
        // A view showing more partitions than the budget holds: its refresh loads them, which evicts others.
        DefaultPartitionManager manager = library.open(2);
        List<Runnable> scheduled = new ArrayList<>();
        int[] refreshes = {0};
        EObject root = library.root(manager);
        manager.addLifecycleListener(new EvictionRefresher(scheduled::add, () -> {
            refreshes[0]++;
            for (int b = 0; b < LibraryFixture.BRANCHES; b++) {
                library.read(root, b);
            }
        }));
        deadBranch(manager);
        assertEquals(1, scheduled.size());
        scheduled.remove(0).run();
        assertEquals(1, refreshes[0]);
        assertTrue(scheduled.isEmpty(), "the refresh's own evictions schedule no other refresh");
        library.read(root, 0);
        library.read(root, 1);
        assertEquals(1, scheduled.size(), "an eviction after it schedules the next");
    }

    @Test
    void theRefresherIsToldByTheManager() {
        DefaultPartitionManager manager = library.open(2);
        List<Runnable> scheduled = new ArrayList<>();
        manager.addLifecycleListener(new EvictionRefresher(scheduled::add, () -> { }));
        deadBranch(manager);
        assertEquals(1, scheduled.size());
    }
}
