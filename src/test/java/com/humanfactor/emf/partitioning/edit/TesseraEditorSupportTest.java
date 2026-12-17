// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.edit.command.SetCommand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What an EMF.Edit editor does with its model, through the support, headless. */
class TesseraEditorSupportTest {

    @TempDir
    Path dir;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private final List<Exception> errors = new ArrayList<>();
    private Path descriptor;

    @BeforeEach
    void annotate() {
        mm.annotateFragmenting(mm.branches); // the strategy comes from the package's annotations
        descriptor = dir.resolve("library.tessera");
    }

    private TesseraEditorSupport create(int budget) {
        // snippet:start create
        return TesseraEditorSupport.create(descriptor, "library-store", LibraryFixture.model(mm), budget, mm.pkg);
        // snippet:end create
    }

    private EObject branch(TesseraEditorSupport support, int b) {
        return mm.many(support.root(), mm.branches).get(b);
    }

    private TesseraEditingDomain domain(TesseraEditorSupport support) {
        return support.editingDomain(LibraryFixture.adapterFactory(), errors::add, dropped -> { });
    }

    private void rename(TesseraEditingDomain domain, EObject object, String name) {
        domain.getCommandStack().execute(SetCommand.create(domain, object,
                object.eClass().getEStructuralFeature("name"), name));
    }

    @Test
    void createWritesADescriptorAndAStorePartitionedAlongTheAnnotations() {
        try (TesseraEditorSupport created = create(0)) {
            assertTrue(Files.exists(descriptor));
            StoreDescriptor written = StoreDescriptor.read(descriptor);
            assertEquals("library-store", written.store());
            assertEquals(0, written.budget());
            assertEquals(LibraryFixture.BRANCHES, mm.many(created.root(), mm.branches).size());
            assertTrue(created.manager().partitionOf(branch(created, 0)) != created.manager().partitionOf(
                    created.root()), "each branch in a partition of its own");
        }
        try (TesseraEditorSupport support = TesseraEditorSupport.open(descriptor, mm.pkg)) {
            assertEquals("Branch 3", mm.getName(branch(support, 3)));
            assertNull(support.eviction(), "no budget: no eviction");
        }
    }

    @Test
    void anEditIsSavedThroughTessera() {
        create(0).close();
        // snippet:start open-edit-save
        try (TesseraEditorSupport support = TesseraEditorSupport.open(descriptor, mm.pkg)) {
            TesseraEditingDomain domain = support.editingDomain(LibraryFixture.adapterFactory(),
                    errors::add, dropped -> { }); // show failures; tell the user when old edits drop off
            EObject branch = mm.many(support.root(), mm.branches).get(2);
            domain.getCommandStack().execute(SetCommand.create(domain, branch,
                    branch.eClass().getEStructuralFeature("name"), "Renamed"));
            support.save();
        }
        // snippet:end open-edit-save
        try (TesseraEditorSupport reopened = TesseraEditorSupport.open(descriptor, mm.pkg)) {
            assertEquals("Renamed", mm.getName(branch(reopened, 2)));
        }
        assertTrue(errors.isEmpty(), errors.toString());
    }

    @Test
    void theCommandStackIsToldOfTheSave() {
        try (TesseraEditorSupport support = create(0)) {
            TesseraEditingDomain domain = domain(support);
            HoldingCommandStack stack = (HoldingCommandStack) domain.getCommandStack();
            rename(domain, branch(support, 1), "Changed");
            assertTrue(stack.isSaveNeeded());
            support.save();
            assertFalse(stack.isSaveNeeded());
        }
    }

    @Test
    void underTheDescriptorsBudgetTheAdvisorAndUndoWork() {
        create(2).close();
        try (TesseraEditorSupport support = TesseraEditorSupport.open(descriptor, mm.pkg)) {
            assertNotNull(support.eviction());
            TesseraEditingDomain domain = domain(support);
            List<Runnable> refreshes = new ArrayList<>();
            support.addRefresher(refreshes::add, () -> { });
            EObject renamed = branch(support, 0);
            rename(domain, renamed, "Renamed");
            support.save();
            for (int b = 1; b < LibraryFixture.BRANCHES; b++) {
                mm.getName(branch(support, b)); // browsing elsewhere
            }
            assertFalse(refreshes.isEmpty(), "the views were to be refreshed after evictions");
            domain.getCommandStack().undo();
            support.save();
        }
        try (TesseraEditorSupport reopened = TesseraEditorSupport.open(descriptor, mm.pkg)) {
            assertEquals("Branch 0", mm.getName(branch(reopened, 0)), "the undo reached the store");
        }
        assertTrue(errors.isEmpty(), errors.toString());
    }

    @Test
    void theStoresOwnFilesAreRecognised() throws IOException {
        try (TesseraEditorSupport support = create(0)) {
            assertTrue(support.isStoreFile(descriptor));
            try (var files = Files.walk(dir.resolve("library-store"))) {
                assertTrue(files.filter(Files::isRegularFile).allMatch(support::isStoreFile));
            }
            assertFalse(support.isStoreFile(dir.resolve("notes.txt")));
            assertFalse(support.isStoreFile(dir.resolve("library-store-backup").resolve("x.xmi")));
        }
    }

    @Test
    void validationCoversTheWholeModel() {
        try (TesseraEditorSupport support = create(2)) {
            Diagnostic diagnostic = support.validate();
            assertEquals(Diagnostic.OK, diagnostic.getSeverity(), diagnostic.toString());
        }
    }

    @Test
    void closeReleasesTheModel() {
        TesseraEditorSupport support = create(0);
        domain(support);
        support.close();
        assertTrue(support.manager().partitionById(support.descriptor().rootId()) == null
                || !support.manager().partitionById(support.descriptor().rootId()).isLoaded(),
                "the model's partitions were released");
    }

    @Test
    void theDescriptorRoundTripsAndResolvesItsStoreRelativeToItself() {
        StoreDescriptor written = new StoreDescriptor("../stores/one", "_root", 8, 4);
        Path file = dir.resolve("sub").resolve("a.tessera");
        file.getParent().toFile().mkdirs();
        written.write(file);
        assertEquals(written, StoreDescriptor.read(file));
        assertEquals(dir.resolve("stores").resolve("one").toAbsolutePath(), written.storeDirectory(file));
    }

    @Test
    void aFileWithoutStoreAndRootIsNotADescriptor() throws IOException {
        Path file = dir.resolve("bad.tessera");
        Files.writeString(file, "budget=4\n");
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> StoreDescriptor.read(file));
        assertTrue(refused.getMessage().contains("store= and root="));
    }
}
