# Adapting a generated editor by hand

For **developers** whose EMF editor was generated with EMF's own templates and has since been changed by hand, so
that regenerating it with [Tessera's editor templates](emf-edit-guide.md#the-editor-emf-generates) would lose work.
This page makes the same changes by hand. It ends with the editor the templates would make: it opens a `.tessera`
store descriptor through Tessera, and any other input as before.

The changes are the complete difference between the sample's editor generated with EMF's templates and with
Tessera's (`samples/project-tracker-editor`, EMF 2.43.0). Apart from layout, only two files differ: the editor class
and the plug-in's manifest. The code below is that sample's, where the model's prefix is `Tracker`: write your own
prefix and package for `Tracker` and `TrackerPackage`. The sample's editor is built with Tycho and tested in a
workbench in CI, under an eviction budget of three partitions.

Mark every method you change or add `@generated NOT`, so that regenerating the editor keeps it. Unchanged methods can
stay `@generated`.

## Before you start

- **The target platform** needs Tessera's bundle, `com.humanfactor.emf.partitioning`, 2.5.0 or later, beside EMF's.
  It is an OSGi bundle: EMF.Edit and JFace are optional imports, so it resolves without them, but the editor uses
  both.
- **The metamodel** marks the containments that make partitions as fragmenting: the annotation
  `http://humanfactor.com/emf/partitioning`, detail `fragments` = `true`.
- **A store to open.** `TesseraEditorSupport.create(descriptorFile, storeName, model, budget, packages...)` stores a
  model and writes its descriptor; see [All of it, for an editor](emf-edit-guide.md#all-of-it-for-an-editor).

## 1. The plug-in

In `META-INF/MANIFEST.MF`, require Tessera's bundle:

```text
Require-Bundle: ...,
 org.eclipse.ui.ide;visibility:=reexport,
 com.humanfactor.emf.partitioning
```

In `plugin.xml`, register the editor for descriptors too, by adding `tessera` to its `extensions`:

```xml
<editor ... extensions="tracker,tessera" ...>
```

In the genmodel, the same is `fileExtensions="tracker,tessera"` on the package, so that a regenerated `plugin.xml`
keeps it.

## 2. Two fields

Beside `editingDomain`:

```java
/**
 * Tessera's support, when the input is a store descriptor (<code>.tessera</code>); <code>null</code> for a model in
 * one file.
 * @generated NOT
 */
protected com.humanfactor.emf.partitioning.edit.TesseraEditorSupport tesseraSupport;

/**
 * The listener on the command stack, kept so that a store's command stack gets it too.
 * @generated NOT
 */
protected CommandStackListener commandStackListener;
```

In `initializeEditingDomain`, keep the listener it adds to the command stack, so that the store's command stack can
have it too:

```java
commandStack.addCommandStackListener
    (commandStackListener = new CommandStackListener() {
```

## 3. Opening a store: `createModel`

At the start of `createModel`, open a descriptor through Tessera:

```java
public void createModel() {
    if (getEditorInput().getName().endsWith("." + com.humanfactor.emf.partitioning.edit.StoreDescriptor.EXTENSION)) {
        createTesseraModel();
        return;
    }
    URI resourceURI = EditUIUtil.getURI(getEditorInput(), editingDomain.getResourceSet().getURIConverter());
    ...
```

Then add `createTesseraModel`. It opens the store, replaces the editing domain with the support's (commands act on
live objects; undo works after an eviction, within a limit), shows a command that failed in a dialog and dropped undo
history on the status line, and refreshes the current viewer and the property sheets after evictions:

```java
protected void createTesseraModel() {
    URI uri = EditUIUtil.getURI(getEditorInput(), editingDomain.getResourceSet().getURIConverter());
    URI local = org.eclipse.emf.common.CommonPlugin.asLocalURI(uri);
    tesseraSupport = com.humanfactor.emf.partitioning.edit.TesseraEditorSupport.open(java.nio.file.Paths.get(local.toFileString()), TrackerPackage.eINSTANCE);
    editingDomain = tesseraSupport.editingDomain
        (adapterFactory,
         exception -> getSite().getShell().getDisplay().asyncExec
             (() -> org.eclipse.jface.dialogs.MessageDialog.openError(getSite().getShell(), "Edit not made", String.valueOf(exception.getMessage()))),
         dropped -> getSite().getShell().getDisplay().asyncExec
             (() -> getActionBars().getStatusLineManager().setMessage(dropped + " of the oldest edits can no longer be undone")));
    editingDomain.getCommandStack().addCommandStackListener(commandStackListener);
    tesseraSupport.addRefresher
        (getSite().getShell().getDisplay()::asyncExec,
         () -> {
             if (currentViewer != null && currentViewer.getControl() != null && !currentViewer.getControl().isDisposed()) {
                 currentViewer.refresh();
             }
             for (PropertySheetPage propertySheetPage : propertySheetPages) {
                 if (propertySheetPage.getControl() != null && !propertySheetPage.getControl().isDisposed()) {
                     propertySheetPage.refresh();
                 }
             }
         });
}
```

Add `import com.example.tracker.TrackerPackage;`, or your package's equivalent, if the editor does not import it.

## 4. What the viewers show

Add three methods. A store's viewers show the model's root resource, not the resource set, whose other resources
are Tessera's partitions. Their content provider ignores `RESOLVE` notifications: without that, a tree showing more
partitions than the budget holds reloads and evicts them for ever, as the
[EMF.Edit guide](emf-edit-guide.md#showing-a-containment-across-partitions-loads-it) explains.

```java
protected Object viewerInput() {
    return tesseraSupport != null ? tesseraSupport.root().eResource() : editingDomain.getResourceSet();
}

protected Object initialSelection() {
    return tesseraSupport != null ? tesseraSupport.root() : editingDomain.getResourceSet().getResources().get(0);
}

protected AdapterFactoryContentProvider createContentProvider() {
    if (tesseraSupport == null) {
        return new AdapterFactoryContentProvider(adapterFactory);
    }
    return
        new AdapterFactoryContentProvider(adapterFactory) {
            @Override
            public void notifyChanged(Notification notification) {
                if (notification.getEventType() != Notification.RESOLVE) {
                    super.notifyChanged(notification);
                }
            }
        };
}
```

Then use them in `createPages` and in `getContentOutlinePage`:

| Where | EMF's editor | Change it to |
|---|---|---|
| Every viewer's content provider: the selection, list, tree, table and tree-with-columns viewers, and the outline | `setContentProvider(new AdapterFactoryContentProvider(adapterFactory))` | `setContentProvider(createContentProvider())` |
| The selection viewer's input and first selection | `setInput(editingDomain.getResourceSet())`, `setSelection(new StructuredSelection(editingDomain.getResourceSet().getResources().get(0)), true)` | `setInput(viewerInput())`, `setSelection(new StructuredSelection(initialSelection()), true)` |
| The outline's input and first selection | the same two calls | the same two changes |

In the outline, before its `setInput`, give it the comparer that the other viewers get in the next step:

```java
if (tesseraSupport != null) {
    contentOutlineViewer.setComparer(new com.humanfactor.emf.partitioning.jface.ObjectIdComparer());
}
contentOutlineViewer.setInput(viewerInput());
```

## 5. Comparing elements and reporting what is shown

Add two methods. After an eviction a viewer holds dead copies, so each viewer compares elements by object ID; and
the partitions of what the selection viewer shows, its expanded elements and its selection, are reported to the
eviction advisor, which then keeps them loaded while it can:

```java
protected void configureForTessera() {
    if (tesseraSupport == null) {
        return;
    }
    for (StructuredViewer viewer : new StructuredViewer[] { selectionViewer, parentViewer, listViewer, treeViewer, tableViewer, treeViewerWithColumns }) {
        if (viewer != null) {
            viewer.setComparer(new com.humanfactor.emf.partitioning.jface.ObjectIdComparer());
            viewer.setInput(viewer.getInput());
        }
    }
    if (selectionViewer != null) {
        selectionViewer.addSelectionChangedListener(event -> showPartitions());
        selectionViewer.addTreeListener
            (new org.eclipse.jface.viewers.ITreeViewerListener() {
                 @Override
                 public void treeExpanded(org.eclipse.jface.viewers.TreeExpansionEvent event) {
                     getSite().getShell().getDisplay().asyncExec(() -> showPartitions());
                 }

                 @Override
                 public void treeCollapsed(org.eclipse.jface.viewers.TreeExpansionEvent event) {
                     getSite().getShell().getDisplay().asyncExec(() -> showPartitions());
                 }
             });
    }
}

protected void showPartitions() {
    if (tesseraSupport != null && selectionViewer != null && !selectionViewer.getControl().isDisposed()) {
        java.util.List<Object> shown = new java.util.ArrayList<Object>(java.util.Arrays.asList(selectionViewer.getExpandedElements()));
        shown.addAll(((IStructuredSelection)selectionViewer.getSelection()).toList());
        tesseraSupport.shownPartitions().show(shown);
    }
}
```

Call `configureForTessera()` in `createPages`, after the pages are made and before the code that hides the tabs of a
single page:

```java
configureForTessera();

// Ensures that this editor will only display the page's tab
// area if there are more than one page
```

## 6. The workspace's resource change listener

Tessera's own save writes files in the workspace. In the listener's `visit`, skip them, so that the editor does not
take them for changes made elsewhere:

```java
public boolean visit(IResourceDelta delta) {
    if (tesseraSupport != null && delta.getResource().getLocation() != null
        && tesseraSupport.isStoreFile(delta.getResource().getLocation().toFile().toPath())) {
        return false; // written by Tessera's own save
    }
    ...
```

## 7. Saving: `doSave`

At the start of `doSave`, save a store through Tessera, which saves every changed partition and tells the command
stack:

```java
public void doSave(IProgressMonitor progressMonitor) {
    if (tesseraSupport != null) {
        try {
            tesseraSupport.save();
        }
        catch (RuntimeException exception) {
            org.eclipse.jface.dialogs.MessageDialog.openError(getSite().getShell(), "Save failed", String.valueOf(exception.getMessage()));
        }
        firePropertyChange(IEditorPart.PROP_DIRTY);
        return;
    }
    ...
```

## 8. Closing: `dispose`

Close the support, which releases the model, near the start of `dispose`:

```java
public void dispose() {
    updateProblemIndication = false;

    if (tesseraSupport != null) {
        tesseraSupport.close();
    }
    ...
```

## Checking it

Open a store with a small budget, two or three partitions, and do what users do: select, browse the other
partitions, edit the selection, undo after browsing, save, and reopen. The sample's
`tracker.editor.tests` does this in a workbench, through the editor's API on the UI thread. The
[eviction test kit](eviction-test-kit.md) runs the same kind of script without a workbench, against the editing
domain and the model, with and without Tessera.

If an edit seems to be lost, look for a step missed above: most often a content provider still made with
`new AdapterFactoryContentProvider`, or a viewer without the comparer.
