// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.StaleObjectException;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.testkit.EvictionTestKit;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.eclipse.emf.common.command.Command;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.edit.command.SetCommand;
import org.eclipse.emf.edit.domain.AdapterFactoryEditingDomain;
import org.eclipse.emf.edit.provider.ComposedAdapterFactory;
import org.eclipse.emf.transaction.RollbackException;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalCommandStack;
import org.eclipse.emf.transaction.TransactionalEditingDomain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An EMF.Edit editor on a transactional editing domain, over a model Tessera partitions and evicts: the example in the
 * EMF.Edit guide's section on EMF Transaction. The library has six branches, a partition each.
 *
 * <p>Under EMF Transaction, Tessera's {@code TesseraEditingDomain} does not apply: the editing domain is EMF
 * Transaction's, created by {@link EmfTransactionModelAccessStrategy}, and its command stack is a
 * {@code HistoryCommandStack}, which keeps the partitions its undo history changed loaded. A command on a dead copy
 * is rolled back, with Tessera's {@link StaleObjectException} as the cause; the editor re-resolves its selection with
 * {@code current} before it builds a command, and reports a rollback. Compiled and run only under the
 * {@code emf-transaction} Maven profile.
 */
class TransactionalEditorExampleTest {

    /** EMF Validation is not on the build's class path; an Eclipse application has it and leaves this out. */
    private static final Map<String, Object> OPTIONS = Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE);

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;

    @BeforeEach
    void storeTheLibrary() {
        base = URI.createFileURI(tmp.resolve("store").toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("library.xmi"));
        monolith.getContents().add(LibraryFixture.model(mm));
        rootId = builder.partition(monolith).id();
        builder.save();
    }

    /** What the editor holds: the manager, its transactional editing domain, and what it shows. */
    private record Editor(DefaultPartitionManager manager, TransactionalEditingDomain domain, ShownPartitions shown,
            List<String> errors) {
    }

    private Editor open(int budget) {
        // snippet:start transactional-editor-open
        DefaultPartitionManager manager = LibraryManagers.branchFragmenting(base, mm,
                EmfTransactionModelAccessStrategy::over);
        TransactionalEditingDomain domain =
                ((EmfTransactionModelAccessStrategy) manager.accessStrategy()).editingDomain();
        ((ComposedAdapterFactory) ((AdapterFactoryEditingDomain) domain).getAdapterFactory())
                .addAdapterFactory(LibraryFixture.adapterFactory()); // the editor's item providers

        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(budget);
        ShownPartitions shown = new ShownPartitions(manager);
        eviction.setAdvisor(shown);
        manager.installEviction(eviction);
        // snippet:end transactional-editor-open
        return new Editor(manager, domain, shown, new ArrayList<>());
    }

    // snippet:start transactional-editor-execute
    /** Sets a feature of what the editor has selected, as its Properties view would. */
    static boolean set(Editor editor, EObject selected, String feature, Object value) {
        EObject live = editor.manager().current(selected); // the selection may be a dead copy
        if (live == null) {
            editor.errors().add("the selection was deleted");
            return false;
        }
        Command command = SetCommand.create(editor.domain(), live, live.eClass().getEStructuralFeature(feature),
                value);
        return execute(editor.domain(), command, editor.errors());
    }

    /** Runs a command in a write transaction; a rollback means the edit was not made, so the user is told. */
    static boolean execute(TransactionalEditingDomain domain, Command command, List<String> errors) {
        try {
            ((TransactionalCommandStack) domain.getCommandStack()).execute(command, OPTIONS);
            return true;
        } catch (RollbackException e) {
            errors.add(e.getStatus().getMessage());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
    // snippet:end transactional-editor-execute

    private EObject root(Editor editor) {
        return editor.manager().attachModel(rootId).root();
    }

    private void browseEveryBranch(EObject root) {
        mm.many(root, mm.branches).forEach(mm::getName);
    }

    private String storedName(int branch) {
        DefaultPartitionManager reader = LibraryManagers.branchFragmenting(base, mm);
        return mm.getName(mm.many(reader.attachModel(rootId).root(), mm.branches).get(branch));
    }

    @Test
    void aCommandOnADeadCopyIsRolledBack() {
        Editor editor = open(2);
        EObject selected = mm.many(root(editor), mm.branches).get(0);
        browseEveryBranch(root(editor));
        Command command = SetCommand.create(editor.domain(), selected, mm.branch.getEStructuralFeature("name"),
                "Renamed");
        assertTrue(command.canExecute(), "EMF.Edit cannot tell a dead copy");

        RollbackException rollback = assertThrows(RollbackException.class,
                () -> ((TransactionalCommandStack) editor.domain().getCommandStack()).execute(command, OPTIONS));

        assertTrue(rollback.getStatus().getMessage().contains("dead copy"), rollback.getStatus().getMessage());
        assertFalse(editor.domain().getCommandStack().canUndo(), "nothing to undo: the edit was not made");
        editor.manager().save();
        assertEquals("Branch 0", storedName(0), "and the stored model keeps the old name");
    }

    @Test
    void reResolvingTheSelectionKeepsTheEdit() {
        Editor editor = open(2);
        EObject selected = mm.many(root(editor), mm.branches).get(0);
        browseEveryBranch(root(editor));

        assertTrue(set(editor, selected, "name", "Renamed"), String.join("; ", editor.errors()));

        assertTrue(editor.domain().getCommandStack().canUndo());
        editor.manager().save();
        assertEquals("Renamed", storedName(0));
    }

    @Test
    void anUndoAfterTheEditedPartitionWasEvictedReachesTheStoredModel() {
        Editor editor = open(2);
        EObject root = root(editor);
        assertTrue(set(editor, mm.many(root, mm.branches).get(0), "name", "Renamed"));
        browseEveryBranch(root);

        // snippet:start transactional-editor-undo
        editor.domain().getCommandStack().undo(); // HistoryCommandStack kept the edited partition loaded
        editor.manager().save();
        // snippet:end transactional-editor-undo

        assertEquals("Branch 0", storedName(0));
    }

    @Test
    void theAdvisorKeepsWhatIsShownLoaded() {
        Editor editor = open(4);
        EObject root = root(editor);
        EObject selected = mm.many(root, mm.branches).get(0);
        editor.shown().show(List.of(selected));
        browseEveryBranch(root);

        assertTrue(selected.eResource() != null && !selected.eIsProxy(), "the selection is still live");
        assertTrue(set(editor, selected, "name", "Renamed"));
        editor.manager().save();
        assertEquals("Renamed", storedName(0));
    }

    @Test
    void theTestKitFindsNoDifferenceWithTheReResolvingEditor() {
        Path kitDir = tmp.resolve("kit");
        // snippet:start transactional-editor-kit
        EvictionTestKit.Report report = EvictionTestKit.builder()
                .model(() -> LibraryFixture.model(mm))
                .manager(store -> LibraryManagers.branchFragmenting(store, mm,
                        EmfTransactionModelAccessStrategy::over))
                .budgets(2, 8)
                .directory(kitDir)
                .run(session -> {
                    TransactionalEditingDomain domain = domain(session);
                    Editor editor = new Editor(session.manager(), domain, null, new ArrayList<>());
                    List<EObject> branches = mm.many(session.root(), mm.branches);
                    EObject selected = branches.get(0);
                    session.step("browse", () -> branches.forEach(mm::getName));
                    session.observe("rename", () -> session.partitioned()
                            ? set(editor, selected, "name", "Renamed")
                            : execute(domain, SetCommand.create(domain, selected,
                                    selected.eClass().getEStructuralFeature("name"), "Renamed"), editor.errors()));
                    session.step("browse again", () -> branches.forEach(mm::getName));
                    session.step("undo", () -> domain.getCommandStack().undo());
                    session.save();
                });
        // snippet:end transactional-editor-kit
        report.assertNoDifferences();
        assertEquals("true", report.results().get(2).observations().stream()
                .filter(e -> e.getKey().equals("rename")).findFirst().orElseThrow().getValue(),
                "under a budget of 2, the rename was made");
        assertEquals("Branch 0", report.results().get(2).stored().stream()
                .filter(line -> line.startsWith("/branches[0] ")).findFirst().orElseThrow()
                .replaceAll(".*name=", ""), "and undone, after its partition was evicted, in the stored model");
    }

    /**
     * The editing domain of a kit session: under Tessera, the one the access strategy made; in the one-resource cell,
     * EMF Transaction's own over the plain resource set.
     */
    private static TransactionalEditingDomain domain(EvictionTestKit.Session session) {
        TransactionalEditingDomain domain = session.partitioned()
                ? ((EmfTransactionModelAccessStrategy) session.manager().accessStrategy()).editingDomain()
                : TransactionalEditingDomain.Factory.INSTANCE.createEditingDomain(session.resourceSet());
        withItemProviders(domain);
        return domain;
    }

    private static void withItemProviders(TransactionalEditingDomain domain) {
        ((ComposedAdapterFactory) ((AdapterFactoryEditingDomain) domain).getAdapterFactory())
                .addAdapterFactory(LibraryFixture.adapterFactory());
    }
}
