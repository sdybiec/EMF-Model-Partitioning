// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;

/**
 * Experiment #3: a long-duration soak that repeatedly adds a fragmenting branch
 * (materializing a partition) and removes it (deleting the partition), saving each
 * time. Net partition count is constant, so growth in the resident partition count
 * or a rising heap baseline would reveal a leak in the framework's bookkeeping —
 * partition maps, the change adapter, or the reverse-reference index.
 */
public final class SoakHarness {

    public record Result(int cycles, int startPartitions, int endPartitions,
                         long baselineHeapBytes, long endHeapBytes, long maxHeapBytes) {
        boolean partitionCountStable() {
            return startPartitions == endPartitions;
        }

        boolean heapStable() {
            // End heap should not be dramatically above the post-warmup baseline.
            return endHeapBytes <= baselineHeapBytes * 2 + 8L * 1024 * 1024;
        }
    }

    private SoakHarness() {
    }

    public static void main(String[] args) {
        Result result = run(Bench.tempDir("soak"), new BenchmarkModel(), 5, 2, 3, 2000, 200);
        System.out.printf("cycles=%d  partitions %d -> %d  heap: baseline=%,d end=%,d max=%,d%n",
                result.cycles(), result.startPartitions(), result.endPartitions(),
                result.baselineHeapBytes(), result.endHeapBytes(), result.maxHeapBytes());
        System.out.printf("partition-count stable: %s   heap stable: %s%n",
                result.partitionCountStable(), result.heapStable());
    }

    @SuppressWarnings("unchecked")
    public static Result run(Path dir, BenchmarkModel model, int branches, int shelves, int books,
                             int cycles, int sampleEvery) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager mgr = Bench.partitionedManager(base, model);
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
        EObject library = model.populate(mono, branches, shelves, books);
        mgr.partition(mono);

        int startPartitions = mgr.partitions().size();
        long baseline = 0;
        long end = 0;
        long max = 0;

        for (int cycle = 1; cycle <= cycles; cycle++) {
            EObject branch = model.create(model.branch);
            BenchmarkModel.add(library, model.branches, branch); // fragmenting add -> new partition
            mgr.save();
            ((List<EObject>) library.eGet(model.branches)).remove(branch); // remove -> delete partition
            mgr.save();

            if (cycle % sampleEvery == 0) {
                long heap = Bench.usedHeap();
                max = Math.max(max, heap);
                end = heap;
                if (baseline == 0) {
                    baseline = heap; // first sample after warmup establishes the baseline
                }
            }
        }

        int endPartitions = mgr.partitions().size();
        Bench.deleteTree(dir);
        return new Result(cycles, startPartitions, endPartitions, baseline, end, max);
    }
}
