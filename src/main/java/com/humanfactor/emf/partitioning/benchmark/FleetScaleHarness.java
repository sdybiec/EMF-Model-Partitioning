// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Experiment #9 — fleet-scale capacity (spec §10.5): a server hosts a large fleet
 * of partitioned models on one store but only actively touches a working set. This
 * measures that resident memory tracks the <em>working set</em>, not the fleet
 * size — the property that lets one server back many models.
 *
 * <p>Phase 1 builds {@code fleetSize} models on disk. Phase 2 opens a cold manager
 * and touches one object in each of {@code workingSet} models; the resident
 * partition count and heap footprint should scale with the working set, and stay a
 * small fraction of the fleet's total partitions. Dividing the footprint by the
 * working set yields a bytes-per-active-model figure for capacity planning
 * ("models per GB").
 */
public final class FleetScaleHarness {

    public record Result(int fleetSize, int branchesPerModel, int workingSet,
                         int totalPartitionFiles, long residentPartitions, long footprintBytes) {

        /** Approximate resident bytes per actively-touched model (capacity-planning figure). */
        public long bytesPerActiveModel() {
            return workingSet == 0 ? 0 : footprintBytes / workingSet;
        }

        /** Actively-touched models that would fit resident in 1 GiB. */
        public long modelsPerGiB() {
            long per = bytesPerActiveModel();
            return per <= 0 ? 0 : (1L << 30) / per;
        }

        String toRow() {
            return String.format("%,10d %,10d %,10d %,12d %,12d %,14d %,12d",
                    fleetSize, branchesPerModel, workingSet, totalPartitionFiles,
                    residentPartitions, footprintBytes, modelsPerGiB());
        }

        static String header() {
            return String.format("%10s %10s %10s %12s %12s %14s %12s",
                    "fleet", "branches", "working", "totalFiles", "resident", "footprint B", "models/GiB");
        }
    }

    private FleetScaleHarness() {
    }

    public static void main(String[] args) {
        int branchesPerModel = 8;
        int[] fleetSizes = {200, 800, 2000};

        System.out.println(Result.header());
        for (int fleet : fleetSizes) {
            int workingSet = Math.max(1, fleet / 10); // touch 10% of the fleet
            System.out.println(run(Bench.tempDir("fleet"), new BenchmarkModel(), fleet, branchesPerModel, workingSet)
                    .toRow());
        }
    }

    public static Result run(Path dir, BenchmarkModel model, int fleetSize, int branchesPerModel, int workingSet) {
        URI base = URI.createFileURI(dir.toString());

        // Phase 1 — build the fleet on disk. A fresh manager per model keeps setup
        // O(fleet) rather than O(fleet^2) in the per-save partition scan.
        List<String> rootIds = new ArrayList<>();
        for (int i = 0; i < fleetSize; i++) {
            DefaultPartitionManager setup = Bench.partitionedManager(base, model);
            Resource mono = setup.resourceSet().createResource(base.appendSegment("m" + i + ".xmi"));
            model.populate(mono, branchesPerModel, 1, 1);
            Partition root = setup.partition(mono);
            rootIds.add(root.id());
        }
        int totalFiles = Bench.countPartitionFiles(dir);

        // Phase 2 — a cold server touches one object in each working-set model.
        DefaultPartitionManager cold = Bench.partitionedManager(base, model);
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        long baseHeap = Bench.usedHeap();
        long sink = 0;
        for (int i = 0; i < workingSet; i++) {
            Resource rootResource = cold.resourceSet()
                    .getResource(resolver.partitionResourceUri(rootIds.get(i)), true);
            EObject book = Bench.firstBook(model, rootResource.getContents().get(0)); // root + one branch
            sink += String.valueOf(book.eGet(model.bookTitle)).length();
        }
        long resident = cold.resourceSet().getResources().stream().filter(Resource::isLoaded).count();
        long footprint = Math.max(0, Bench.usedHeap() - baseHeap);
        keepAlive(cold, sink);
        Bench.deleteTree(dir);
        return new Result(fleetSize, branchesPerModel, workingSet, totalFiles, resident, footprint);
    }

    private static void keepAlive(Object reference, long sink) {
        if (reference == null && sink < 0) {
            throw new IllegalStateException("unreachable");
        }
    }
}
