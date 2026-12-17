// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.eclipse.emf.common.notify.AdapterFactory;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;

/**
 * What an editor built on EMF.Edit, the generated one included, needs to work on a model Tessera stores: it opens a
 * {@linkplain StoreDescriptor store descriptor}, builds the editing domain, saves, validates, recognises the store's
 * own files, and closes. The generated editor's templates call it at those points; a hand-written editor can use it
 * the same way. See {@code docs/research/proposal-generated-editor.md}.
 *
 * <ul>
 *   <li>{@link #open} and {@link #create}: the model, with the partitioning strategy read from the packages'
 *       fragmenting annotations, and the descriptor's eviction budget;
 *   <li>{@link #editingDomain}: a {@link TesseraEditingDomain} on a {@link HoldingCommandStack}, so commands act on
 *       live objects and undo works after an eviction;
 *   <li>{@link #shownPartitions}: the advisor for what the editor shows, installed with the budget;
 *   <li>{@link #addRefresher}: one refresh of the views after evictions, on the UI's executor;
 *   <li>{@link #save}: Tessera's save, then the command stack told so;
 *   <li>{@link #isStoreFile}: the files Tessera's own save writes, which a resource change listener ignores;
 *   <li>{@link #validate}: Tessera's validation of the whole model;
 *   <li>{@link #close}: the history flushed and the model's partitions released.
 * </ul>
 *
 * @since 2.5.0
 */
public final class TesseraEditorSupport implements AutoCloseable {

    private final Path descriptorFile;
    private final StoreDescriptor descriptor;
    private final Path storeDirectory;
    private final DefaultPartitionManager manager;
    private final DefaultEvictionManager eviction;
    private final ShownPartitions shown;
    private final EObject root;
    private HoldingCommandStack commandStack;

    private TesseraEditorSupport(Path descriptorFile, StoreDescriptor descriptor, List<EPackage> packages) {
        this.descriptorFile = descriptorFile.toAbsolutePath().normalize();
        this.descriptor = descriptor;
        this.storeDirectory = descriptor.storeDirectory(this.descriptorFile);
        this.manager = manager(storeDirectory, packages);
        this.shown = new ShownPartitions(manager);
        if (descriptor.budget() > 0) {
            eviction = new DefaultEvictionManager();
            eviction.setResidentBudget(descriptor.budget());
            eviction.setAdvisor(shown);
            manager.installEviction(eviction);
        } else {
            eviction = null;
        }
        this.root = manager.attachModel(descriptor.rootId()).root();
    }

    /** Opens the model the descriptor in {@code descriptorFile} names, a model of {@code packages}. */
    public static TesseraEditorSupport open(Path descriptorFile, EPackage... packages) {
        return new TesseraEditorSupport(descriptorFile, StoreDescriptor.read(descriptorFile), List.of(packages));
    }

    /**
     * Stores {@code model}, partitioned along the packages' fragmenting annotations, in the directory {@code store}
     * (relative to the descriptor's), writes a descriptor for it to {@code descriptorFile}, and opens it: what a
     * new-model wizard does.
     */
    public static TesseraEditorSupport create(Path descriptorFile, String store, EObject model, int budget,
                                              EPackage... packages) {
        Path file = descriptorFile.toAbsolutePath().normalize();
        Path dir = file.getParent().resolve(store).normalize();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        DefaultPartitionManager builder = manager(dir, List.of(packages));
        Resource resource = builder.resourceSet()
                .createResource(URI.createFileURI(dir.toString()).appendSegment("model.xmi"));
        resource.getContents().add(model);
        String rootId = builder.partition(resource).id();
        builder.save();
        new StoreDescriptor(store, rootId, budget, StoreDescriptor.DEFAULT_UNDO_PARTITIONS).write(file);
        return open(file, packages);
    }

    private static DefaultPartitionManager manager(Path dir, List<EPackage> packages) {
        DefaultPartitionManager manager = new DefaultPartitionManager(URI.createFileURI(dir.toString()));
        packages.forEach(p -> manager.resourceSet().getPackageRegistry().put(p.getNsURI(), p));
        manager.setStrategy(PartitioningStrategy.newBuilder()
                .includeAnnotated(packages.toArray(EPackage[]::new)).build());
        return manager;
    }

    /** The descriptor, as read. */
    public StoreDescriptor descriptor() {
        return descriptor;
    }

    /** The manager over the store. */
    public DefaultPartitionManager manager() {
        return manager;
    }

    /** The model's root: the editor's viewers take it as their input, not the resource set. */
    public EObject root() {
        return root;
    }

    /** The eviction manager, or {@code null} when the descriptor gives no budget. */
    public DefaultEvictionManager eviction() {
        return eviction;
    }

    /** The advisor for what the editor shows: tell it whenever the selection or the expanded nodes change. */
    public ShownPartitions shownPartitions() {
        return shown;
    }

    /**
     * The editor's editing domain, built once: a {@link TesseraEditingDomain} over {@code adapterFactory}, on a
     * {@link HoldingCommandStack} holding at most the descriptor's undo partitions.
     *
     * @param onError told of each exception a command throws: show it
     * @param onTrimmed told how many of the oldest edits were dropped from the undo history
     */
    public TesseraEditingDomain editingDomain(AdapterFactory adapterFactory, Consumer<? super Exception> onError,
                                              IntConsumer onTrimmed) {
        if (commandStack != null) {
            throw new IllegalStateException("the editing domain is built once");
        }
        commandStack = new HoldingCommandStack(manager, descriptor.undoPartitions(), onError, onTrimmed);
        return new TesseraEditingDomain(adapterFactory, commandStack, manager);
    }

    /** Runs {@code refresh} once on {@code executor} after evictions: in SWT, {@code display::asyncExec}. */
    public EvictionRefresher addRefresher(Executor executor, Runnable refresh) {
        EvictionRefresher refresher = new EvictionRefresher(executor, refresh);
        manager.addLifecycleListener(refresher);
        return refresher;
    }

    /** Saves with Tessera's save, then tells the command stack the save is done. Throws what the save throws. */
    public void save() {
        manager.save();
        if (commandStack != null) {
            commandStack.saveIsDone();
        }
    }

    /**
     * Whether {@code file} is one Tessera writes as it saves: the descriptor, or a file in the store's directory. A
     * resource change listener ignores changes to these, which the editor's own save made.
     */
    public boolean isStoreFile(Path file) {
        Path path = file.toAbsolutePath().normalize();
        return path.equals(descriptorFile) || path.startsWith(storeDirectory);
    }

    /** Validates the whole model, as EMF's {@code Diagnostician} would a model in one resource. */
    public Diagnostic validate() {
        return manager.validate(root);
    }

    /** Flushes the undo history, releasing what it holds, and releases the model's partitions. */
    @Override
    public void close() {
        if (commandStack != null) {
            commandStack.flush();
        }
        Partition partition = manager.partitionOf(root);
        if (partition != null) {
            manager.releaseModel(partition);
        }
    }

    @Override
    public String toString() {
        return "TesseraEditorSupport[" + descriptorFile + " -> " + storeDirectory + ", budget " + descriptor.budget()
                + "]";
    }
}
