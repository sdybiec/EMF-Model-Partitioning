// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.concurrency.ConcurrencyController;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Experiment #7 (spec §10.1): throughput of parallel writers on <em>distinct</em>
 * partitions. Each thread locks its own partition (per-partition locks), so there
 * is no contention and throughput should scale with thread count up to the core
 * count — the property that lets writers on different partitions proceed in parallel.
 */
public final class ConcurrencyHarness {

    /** A partitioned model plus its concurrency controller. */
    public record Fixture(ConcurrencyController controller, List<Partition> partitions) {
    }

    public record Result(int threads, long opsPerSecond) {
        String toRow() {
            return String.format("%-9d %,15d", threads, opsPerSecond);
        }

        static String header() {
            return String.format("%-9s %15s", "threads", "ops/sec");
        }
    }

    private ConcurrencyHarness() {
    }

    public static void main(String[] args) {
        int opsPerThread = 2_000_000;
        int[] threadCounts = {1, 2, 4, 8};

        Fixture fixture = fixture(Bench.tempDir("conc"), new BenchmarkModel(), 16);

        System.out.println(Result.header());
        run(fixture, 2, 200_000); // warm up
        for (int threads : threadCounts) {
            System.out.println(run(fixture, threads, opsPerThread).toRow());
        }
    }

    public static Fixture fixture(Path dir, BenchmarkModel model, int branches) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager mgr = Bench.partitionedManager(base, model);
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
        model.populate(mono, branches, 1, 1);
        Partition root = mgr.partition(mono);

        List<Partition> branchPartitions = new ArrayList<>();
        for (Partition p : mgr.partitions()) {
            if (!p.id().equals(root.id())) {
                branchPartitions.add(p);
            }
        }
        return new Fixture(mgr.concurrencyController(), branchPartitions);
    }

    public static Result run(Fixture fixture, int threads, int opsPerThread) {
        ConcurrencyController controller = fixture.controller();
        Thread[] workers = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            Partition mine = fixture.partitions().get(t % fixture.partitions().size()); // distinct per thread
            workers[t] = new Thread(() -> {
                long version = controller.currentVersion(mine); // seed from current, then bump
                for (int i = 0; i < opsPerThread; i++) {
                    ConcurrencyController.LockHandle lock = controller.acquireWrite(mine);
                    try {
                        version = controller.verifyAndBump(mine, version); // exclusive per-partition work
                    } finally {
                        lock.release();
                    }
                }
            });
        }
        long start = System.nanoTime();
        for (Thread w : workers) {
            w.start();
        }
        for (Thread w : workers) {
            try {
                w.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        long elapsedNanos = System.nanoTime() - start;
        long totalOps = (long) threads * opsPerThread;
        return new Result(threads, elapsedNanos == 0 ? 0 : totalOps * 1_000_000_000L / elapsedNanos);
    }
}
