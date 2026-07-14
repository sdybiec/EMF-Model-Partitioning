package com.humanfactor.emf.partitioning.examples.tutorial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.examples.extlib.Book;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage;
import com.humanfactor.emf.partitioning.examples.extlib.Library;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * Re-cutting a whole model at a different granularity (configuration guide §2.2). Changing which
 * containment features are boundaries is <b>not</b> a live operation — it is an offline rebuild.
 * This shows the procedure end to end: load the existing partitioned model whole, consolidate it
 * into one document, and re-partition it with the new strategy into a fresh location (which the
 * application then swaps to). Cross-partition references survive the re-cut.
 *
 * <p><b>This procedure requires the whole model to fit in memory</b> (both the consolidating copy and
 * {@code partition(monolith)} are O(model-size)). Out-of-core re-cutting — streaming one aggregate at
 * a time — is a documented known limitation (configuration guide §2.2).
 */
public final class RepartitionWholeModel {

    private RepartitionWholeModel() {
    }

    /**
     * @param coarsePartitions partitions at the old (per-branch) granularity
     * @param finePartitions   partitions at the new (per-branch + per-book) granularity
     * @param crossPartitionAuthor an author resolved across a boundary in the rebuilt model
     */
    public record Recut(int coarsePartitions, int finePartitions, String crossPartitionAuthor) {
    }

    /**
     * Re-cut an existing model from a coarse layout (one partition per branch) to a finer one (per
     * branch <b>and</b> per book).
     */
    public static Recut recutToFinerGranularity(Path dir) {
        URI oldBase = URI.createFileURI(dir.resolve("v1-coarse").toString());
        URI newBase = URI.createFileURI(dir.resolve("v2-fine").toString());

        // An existing model, partitioned coarsely (one partition per branch), on the store.
        DefaultPartitionManager v1 = manager(oldBase, /*fragmentBooks*/ false);
        Resource source = v1.resourceSet().createResource(oldBase.appendSegment("source.xmi"));
        source.getContents().add(SampleLibrary.build(4, 3));
        String rootId = v1.partition(source).id();
        int coarsePartitions = v1.partitions().size();

        // === Offline rebuild to the new granularity ===

        // 1. Load the whole model from the store (resolve every partition).
        DefaultPartitionManager loader = manager(oldBase, false);
        Library whole = (Library) loader.attachModel(rootId).root();
        for (var it = whole.eAllContents(); it.hasNext(); ) {
            it.next(); // touch every object → every partition loads
        }

        // 2. Consolidate into a single document. A deep copy collapses the cross-document
        //    containment back into one tree and fixes up internal cross-references.
        Library consolidated = EcoreUtil.copy(whole);

        // 3. Re-partition with the NEW strategy into a fresh location.
        DefaultPartitionManager v2 = manager(newBase, /*fragmentBooks*/ true);
        Resource rebuilt = v2.resourceSet().createResource(newBase.appendSegment("source.xmi"));
        rebuilt.getContents().add(consolidated);
        Partition newRoot = v2.partition(rebuilt);
        int finePartitions = v2.partitions().size();

        // 4. The application now points at newBase. The rebuilt model is navigable and its
        //    cross-partition references survived the re-cut.
        String author = lastAuthorOfBranch((Library) newRoot.root(), 2);
        return new Recut(coarsePartitions, finePartitions, author);
    }

    private static DefaultPartitionManager manager(URI base, boolean fragmentBooks) {
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
        PartitioningStrategy.Builder strategy = PartitioningStrategy.newBuilder()
                .fragmentOn(ExtlibPackage.eINSTANCE.getLibrary_Branches());
        if (fragmentBooks) {
            strategy.fragmentOn(ExtlibPackage.eINSTANCE.getLibrary_Books());
        }
        manager.setStrategy(strategy.build());
        return manager;
    }

    private static String lastAuthorOfBranch(Library system, int branchIndex) {
        List<Book> books = system.getBranches().get(branchIndex).getBooks();
        return books.get(books.size() - 1).getAuthor().getName();
    }

    public static void main(String[] args) throws IOException {
        Path dir = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("repartition");
        Recut r = recutToFinerGranularity(dir);
        System.out.printf("re-cut per-branch (%d partitions) → per-book (%d partitions); "
                + "cross-partition author still resolves: '%s'%n",
                r.coarsePartitions(), r.finePartitions(), r.crossPartitionAuthor());
    }
}
