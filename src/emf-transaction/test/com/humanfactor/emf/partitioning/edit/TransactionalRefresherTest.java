// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

/**
 * {@link EvictionRefresher} under EMF Transaction, as an editor on a transactional editing domain uses it: told of the
 * evictions browsing causes, once; told once, after the commit, of the evictions a command's reads cause, since no
 * eviction runs while a write transaction is open, while the history keeps what the command changed for its undo; and
 * a refresh that reads the whole model, plainly or in a read transaction, neither fails nor schedules itself again. The library has six branches, a partition each, under a budget of 2. Compiled
 * and run only under the {@code emf-transaction} Maven profile.
 */
class TransactionalRefresherTest {

    /** EMF Validation is not on the build's class path. */
    private static final Map<String, Object> OPTIONS = Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE);

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private String rootId;
    private DefaultPartitionManager manager;
    private TransactionalEditingDomain domain;
    private EObject root;
    private final List<Runnable> scheduled = new ArrayList<>();

    @BeforeEach
    void openTheLibrary() {
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("library.xmi"));
        monolith.getContents().add(LibraryFixture.model(mm));
        rootId = builder.partition(monolith).id();
        builder.save();

        manager = LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        domain = ((EmfTransactionModelAccessStrategy) manager.accessStrategy()).editingDomain();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2);
        manager.installEviction(eviction);
        root = manager.attachModel(rootId).root();
    }

    private List<EObject> branches() {
        return mm.many(root, mm.branches);
    }

    private List<String> readEveryBranch() {
        List<String> names = new ArrayList<>();
        branches().forEach(branch -> names.add(mm.getName(branch)));
        return names;
    }

    private long loaded() {
        return manager.partitions().stream().filter(Partition::isLoaded).count();
    }

    @Test
    void browsingSchedulesOneRefresh() {
        manager.addLifecycleListener(new EvictionRefresher(scheduled::add, () -> { }));

        readEveryBranch();

        assertEquals(1, scheduled.size(), "one refresh, however many partitions browsing evicted");
    }

    /**
     * A command that reads every branch and renames one: its reads load partitions past the budget, but nothing is
     * evicted while its write transaction is open. When it commits, the pass that ends it evicts what it only read,
     * and the refresher is told once. The branch it changed stays loaded: the history command stack keeps it for
     * the command's undo.
     */
    @Test
    void aCommandsEvictionsAreReportedOnceAfterItCommits() {
        int[] scheduledInside = {-1};
        manager.addLifecycleListener(new EvictionRefresher(scheduled::add, () -> { }));
        RecordingCommand renameTheFirstAfterReadingAll = new RecordingCommand(domain, "read all, rename one") {
            @Override
            protected void doExecute() {
                readEveryBranch();
                mm.setName(branches().get(0), "Renamed");
                scheduledInside[0] = scheduled.size();
            }
        };

        execute(renameTheFirstAfterReadingAll);

        assertEquals(0, scheduledInside[0], "nothing is evicted while the write transaction is open");
        assertEquals(1, scheduled.size(), "once it commits, its evictions schedule one refresh");
        assertTrue(loaded() <= 3, "the budget, and the renamed branch held for undo: " + loaded());
        assertTrue(manager.partitionOf(branches().get(0)).isLoaded(), "the renamed branch is kept for its undo");
        domain.getCommandStack().undo();
        assertEquals("Branch 0", mm.getName(branches().get(0)));
    }

    /**
     * A command that changes every branch leaves them all loaded: the history keeps what its commands changed, up to
     * its limit, so nothing can be evicted and the refresher is not told. Views need no refresh: nothing left.
     */
    @Test
    void aCommandThatChangesEveryBranchKeepsThemForItsUndo() {
        manager.addLifecycleListener(new EvictionRefresher(scheduled::add, () -> { }));
        execute(new RecordingCommand(domain, "rename every branch") {
            @Override
            protected void doExecute() {
                branches().forEach(branch -> mm.setName(branch, mm.getName(branch) + "*"));
            }
        });

        assertEquals(LibraryFixture.BRANCHES + 1, loaded(), "every branch, held for undo, and the root");
        assertTrue(scheduled.isEmpty(), "nothing was evicted, so no refresh");
    }

    @Test
    void aRefreshThatReadsTheWholeModelDoesNotScheduleAnother() {
        List<List<String>> shown = new ArrayList<>();
        manager.addLifecycleListener(new EvictionRefresher(scheduled::add, () -> shown.add(readEveryBranch())));
        readEveryBranch();

        scheduled.remove(0).run();

        assertEquals(List.of("Branch 0", "Branch 1", "Branch 2", "Branch 3", "Branch 4", "Branch 5"), shown.get(0));
        assertTrue(scheduled.isEmpty(), "the refresh's own evictions schedule no other refresh");
        assertTrue(loaded() <= 3, "and the budget held while it read: " + loaded());
        mm.getName(branches().get(0));
        mm.getName(branches().get(1));
        assertEquals(1, scheduled.size(), "an eviction after it schedules the next");
    }

    @Test
    void aRefreshCanReadInAReadTransaction() throws InterruptedException {
        List<List<String>> shown = new ArrayList<>();
        manager.addLifecycleListener(new EvictionRefresher(scheduled::add, () -> {
            try {
                shown.add(TransactionalRefresherTest.this.<List<String>>exclusive(this::readEveryBranch));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        readEveryBranch();

        scheduled.remove(0).run();

        assertEquals(6, shown.get(0).size(), "every branch read, in a read transaction");
        assertTrue(scheduled.isEmpty(), "and no refresh scheduled by it");
    }

    @SuppressWarnings("unchecked")
    private <T> T exclusive(java.util.function.Supplier<T> read) throws InterruptedException {
        Object[] result = new Object[1];
        domain.runExclusive(() -> result[0] = read.get());
        return (T) result[0];
    }

    private void execute(RecordingCommand command) {
        try {
            ((TransactionalCommandStack) domain.getCommandStack()).execute(command, OPTIONS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (org.eclipse.emf.transaction.RollbackException e) {
            throw new AssertionError(e.getStatus().getMessage(), e);
        }
    }
}
