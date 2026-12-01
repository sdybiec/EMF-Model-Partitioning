// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Experiment #8: the cost of the partition boundary itself. Intra-partition
 * navigation is a pointer hop; following an inter-partition reference from a cold
 * partition resolves a proxy and loads the target partition. The gap is the price
 * of crossing a boundary (dominated by the target-partition load).
 *
 * @deprecated Replaced by the experiment runner's {@code reference-hop} microbenchmark
 *             (docs/research/README.md), which measures the monolith, the hand-split baseline and
 *             Tessera in forked JVMs, several forks per cell. Kept unchanged until confirmatory
 *             results replace the README's indicative numbers, which come from it.
 */
@Deprecated
public final class ReferenceCostHarness {

    public record Result(int crossings, long intraNanosPerHop, long crossMicrosPerResolve) {
        void print() {
            System.out.printf("intra-partition navigation: %,d ns/hop%n", intraNanosPerHop);
            System.out.printf("cross-partition resolve   : %,d us/resolve (%d cold boundary crossings)%n",
                    crossMicrosPerResolve, crossings);
        }
    }

    private ReferenceCostHarness() {
    }

    public static void main(String[] args) {
        run(Bench.tempDir("refcost"), new BenchmarkModel(), 64, 4, 10).print();
    }

    @SuppressWarnings("unchecked")
    public static Result run(Path dir, BenchmarkModel model, int branches, int shelves, int books) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager mgr = Bench.partitionedManager(base, model);
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
        EObject library = model.populate(mono, branches, shelves, books);

        // Chain each branch's first book to the next branch's first book (cross-partition).
        List<EObject> branchList = (List<EObject>) library.eGet(model.branches);
        EObject[] firstBooks = new EObject[branchList.size()];
        for (int i = 0; i < branchList.size(); i++) {
            firstBooks[i] = firstBookOf(model, branchList.get(i));
        }
        for (int i = 0; i + 1 < firstBooks.length; i++) {
            ((List<EObject>) firstBooks[i].eGet(model.relatedBooks)).add(firstBooks[i + 1]);
        }
        Partition root = mgr.partition(mono);

        // Intra-partition: repeatedly navigate within one loaded branch partition.
        EObject warmBranch = branchList.get(0); // resolves + loads branch 0
        long intraHops = 2_000_000;
        long intraNanos = System.nanoTime();
        long sink = 0;
        for (long i = 0; i < intraHops; i++) {
            List<EObject> shelvesList = (List<EObject>) warmBranch.eGet(model.shelves);
            List<EObject> booksList = (List<EObject>) shelvesList.get(0).eGet(model.books);
            sink += booksList.get(0).hashCode();
        }
        long intraPerHop = (System.nanoTime() - intraNanos) / intraHops;

        // Cross-partition: from cold, resolve each relatedBooks edge (loads the target partition).
        for (Partition p : mgr.partitions()) {
            if (!p.id().equals(root.id())) {
                p.resource().unload();
            }
        }
        int crossings = 0;
        long crossNanos = System.nanoTime();
        for (int i = 0; i < branchList.size(); i++) {
            EObject firstBook = firstBookOf(model, branchList.get(i)); // resolves branch i
            List<EObject> related = (List<EObject>) firstBook.eGet(model.relatedBooks);
            if (!related.isEmpty()) {
                sink += related.get(0).hashCode(); // resolves the cross-partition target
                crossings++;
            }
        }
        long crossPerResolve = crossings == 0 ? 0 : (System.nanoTime() - crossNanos) / 1_000L / crossings;

        if (sink == Long.MIN_VALUE) {
            throw new IllegalStateException();
        }
        Bench.deleteTree(dir);
        return new Result(crossings, intraPerHop, crossPerResolve);
    }

    @SuppressWarnings("unchecked")
    private static EObject firstBookOf(BenchmarkModel model, EObject branch) {
        List<EObject> shelves = (List<EObject>) branch.eGet(model.shelves);
        List<EObject> books = (List<EObject>) shelves.get(0).eGet(model.books);
        return books.get(0);
    }
}
