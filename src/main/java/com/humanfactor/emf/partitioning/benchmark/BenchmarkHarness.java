// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * Compares monolithic XMI against Tessera partitioning (spec §12). The headline
 * result: for a cold random-access read, the monolith must load the whole model
 * (heap grows with size) while the partitioned model loads only touched
 * partitions and evicts to a budget (bounded heap).
 *
 * <p>Run: {@code mvn -q compile exec:java
 * -Dexec.mainClass=com.humanfactor.emf.partitioning.benchmark.BenchmarkHarness}
 * (give the JVM a fixed, generous heap for stable numbers).
 *
 * @deprecated Replaced by the experiment runner's {@code cold-random-read} and {@code partition-
 *             size-sweep} experiments (docs/research/README.md), which measures the monolith, the
 *             hand-split baseline and Tessera in forked JVMs, several forks per cell. Kept
 *             unchanged until confirmatory results replace the README's indicative numbers, which
 *             come from it.
 */
@Deprecated
public final class BenchmarkHarness {

    /** Sink to keep read results reachable so JIT can't elide the work. */
    private static volatile long sink;

    private BenchmarkHarness() {
    }

    /** Partition granularity, from coarse aggregates to near-total fragmentation (spec §12.4). */
    public enum Granularity {
        COARSE("coarse"),   // branch = partition
        MEDIUM("medium"),   // shelf = partition
        FINE("fine");       // book = partition (near-total)

        final String label;

        Granularity(String label) {
            this.label = label;
        }
    }

    public static void main(String[] args) throws IOException {
        int shelvesPerBranch = 4;
        int booksPerShelf = 10;
        int reads = 50;
        int evictionBudget = 4;
        int[] branchCounts = {50, 200, 800};

        System.out.println(BenchmarkResult.header());
        for (int branchCount : branchCounts) {
            BenchmarkModel model = new BenchmarkModel();
            Path monoDir = Files.createTempDirectory("tessera-mono");
            try {
                System.out.println(runMonolith(monoDir, model, branchCount, shelvesPerBranch, booksPerShelf, reads).toRow());
            } finally {
                Bench.deleteTree(monoDir);
            }
            for (Granularity granularity : Granularity.values()) {
                Path partDir = Files.createTempDirectory("tessera-part");
                try {
                    System.out.println(runPartitioned(partDir, model, branchCount, shelvesPerBranch,
                            booksPerShelf, reads, evictionBudget, granularity).toRow());
                } finally {
                    Bench.deleteTree(partDir);
                }
            }
            System.out.println();
        }
    }

    /** Monolith: one XMI file; a cold read must load the entire model. */
    public static BenchmarkResult runMonolith(Path dir, BenchmarkModel model,
                                              int branches, int shelves, int books, int reads) {
        URI uri = URI.createFileURI(dir.resolve("monolith.xmi").toString());

        ResourceSet rs = newResourceSet(model);
        Resource resource = rs.createResource(uri);
        long build = Bench.time(() -> model.populate(resource, branches, shelves, books));
        long persist = Bench.time(() -> Bench.save(resource));

        ResourceSet cold = newResourceSet(model);
        long baseHeap = Bench.usedHeap();
        long read = Bench.time(() -> {
            Resource loaded = cold.getResource(uri, true); // loads the whole file
            sink += randomRead(model, loaded.getContents().get(0), reads);
        });
        long peak = Bench.usedHeap() - baseHeap;
        keepAlive(cold);

        return new BenchmarkResult("monolith", model.objectCount(branches, shelves, books),
                build, persist, read, Math.max(0, peak), 1);
    }

    /** Partitioned: many files; a cold read loads only touched partitions, evicting to budget. */
    public static BenchmarkResult runPartitioned(Path dir, BenchmarkModel model,
                                                 int branches, int shelves, int books,
                                                 int reads, int evictionBudget, Granularity granularity) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(model.pkg.getNsURI(), model.pkg);

