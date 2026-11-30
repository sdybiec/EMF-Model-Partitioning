// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.examples.tutorial;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.URIHandler;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.XMIResource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage;
import com.humanfactor.emf.partitioning.examples.extlib.Library;
import com.humanfactor.emf.partitioning.store.S3Api;
import com.humanfactor.emf.partitioning.store.S3PartitionStore;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * Integrating an existing model with the framework (configuration guide, "Integrating an existing
 * model"). A {@link DefaultPartitionManager} <b>owns its own {@code ResourceSet}</b> — you don't hand
 * it yours — so integration means bringing your model <em>into</em> the manager's {@code ResourceSet}
 * and driving through the manager. This shows the three ways to do that, each a tested method:
 *
 * <ol>
 *   <li>{@link #byLoadingFromFile} — load an on-disk model through the manager (preserves ids);</li>
 *   <li>{@link #byAdoptingInMemoryModel} — move a root in from another {@code ResourceSet};</li>
 *   <li>{@link #byReattaching} — re-open a model already partitioned on the store.</li>
 * </ol>
 */
public final class IntegrateExistingModel {

    private IntegrateExistingModel() {
    }

    public record FromFile(int partitions, boolean idsPreserved) {
    }

    public record Adopted(int partitions, String crossPartitionAuthor) {
    }

    public record Reopened(int residentAfterAttach, String crossPartitionAuthor) {
    }

    // The "// snippet:" comments mark the code docs/configuration-guide.md shows (tools/mkdocs/snippets.py).

    /**
     * <b>The common setup</b> before any of the three paths: a manager over the model's storage root,
     * the metamodel registered, (optionally) an object store, the strategy, and any custom
     * {@code URIHandler}s your application already relies on.
     */
    public static DefaultPartitionManager commonSetup(URI base, S3Api s3, URIHandler myAuthUriHandler) {
        // snippet:start setup
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE); // your metamodel
        manager.installStore(new S3PartitionStore(s3));        // optional: persist to an object store (§7)
        manager.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(ExtlibPackage.eINSTANCE.getLibrary_Branches())
                .build());
        // carry over any custom URIHandlers you rely on:
        manager.resourceSet().getURIConverter().getURIHandlers().add(0, myAuthUriHandler);
        // snippet:end setup
        return manager;
    }

    /**
     * <b>Path A — load an on-disk model into the manager's {@code ResourceSet}.</b> The manager's
     * UUID XMI reader populates its id map from the file's {@code xmi:id}s, so identities survive:
     * each branch partition keeps the branch's original id. This is the recommended path.
     */
    public static FromFile byLoadingFromFile(Path dir) {
        URI base = URI.createFileURI(dir.toString());
        URI file = base.appendSegment("existing-library.xmi");

        // A pre-existing model file, written elsewhere, with stable xmi:id UUIDs.
        List<String> sourceBranchIds = writeExistingModelFile(file);

        // Bring it under management: register the package, set a strategy, load, partition.
        DefaultPartitionManager manager = manager(base);
        // snippet:start from-file
        Resource monolith = manager.resourceSet().getResource(file, true);
        manager.partition(monolith);
        // snippet:end from-file

        Set<String> partitionIds = manager.partitions().stream()
                .map(Partition::id).collect(Collectors.toSet());
        boolean idsPreserved = partitionIds.containsAll(sourceBranchIds);
        return new FromFile(manager.partitions().size(), idsPreserved);
    }

    /**
     * <b>Path B — adopt an in-memory model from another {@code ResourceSet}.</b> Move the root into a
     * resource in the manager's {@code ResourceSet}, then partition. Cross-references are preserved;
     * ids are regenerated (EMF's id map is per-resource), which is fine when you don't depend on
     * specific ids.
     */
    public static Adopted byAdoptingInMemoryModel(Path dir) {
        URI base = URI.createFileURI(dir.toString());

        // The developer's own ResourceSet, holding a live model.
        ResourceSet mine = new ResourceSetImpl();
        mine.getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
        mine.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", new XMIResourceFactoryImpl());
        Resource myResource = mine.createResource(base.appendSegment("mine.xmi"));
        Library existingRoot = SampleLibrary.build(4, 3);
        myResource.getContents().add(existingRoot);

        // Bring it under management: move the root into the manager's ResourceSet, then partition.
        DefaultPartitionManager manager = manager(base);
        // snippet:start adopt
        Resource monolith = manager.resourceSet().createResource(base.appendSegment("adopted.xmi"));
        monolith.getContents().add(existingRoot);   // detaches it from your old resource
        Partition root = manager.partition(monolith);
        // snippet:end adopt

        Library managed = (Library) root.root();
        String author = lastAuthorOfBranch(managed, 2); // cross-partition reference resolves
        return new Adopted(manager.partitions().size(), author);
    }

    /**
     * <b>Path C — re-open a model already partitioned on the store</b> (a previous run persisted it).
     * A fresh manager {@code attachModel}s it; only the root loads, the rest stays lazy.
     */
    public static Reopened byReattaching(Path dir) {
        URI base = URI.createFileURI(dir.toString());

        DefaultPartitionManager first = manager(base);
        Resource monolith = first.resourceSet().createResource(base.appendSegment("source.xmi"));
        monolith.getContents().add(SampleLibrary.build(4, 3));
        String rootId = first.partition(monolith).id();

        // A new process: a brand-new manager over the same store re-opens the model.
        DefaultPartitionManager reopened = manager(base);
        // snippet:start reattach
        Partition root = reopened.attachModel(rootId);   // loads only the root; the rest stays lazy
        // snippet:end reattach
        int residentAfterAttach = (int) reopened.partitions().stream().filter(Partition::isLoaded).count();

        Library managed = (Library) root.root();
        String author = lastAuthorOfBranch(managed, 1); // lazily loads two partitions, resolves the ref
        return new Reopened(residentAfterAttach, author);
    }

    // --- helpers ------------------------------------------------------------------------------

    private static DefaultPartitionManager manager(URI base) {
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
        manager.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(ExtlibPackage.eINSTANCE.getLibrary_Branches())
                .build());
        return manager;
    }

    /** Write a model file with stable {@code xmi:id} UUIDs, returning its branch ids. */
    private static List<String> writeExistingModelFile(URI file) {
        ResourceSet rs = new ResourceSetImpl();
        rs.getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
        XMIResource resource = new XMIResourceImpl(file) {
            @Override
            protected boolean useUUIDs() {
                return true;
            }
        };
        rs.getResources().add(resource);
        Library system = SampleLibrary.build(4, 3);
        resource.getContents().add(system);
        try {
            resource.save(null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return system.getBranches().stream().map(resource::getID).collect(Collectors.toList());
    }

    private static String lastAuthorOfBranch(Library system, int branchIndex) {
        Library branch = system.getBranches().get(branchIndex);
        List<?> books = branch.getBooks();
        return ((com.humanfactor.emf.partitioning.examples.extlib.Book) books.get(books.size() - 1))
                .getAuthor().getName();
    }

    public static void main(String[] args) throws IOException {
        Path dir = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("integrate");
        System.out.println("=== Integrating an existing model ===");
        FromFile a = byLoadingFromFile(dir.resolve("from-file"));
        System.out.printf("  [load from file] %d partitions, ids preserved=%s%n", a.partitions(), a.idsPreserved());
        Adopted b = byAdoptingInMemoryModel(dir.resolve("adopt"));
        System.out.printf("  [adopt in-memory] %d partitions, cross-partition author '%s'%n",
                b.partitions(), b.crossPartitionAuthor());
        Reopened c = byReattaching(dir.resolve("reattach"));
        System.out.printf("  [re-attach] resident after attach %d, cross-partition author '%s'%n",
                c.residentAfterAttach(), c.crossPartitionAuthor());
        System.out.println("=== Done ===");
    }
}
