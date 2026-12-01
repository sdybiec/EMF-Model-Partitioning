// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Experiment #5 (spec §1.1): cold-start cost — time and resident heap to open a
 * persisted model and touch a single object. A monolith must load the whole
 * document; a partitioned model loads only the root plus the one partition holding
 * the object.
 *
 * @deprecated Replaced by the experiment runner's {@code cold-start} experiment
 *             (docs/research/README.md), which measures the monolith, the hand-split baseline and
 *             Tessera in forked JVMs, several forks per cell. Kept unchanged until confirmatory
 *             results replace the README's indicative numbers, which come from it.
 */
@Deprecated
public final class ColdStartHarness {

    public record Result(String mode, int objects, long openReadMicros, long peakHeapBytes) {
        String toRow() {
            return String.format("%-12s %,10d %,14d %,14d", mode, objects, openReadMicros, peakHeapBytes);
        }

        static String header() {
            return String.format("%-12s %10s %14s %14s", "mode", "objects", "open+read us", "peak heap B");
        }
    }

    private ColdStartHarness() {
    }

    public static void main(String[] args) {
        int shelves = 4;
        int books = 10;
        int[] branchCounts = {50, 200, 800};

        System.out.println(Result.header());
        for (int branches : branchCounts) {
            System.out.println(runMonolith(Bench.tempDir("cold-m"), new BenchmarkModel(), branches, shelves, books).toRow());
            System.out.println(runPartitioned(Bench.tempDir("cold-p"), new BenchmarkModel(), branches, shelves, books).toRow());
        }
    }

    public static Result runMonolith(Path dir, BenchmarkModel model, int branches, int shelves, int books) {
        URI uri = URI.createFileURI(dir.resolve("monolith.xmi").toString());
        Resource setup = Bench.plainResourceSet(model).createResource(uri);
        model.populate(setup, branches, shelves, books);
        Bench.save(setup);

        ResourceSet cold = Bench.plainResourceSet(model);
        long base = Bench.usedHeap();
        long[] sink = new long[1];
        long micros = Bench.micros(() -> {
            Resource loaded = cold.getResource(uri, true); // loads the whole document
            EObject book = Bench.firstBook(model, loaded.getContents().get(0));
            sink[0] = String.valueOf(book.eGet(model.bookTitle)).length();
        });
        long peak = Bench.usedHeap() - base;
        keepAlive(cold, sink[0]);
        Bench.deleteTree(dir);
        return new Result("monolith", model.objectCount(branches, shelves, books), micros, Math.max(0, peak));
    }

    public static Result runPartitioned(Path dir, BenchmarkModel model, int branches, int shelves, int books) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager setup = Bench.partitionedManager(base, model);
        Resource mono = setup.resourceSet().createResource(base.appendSegment("source.xmi"));
        model.populate(mono, branches, shelves, books);
        Partition root = setup.partition(mono);
        String rootId = root.id();

        // Fresh manager = cold start.
        DefaultPartitionManager cold = Bench.partitionedManager(base, model);
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        long baseHeap = Bench.usedHeap();
        long[] sink = new long[1];
        long micros = Bench.micros(() -> {
            Resource rootResource = cold.resourceSet().getResource(resolver.partitionResourceUri(rootId), true);
            EObject library = rootResource.getContents().get(0);
            EObject book = Bench.firstBook(model, library); // loads root + one branch partition
            sink[0] = String.valueOf(book.eGet(model.bookTitle)).length();
        });
        long peak = Bench.usedHeap() - baseHeap;
        keepAlive(cold, sink[0]);
        Bench.deleteTree(dir);
        return new Result("partitioned", model.objectCount(branches, shelves, books), micros, Math.max(0, peak));
    }

    private static void keepAlive(Object reference, long sink) {
        if (reference == null && sink < 0) {
            throw new IllegalStateException("unreachable");
        }
    }
}
