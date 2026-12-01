// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;

/**
 * Experiment #6: the eviction-budget vs. I/O trade-off. A fixed model is accessed
 * randomly under a range of resident budgets. A small budget keeps heap low but
 * forces reloads (slower); a large budget resolves everything once (faster) at
 * higher heap. The knee is where extra budget stops buying speed.
 *
 * @deprecated Replaced by the experiment runner's {@code eviction-budget} experiment
 *             (docs/research/README.md), which measures the monolith, the hand-split baseline and
 *             Tessera in forked JVMs, several forks per cell. Kept unchanged until confirmatory
 *             results replace the README's indicative numbers, which come from it.
 */
@Deprecated
public final class EvictionBudgetHarness {

    public record Result(int budget, long readMillis, long residentPartitions) {
        String toRow() {
            return String.format("%-8d %,12d %,18d", budget, readMillis, residentPartitions);
        }

        static String header() {
            return String.format("%-8s %12s %18s", "budget", "read ms", "resident partitions");
        }
    }

    private EvictionBudgetHarness() {
    }

    public static void main(String[] args) {
        int branches = 64;
        int shelves = 4;
        int books = 10;
        int reads = 400;
        int[] budgets = {1, 2, 4, 8, 16, 32, 64};

        System.out.println(Result.header());
        for (int budget : budgets) {
            System.out.println(run(Bench.tempDir("evb"), new BenchmarkModel(), branches, shelves, books, budget, reads).toRow());
        }
    }

    @SuppressWarnings("unchecked")
    public static Result run(Path dir, BenchmarkModel model, int branches, int shelves, int books,
                             int budget, int reads) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager mgr = Bench.partitionedManager(base, model);
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
        EObject library = model.populate(mono, branches, shelves, books);
        Partition root = mgr.partition(mono);

        for (Partition p : mgr.partitions()) {
            if (!p.id().equals(root.id())) {
                p.resource().unload();
            }
        }
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(budget);
        eviction.pin(root);

        List<EObject> branchList = (List<EObject>) library.eGet(model.branches);
        Random random = new Random(11);
        long readMillis = Bench.millis(() -> {
            long sink = 0;
            for (int i = 0; i < reads; i++) {
                EObject branch = branchList.get(random.nextInt(branchList.size())); // resolves on access
                Partition p = mgr.partitionOf(branch);
                if (p != null) {
                    eviction.touch(p);
                    eviction.onMemoryPressure();
                }
                sink += String.valueOf(branch).length();
            }
            if (sink < 0) {
                throw new IllegalStateException();
            }
        });
        long resident = mgr.partitions().stream().filter(Partition::isLoaded).count();
        Bench.deleteTree(dir);
        return new Result(budget, readMillis, resident);
    }
}
