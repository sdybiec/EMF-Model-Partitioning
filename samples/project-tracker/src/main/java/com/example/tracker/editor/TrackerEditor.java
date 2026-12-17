// SPDX-License-Identifier: EPL-2.0

package com.example.tracker.editor;

import com.example.tracker.Portfolio;
import com.example.tracker.Project;
import com.example.tracker.Task;
import com.example.tracker.TrackerPackage;
import com.example.tracker.provider.TrackerItemProviderAdapterFactory;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.PartitionLifecycleListener;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.eclipse.emf.common.command.BasicCommandStack;
import org.eclipse.emf.common.command.Command;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.edit.command.SetCommand;
import org.eclipse.emf.edit.domain.AdapterFactoryEditingDomain;
import org.eclipse.emf.edit.provider.ComposedAdapterFactory;
import org.eclipse.emf.edit.provider.IItemPropertyDescriptor;
import org.eclipse.emf.edit.provider.IItemPropertySource;
import org.eclipse.emf.edit.provider.ReflectiveItemProviderAdapterFactory;
import org.eclipse.emf.edit.provider.resource.ResourceItemProviderAdapterFactory;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.jface.viewers.IElementComparer;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.ITreeViewerListener;
import org.eclipse.jface.viewers.TreeExpansionEvent;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;

/**
 * A small editor for the tracker model, on SWT and JFace, built on the item providers generated from the genmodel
 * and on Tessera with an eviction budget. It shows the model as a tree, the selection's properties, and lets the user
 * rename the selection, undo, redo and save.
 *
 * <p>What it does for Tessera's eviction is what the adoption guide ({@code docs/emf-edit-guide.md}) says an EMF.Edit
 * application does:
 *
 * <ul>
 *   <li>an <b>eviction advisor</b> reports the partitions of what the editor shows as in use: the selection and the
 *       expanded projects;
 *   <li>before it builds a command, it takes the <b>live object</b> for the selection with {@code current};
 *   <li>a <b>lifecycle listener</b> is told when partitions leave, and re-reads the properties if the selection's left;
 *   <li>the command stack's <b>{@code handleError}</b> shows a command that failed, where {@code BasicCommandStack}
 *       would only log it;
 *   <li>it saves with <b>{@code manager.save()}</b>, then tells the command stack the save is done.
 * </ul>
 */
public final class TrackerEditor {

    /** The widget IDs, as {@code getData("id")}, that a test drives the editor by. */
    public static final String TREE = "tree", PROPERTIES = "properties", NAME = "name", RENAME = "rename",
            UNDO = "undo", REDO = "redo", SAVE = "save", STATUS = "status", MEMORY = "memory";

    private final DefaultPartitionManager manager;
    private final DefaultEvictionManager eviction;
    private final BasicCommandStack commandStack;
    private final AdapterFactoryEditingDomain domain;
    private final ComposedAdapterFactory adapterFactory;
    private final Portfolio root;
    private final Display display;
    private final TreeViewer tree;
    private final Table properties;
    private final Text name;
    private final Label status;
    private final Label memory;
    private final List<String> evictedNames = new ArrayList<>();

    /** The selection, as the tree gave it: perhaps a dead copy since. */
    private EObject selection;
    /** The IDs of the partitions of what the editor shows, which the advisor reports as in use. */
    private volatile Set<String> shown = Set.of();

