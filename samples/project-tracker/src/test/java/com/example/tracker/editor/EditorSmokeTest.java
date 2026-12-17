// SPDX-License-Identifier: EPL-2.0

package com.example.tracker.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.example.tracker.Portfolio;
import com.example.tracker.Project;
import com.example.tracker.Task;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.eclipse.jface.viewers.AbstractTreeViewer;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A smoke test of the demo editor, through its widgets: select a task, browse the other projects until Tessera
 * evicts, rename the task in the editor, save, and find the new title in the store. Needs a display; on Linux, run it
 * under a virtual one ({@code xvfb-run mvn test}). Without one it is skipped.
 */
class EditorSmokeTest {

    private static final int PROJECTS = 6;

    @TempDir
    Path dir;

    private Display display;
    private Shell shell;
    private TrackerEditor editor;

    @BeforeEach
    void displayAvailable() {
        boolean linux = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("linux");
        assumeTrue(!linux || System.getenv("DISPLAY") != null || System.getenv("WAYLAND_DISPLAY") != null,
                "no display: run under xvfb-run");
        display = Display.getDefault();
    }

    @AfterEach
    void close() {
        if (shell != null && !shell.isDisposed()) {
            shell.dispose();
        }
        drain();
    }

    @Test
    void theAdvisorKeepsTheSelectionLoadedAndTheRenameIsStored() {
        open(4); // the root and three projects: room for the selection's project beside the browsing
        Task task = task(0, 1);
        String partition = editor.manager().partitionOf(task).id();
        select(task);
        int before = editor.evicted().size(); // opening the tree loaded, and evicted, every project
        browseOtherProjects();

        List<String> whileBrowsing = editor.evicted().subList(before, editor.evicted().size());
        assertFalse(whileBrowsing.isEmpty(), "browsing evicted partitions");
        assertFalse(whileBrowsing.contains(partition), "the advisor kept the selection's project loaded");
        rename("Write the spec");
        assertEquals("Renamed", status());
        save();
        assertEquals("Write the spec", storedTitle(0, 1));
    }

    @Test
    void withoutHeadroomTheSelectionIsADeadCopyAndCurrentStillRenamesIt() {
        open(2); // the root and one project: the advice yields
        Task task = task(0, 1);
        String partition = editor.manager().partitionOf(task).id();
        select(task);
        int before = editor.evicted().size();
        browseOtherProjects();

        assertTrue(editor.evicted().subList(before, editor.evicted().size()).contains(partition),
                "the selection's project was evicted");
        assertTrue(task.eIsProxy(), "the editor's selection is a dead copy");
        rename("Review the plan");
        assertEquals("Renamed", status(), "renamed through current, not lost");
        assertTrue(editor.commandStack().canUndo());
        save();
        assertEquals("Review the plan", storedTitle(0, 1));
    }

    @Test
    void undoAndRedoThroughTheButtons() {
        open(3);
        select(task(1, 2));
        rename("Changed");
        click(TrackerEditor.UNDO);
        click(TrackerEditor.SAVE);
        assertEquals("P1-T2", storedTitle(1, 2));
        click(TrackerEditor.REDO);
        click(TrackerEditor.SAVE);
        assertEquals("Changed", storedTitle(1, 2));
    }

    private void open(int budget) {
        TrackerStore.create(dir, PROJECTS, 3);
        shell = new Shell(display);
        shell.setLayout(new GridLayout(1, false));
        editor = new TrackerEditor(shell, dir, budget);
        shell.setSize(900, 600);
        shell.open();
        editor.tree().expandToLevel(2); // the root and its projects, as a user opening the editor sees them
        drain();
    }

    private Portfolio root() {
        return (Portfolio) editor.manager().attachModel(TrackerStore.rootId(dir)).root();
    }

    private Task task(int project, int task) {
        return root().getProjects().get(project).getTasks().get(task);
    }

    private void select(Task task) {
        editor.tree().setSelection(new StructuredSelection(task), true);
        drain();
    }

    /** Expand each other project in turn, and collapse it again, as a user browsing the tree. */
    private void browseOtherProjects() {
        TreeViewer tree = editor.tree();
        for (int p = 1; p < PROJECTS; p++) {
            Project project = root().getProjects().get(p);
            tree.expandToLevel(project, 1);
            drain();
            tree.collapseToLevel(project, AbstractTreeViewer.ALL_LEVELS);
            drain();
        }
    }

    private void rename(String title) {
        ((Text) find(shell, TrackerEditor.NAME)).setText(title);
        click(TrackerEditor.RENAME);
    }

    private void save() {
        click(TrackerEditor.SAVE);
        assertEquals("Saved", status());
    }

    private void click(String id) {
        Button button = (Button) find(shell, id);
        button.notifyListeners(SWT.Selection, new Event());
        drain();
    }

    private String status() {
        return ((Label) find(shell, TrackerEditor.STATUS)).getText();
    }

    private String storedTitle(int project, int task) {
        DefaultPartitionManager fresh = TrackerStore.manager(dir);
        Portfolio stored = (Portfolio) fresh.attachModel(TrackerStore.rootId(dir)).root();
        return stored.getProjects().get(project).getTasks().get(task).getTitle();
    }

    private void drain() {
        while (display != null && !display.isDisposed() && display.readAndDispatch()) {
            // run what the editor scheduled: its reactions to evictions
        }
    }

    private static Control find(Composite parent, String id) {
        for (Control child : parent.getChildren()) {
            if (id.equals(child.getData("id"))) {
                return child;
            }
            if (child instanceof Composite composite) {
                Control found = find(composite, id);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
