// SPDX-License-Identifier: EPL-2.0
package com.example.tracker.presentation.tests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.core.filesystem.EFS;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.emf.common.command.CommandStack;
import org.eclipse.emf.edit.command.SetCommand;
import org.eclipse.emf.edit.domain.EditingDomain;
import org.eclipse.jface.viewers.StructuredViewer;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.ide.IDE;
import org.junit.Test;

import com.example.tracker.Portfolio;
import com.example.tracker.Project;
import com.example.tracker.Task;
import com.example.tracker.TrackerFactory;
import com.example.tracker.TrackerPackage;
import com.example.tracker.presentation.TrackerEditor;
import com.humanfactor.emf.partitioning.edit.TesseraEditorSupport;
import com.humanfactor.emf.partitioning.jface.ObjectIdComparer;

/**
 * The generated editor, made with Tessera's templates, on a store: it opens a {@code .tessera} descriptor, edits
 * through Tessera's editing domain, saves through Tessera, and undoes an edit after browsing has evicted the edited
 * partition. Runs in a workbench (Tycho's UI harness), on the UI thread.
 */
public class TrackerEditorTest {

    private static final int PROJECTS = 8;

    @Test
    public void opensEditsUndoesAndSavesAStore() throws Exception {
        Path dir = Files.createTempDirectory("tracker-editor");
        Path descriptor = dir.resolve("portfolio.tessera");
        // A budget of 3 partitions: the root and two projects, so browsing every project evicts.
        TesseraEditorSupport.create(descriptor, "store", portfolio(), 3, TrackerPackage.eINSTANCE).close();

        IWorkbenchPage page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
        IEditorPart part = IDE.openEditorOnFileStore(page, EFS.getLocalFileSystem().getStore(descriptor.toUri()));
        assertTrue("the .tessera input opens in the generated editor", part instanceof TrackerEditor);
        TrackerEditor editor = (TrackerEditor) part;
        settle();

        StructuredViewer viewer = (StructuredViewer) editor.getViewer();
        assertTrue("the viewers compare by object ID", viewer.getComparer() instanceof ObjectIdComparer);
        EditingDomain domain = editor.getEditingDomain();
        CommandStack stack = domain.getCommandStack();
        Portfolio root = (Portfolio) ((org.eclipse.emf.ecore.resource.Resource) viewer.getInput()).getContents()
            .get(0);
        assertEquals("All", root.getName());

        // An edit, saved.
        stack.execute(SetCommand.create(domain, root.getProjects().get(0), TrackerPackage.Literals.PROJECT__NAME,
            "Renamed"));
        settle();
        assertTrue(editor.isDirty());
        editor.doSave(new NullProgressMonitor());
        settle();
        assertFalse("saved", editor.isDirty());

        // A second edit, then browsing evicts its partition, then undo: the undo reaches the live project.
        stack.execute(SetCommand.create(domain, root.getProjects().get(1), TrackerPackage.Literals.PROJECT__NAME,
            "Edited"));
        int tasks = 0;
        for (Project project : root.getProjects()) {
            tasks += project.getTasks().size();
        }
        assertEquals(PROJECTS * 3, tasks);
        settle();
        assertTrue(stack.canUndo());
        stack.undo();
        settle();
        editor.doSave(new NullProgressMonitor());
        settle();
        page.closeEditor(editor, false);
        settle();

        try (TesseraEditorSupport reopened = TesseraEditorSupport.open(descriptor, TrackerPackage.eINSTANCE)) {
            Portfolio stored = (Portfolio) reopened.root();
            assertNotNull(stored);
            assertEquals("the saved edit is in the store", "Renamed", stored.getProjects().get(0).getName());
            assertEquals("the undone edit is not", "P1", stored.getProjects().get(1).getName());
            assertEquals(PROJECTS, stored.getProjects().size());
        }
    }

    private static Portfolio portfolio() {
        TrackerFactory factory = TrackerFactory.eINSTANCE;
        Portfolio portfolio = factory.createPortfolio();
        portfolio.setName("All");
        for (int i = 0; i < PROJECTS; i++) {
            Project project = factory.createProject();
            project.setName("P" + i);
            for (int t = 0; t < 3; t++) {
                Task task = factory.createTask();
                task.setTitle("T" + i + "." + t);
                project.getTasks().add(task);
            }
            portfolio.getProjects().add(project);
        }
        return portfolio;
    }

    /** Runs the UI events the editor queued (refreshes after evictions, selection updates). */
    private static void settle() {
        Display display = Display.getCurrent();
        while (display.readAndDispatch()) {
            // keep going
        }
    }
}