    /** An editor in {@code parent} over the store in {@code dir}, keeping at most {@code budget} partitions loaded. */
    public TrackerEditor(Composite parent, Path dir, int budget) {
        display = parent.getDisplay();
        manager = TrackerStore.manager(dir);
        eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(budget);
        // Adaptation 1: keep what the editor shows loaded, while the budget leaves room for it.
        eviction.setAdvisor(partition -> shown.contains(partition.id()));
        manager.installEviction(eviction);
        // Adaptation 3: told when partitions leave. Runs inside Tessera's pass, so only reads and schedules.
        manager.addLifecycleListener(new PartitionLifecycleListener() {
            @Override
            public void evicted(List<Partition> partitions) {
                List<String> names = partitions.stream().map(Partition::id).collect(Collectors.toList());
                display.asyncExec(() -> afterEviction(names));
            }
        });
        root = (Portfolio) manager.attachModel(TrackerStore.rootId(dir)).root();

        adapterFactory = new ComposedAdapterFactory(ComposedAdapterFactory.Descriptor.Registry.INSTANCE);
        adapterFactory.addAdapterFactory(new ResourceItemProviderAdapterFactory());
        adapterFactory.addAdapterFactory(new TrackerItemProviderAdapterFactory());
        adapterFactory.addAdapterFactory(new ReflectiveItemProviderAdapterFactory());
        // Adaptation 4: a command that fails is shown, not only logged.
        commandStack = new BasicCommandStack() {
            @Override
            protected void handleError(Exception exception) {
                setStatus("Not applied: " + exception.getMessage());
            }
        };
        domain = new AdapterFactoryEditingDomain(adapterFactory, commandStack, manager.resourceSet());

        Composite body = new Composite(parent, SWT.NONE);
        body.setLayout(new GridLayout(2, true));
        body.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

        ItemProviders providers = new ItemProviders(adapterFactory, this::live);
        tree = new TreeViewer(body, SWT.BORDER | SWT.SINGLE);
        tree.getTree().setData("id", TREE);
        tree.getTree().setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        // Adaptation 6: the tree compares elements by the objects' IDs, not by Java identity. After an eviction it
        // holds dead copies, and the live object for the same task is another Java object: compared by identity, the
        // tree would not find it, and could neither select nor reveal it.
        tree.setComparer(new ByObjectId());
        tree.setContentProvider(providers.content());
        tree.setLabelProvider(providers.label());
        tree.setInput(new Object[] {root}); // the root, as the tree's one top element
        tree.addSelectionChangedListener(
                event -> select(((IStructuredSelection) event.getSelection()).getFirstElement()));
        tree.addTreeListener(new ITreeViewerListener() {
            @Override
            public void treeExpanded(TreeExpansionEvent event) {
                display.asyncExec(TrackerEditor.this::updateShown);
            }

            @Override
            public void treeCollapsed(TreeExpansionEvent event) {
                display.asyncExec(TrackerEditor.this::updateShown);
            }
        });

        Composite side = new Composite(body, SWT.NONE);
        side.setLayout(new GridLayout(4, false));
        side.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        properties = new Table(side, SWT.BORDER | SWT.FULL_SELECTION);
        properties.setData("id", PROPERTIES);
        properties.setHeaderVisible(true);
        properties.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true, 4, 1));
        new TableColumn(properties, SWT.NONE).setText("Property");
        new TableColumn(properties, SWT.NONE).setText("Value");
        name = new Text(side, SWT.BORDER);
        name.setData("id", NAME);
        name.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 4, 1));
        button(side, "Rename", RENAME, this::rename);
        button(side, "Undo", UNDO, () -> run(commandStack::undo));
        button(side, "Redo", REDO, () -> run(commandStack::redo));
        button(side, "Save", SAVE, this::save);
        status = new Label(parent, SWT.NONE);
        status.setData("id", STATUS);
        status.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        memory = new Label(parent, SWT.NONE);
        memory.setData("id", MEMORY);
        memory.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        for (TableColumn column : properties.getColumns()) {
            column.setWidth(160);
        }
    }

    /** Elements compared by the ID in their URI's fragment, so a dead copy and its live object are one element. */
    private static final class ByObjectId implements IElementComparer {
        @Override
        public boolean equals(Object a, Object b) {
            return a instanceof EObject x && b instanceof EObject y ? id(x).equals(id(y)) : Objects.equals(a, b);
        }

        @Override
        public int hashCode(Object element) {
            return element instanceof EObject object ? id(object).hashCode() : Objects.hashCode(element);
        }

        private static String id(EObject object) {
            String fragment = EcoreUtil.getURI(object).fragment();
            return fragment == null ? "" : fragment;
        }
    }

    /** The manager, for a test to check what is loaded. */
    public DefaultPartitionManager manager() {
        return manager;
    }

    /** The editor's command stack. */
    public BasicCommandStack commandStack() {
        return commandStack;
    }

    /** The tree viewer. */
    public TreeViewer tree() {
        return tree;
    }

    /** The IDs of the partitions the editor reports in use. */
    public Set<String> shown() {
        return shown;
    }

    /** The IDs of the partitions the editor was told left, in order. */
    public List<String> evicted() {
        return List.copyOf(evictedNames);
    }

    private Object live(Object element) {
        return element instanceof EObject object ? manager.current(object) : element;
    }

    private void select(Object element) {
        // The tree may hold a dead copy: take the live object the user asked to see, so its partition is reported
        // in use from now on.
        selection = element instanceof EObject object ? manager.current(object) : null;
        updateShown();
        showProperties();
    }

    /** The partitions of the selection and of each expanded element, for the advisor. Reads nothing new. */
    private void updateShown() {
        Set<String> ids = new HashSet<>();
        List<Object> elements = new ArrayList<>(List.of(tree.getExpandedElements()));
        if (selection != null) {
            elements.add(selection);
        }
        for (Object element : elements) {
            if (element instanceof EObject object && !object.eIsProxy()) {
                Partition partition = manager.partitionOf(object);
                if (partition != null) {
                    ids.add(partition.id());
                }
            }
        }
        shown = Set.copyOf(ids);
    }

    /** The selection's properties, read from the live object. */
    private void showProperties() {
        properties.removeAll();
        EObject object = selection == null ? null : manager.current(selection); // adaptation 2
        if (object == null) {
            name.setText("");
            return;
        }
        IItemPropertySource source = (IItemPropertySource) adapterFactory.adapt(object, IItemPropertySource.class);
        if (source != null) {
            for (IItemPropertyDescriptor descriptor : source.getPropertyDescriptors(object)) {
                TableItem item = new TableItem(properties, SWT.NONE);
                Object value = descriptor.getPropertyValue(object);
                item.setText(new String[] {descriptor.getDisplayName(object),
                        descriptor.getLabelProvider(object).getText(value)});
            }
        }
        EAttribute feature = nameFeature(object);
        Object value = feature == null ? null : object.eGet(feature);
        name.setText(value == null ? "" : value.toString());
    }

    private void afterEviction(List<String> partitionIds) {
        if (tree.getTree().isDisposed()) {
            return;
        }
        evictedNames.addAll(partitionIds);
        memory.setText(evictedNames.size() + " partition(s) unloaded so far, the latest " + partitionIds.size());
        if (selection != null && selection.eIsProxy()) {
            showProperties(); // the selection's partition left: read its properties again, from the live object
        }
    }

    private void rename() {
        EObject live = selection == null ? null : manager.current(selection); // adaptation 2
        if (live == null) {
            setStatus("Nothing selected, or the selection was deleted");
            return;
        }
        Command command = SetCommand.create(domain, live, nameFeature(live), name.getText());
        if (!command.canExecute()) {
            setStatus("Cannot rename " + live.eClass().getName());
            return;
        }
        setStatus("");
        commandStack.execute(command);
        if (status.getText().isEmpty()) {
            setStatus("Renamed");
        }
        tree.refresh(selection, true);
        showProperties();
    }

    private void save() {
        run(() -> {
            manager.save(); // adaptation 5: Tessera's save, not the editor's per-resource one
            commandStack.saveIsDone();
            setStatus("Saved");
        });
    }

    private void run(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            setStatus("Failed: " + e.getMessage());
        }
        showProperties();
    }

    private void setStatus(String text) {
        status.setText(text);
    }

    private static EAttribute nameFeature(EObject object) {
        if (object instanceof Task) {
            return TrackerPackage.Literals.TASK__TITLE;
        }
        if (object instanceof Project) {
            return TrackerPackage.Literals.PROJECT__NAME;
        }
        if (object instanceof Portfolio) {
            return TrackerPackage.Literals.PORTFOLIO__NAME;
        }
        return null;
    }

    private static void button(Composite parent, String text, String id, Runnable action) {
        Button button = new Button(parent, SWT.PUSH);
        button.setText(text);
        button.setData("id", id);
        button.addListener(SWT.Selection, event -> action.run());
    }

    /**
     * Opens the editor on the store in the first argument (default {@code target/tracker-demo}, created with 8 projects
     * of 20 tasks if missing), keeping at most the second argument's partitions loaded (default 3).
     */
    public static void main(String[] args) {
        Path dir = Paths.get(args.length > 0 ? args[0] : "target/tracker-demo");
        int budget = args.length > 1 ? Integer.parseInt(args[1]) : 3;
        if (!TrackerStore.exists(dir)) {
            TrackerStore.create(dir, 8, 20);
        }
        Display display = new Display();
        Shell shell = new Shell(display);
        shell.setText("Tracker (Tessera, budget " + budget + ")");
        shell.setLayout(new GridLayout(1, false));
        new TrackerEditor(shell, dir, budget);
        shell.setSize(900, 600);
        shell.open();
        while (!shell.isDisposed()) {
            if (!display.readAndDispatch()) {
                display.sleep();
            }
        }
        display.dispose();
    }
}
