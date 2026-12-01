// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;

/**
 * Experiment #4 (spec §1.1): does the cost of a <em>small update</em> — editing one
 * object and saving — stay flat as the model grows? A monolith re-serializes the
 * whole document (O(N)); a partitioned model re-saves only the one dirty partition.
 *
 * @deprecated Replaced by the experiment runner's {@code small-update} microbenchmark and {@code
 *             update-save} experiment (docs/research/README.md), which measures the monolith, the
 *             hand-split baseline and Tessera in forked JVMs, several forks per cell. Kept
 *             unchanged until confirmatory results replace the README's indicative numbers, which
 *             come from it.
 */
@Deprecated
public final class SmallUpdateHarness {

    public record Result(String mode, int objects, long updateSaveMicros) {
        String toRow() {
            return String.format("%-12s %,10d %,16d", mode, objects, updateSaveMicros);
        }

        static String header() {
            return String.format("%-12s %10s %16s", "mode", "objects", "update+save us");
        }
    }

    private SmallUpdateHarness() {
    }

    public static void main(String[] args) {
        int shelves = 4;
        int books = 10;
        int[] branchCounts = {50, 200, 800};

        System.out.println(Result.header());
        for (int branches : branchCounts) {
            BenchmarkModel model = new BenchmarkModel();
            // warm up then measure
            runMonolith(Bench.tempDir("upd-m"), new BenchmarkModel(), branches, shelves, books);
            runPartitioned(Bench.tempDir("upd-p"), new BenchmarkModel(), branches, shelves, books);
            System.out.println(runMonolith(Bench.tempDir("upd-m"), model, branches, shelves, books).toRow());
            System.out.println(runPartitioned(Bench.tempDir("upd-p"), new BenchmarkModel(), branches, shelves, books).toRow());
        }
    }

    public static Result runMonolith(Path dir, BenchmarkModel model, int branches, int shelves, int books) {
        URI uri = URI.createFileURI(dir.resolve("monolith.xmi").toString());
        Resource resource = Bench.plainResourceSet(model).createResource(uri);
        EObject library = model.populate(resource, branches, shelves, books);
        Bench.save(resource);

        EObject book = Bench.firstBook(model, library);
        long micros = Bench.micros(() -> {
            book.eSet(model.bookTitle, "updated");
            Bench.save(resource); // rewrites the entire document
        });
        Bench.deleteTree(dir);
        return new Result("monolith", model.objectCount(branches, shelves, books), micros);
    }

    public static Result runPartitioned(Path dir, BenchmarkModel model, int branches, int shelves, int books) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager mgr = Bench.partitionedManager(base, model);
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
        EObject library = model.populate(mono, branches, shelves, books);
        mgr.partition(mono);

        EObject book = Bench.firstBook(model, library); // loads the one branch partition
        long micros = Bench.micros(() -> {
            book.eSet(model.bookTitle, "updated");
            mgr.save(); // re-saves only the dirty partition
        });
        Bench.deleteTree(dir);
        return new Result("partitioned", model.objectCount(branches, shelves, books), micros);
    }
}