        PartitioningStrategy.Builder builder = PartitioningStrategy.newBuilder();
        for (EReference feature : fragmentingFeatures(model, granularity)) {
            builder.fragmentOn(feature);
        }
        mgr.setStrategy(builder.build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
        long build = Bench.time(() -> model.populate(mono, branches, shelves, books));
        Partition[] rootHolder = new Partition[1];
        long persist = Bench.time(() -> rootHolder[0] = mgr.partition(mono));
        Partition root = rootHolder[0];
        int files = Bench.countPartitionFiles(dir);

        // Cold start: unload every non-root partition.
        for (Partition p : mgr.partitions()) {
            if (!p.id().equals(root.id())) {
                p.resource().unload();
            }
        }
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(evictionBudget);
        eviction.pin(root);

        long baseHeap = Bench.usedHeap();
        long read = Bench.time(() -> sink += randomReadPartitioned(model, root.root(), mgr, eviction, reads));
        long peak = Bench.usedHeap() - baseHeap;
        keepAlive(mgr);

        String mode = "partitioned(" + granularity.label + ")";
        return new BenchmarkResult(mode, model.objectCount(branches, shelves, books),
                build, persist, read, Math.max(0, peak), files);
    }

    private static List<EReference> fragmentingFeatures(BenchmarkModel model, Granularity granularity) {
        return switch (granularity) {
            case COARSE -> List.of(model.branches);
            case MEDIUM -> List.of(model.branches, model.shelves);
            case FINE -> List.of(model.branches, model.shelves, model.books);
        };
    }

    // --- workloads ----------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static long randomRead(BenchmarkModel model, EObject library, int reads) {
        List<EObject> branchList = (List<EObject>) library.eGet(model.branches);
        Random random = new Random(7);
        long acc = 0;
        for (int i = 0; i < reads && !branchList.isEmpty(); i++) {
            EObject branch = branchList.get(random.nextInt(branchList.size()));
            acc += readOneBook(model, branch, random);
        }
        return acc;
    }

    @SuppressWarnings("unchecked")
    private static long randomReadPartitioned(BenchmarkModel model, EObject library,
                                              DefaultPartitionManager mgr,
                                              DefaultEvictionManager eviction, int reads) {
        List<EObject> branchList = (List<EObject>) library.eGet(model.branches);
        Random random = new Random(7);
        long acc = 0;
        for (int i = 0; i < reads && !branchList.isEmpty(); i++) {
            EObject branch = branchList.get(random.nextInt(branchList.size())); // resolves -> loads partition
            Partition partition = mgr.partitionOf(branch);
            if (partition != null) {
                eviction.touch(partition);
                eviction.onMemoryPressure(); // keep only the budget resident
            }
            acc += readOneBook(model, branch, random);
        }
        return acc;
    }

    @SuppressWarnings("unchecked")
    private static long readOneBook(BenchmarkModel model, EObject branch, Random random) {
        List<EObject> shelvesList = (List<EObject>) branch.eGet(model.shelves);
        if (shelvesList.isEmpty()) {
            return 0;
        }
        EObject shelf = shelvesList.get(random.nextInt(shelvesList.size()));
        List<EObject> booksList = (List<EObject>) shelf.eGet(model.books);
        if (booksList.isEmpty()) {
            return 0;
        }
        Object title = booksList.get(random.nextInt(booksList.size())).eGet(model.bookTitle);
        return title == null ? 0 : title.hashCode();
    }

    // --- utilities ----------------------------------------------------------

    private static ResourceSet newResourceSet(BenchmarkModel model) {
        ResourceSet rs = new ResourceSetImpl();
        rs.getResourceFactoryRegistry().getExtensionToFactoryMap().put("xmi", new XMIResourceFactoryImpl());
        rs.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", new XMIResourceFactoryImpl());
        rs.getPackageRegistry().put(model.pkg.getNsURI(), model.pkg);
        return rs;
    }

    private static void keepAlive(Object reference) {
        if (reference == null) {
            throw new IllegalStateException("unreachable");
        }
    }
}
