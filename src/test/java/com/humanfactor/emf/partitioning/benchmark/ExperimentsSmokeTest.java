// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs the experiment harnesses on tiny inputs so they stay correct in CI. */
class ExperimentsSmokeTest {

    @TempDir
    Path tmp;

    @Test
    void smallUpdateHarnessRunsBothModes() throws IOException {
        var mono = SmallUpdateHarness.runMonolith(dir("upd-m"), new BenchmarkModel(), 4, 2, 3);
        var part = SmallUpdateHarness.runPartitioned(dir("upd-p"), new BenchmarkModel(), 4, 2, 3);
        assertEquals(mono.objects(), part.objects());
        assertTrue(mono.updateSaveMicros() >= 0 && part.updateSaveMicros() >= 0);
    }

    @Test
    void coldStartHarnessRunsBothModes() throws IOException {
        var mono = ColdStartHarness.runMonolith(dir("cold-m"), new BenchmarkModel(), 4, 2, 3);
        var part = ColdStartHarness.runPartitioned(dir("cold-p"), new BenchmarkModel(), 4, 2, 3);
        assertEquals(mono.objects(), part.objects());
        assertTrue(mono.openReadMicros() >= 0 && part.openReadMicros() >= 0);
    }

    @Test
    void soakHarnessRunsWithoutLeakingPartitions() throws IOException {
        SoakHarness.Result result = SoakHarness.run(dir("soak"), new BenchmarkModel(), 4, 2, 3, 40, 10);
        assertTrue(result.partitionCountStable(), "partition count returns to baseline each cycle");
        assertEquals(40, result.cycles());
    }

    @Test
    void evictionBudgetHarnessRuns() throws IOException {
        var result = EvictionBudgetHarness.run(dir("evb"), new BenchmarkModel(), 6, 2, 3, 2, 40);
        assertTrue(result.readMillis() >= 0 && result.residentPartitions() >= 0);
    }

    @Test
    void concurrencyHarnessScalesWithoutErrors() throws IOException {
        var fixture = ConcurrencyHarness.fixture(dir("conc"), new BenchmarkModel(), 8);
        var result = ConcurrencyHarness.run(fixture, 4, 10_000);
        assertTrue(result.opsPerSecond() > 0, "parallel writers made progress");
    }

    @Test
    void fleetScaleHarnessKeepsResidentToWorkingSet() throws IOException {
        // Fleet of 6 models × (root + 3 branches) = 24 partition files; touch 2.
        var result = FleetScaleHarness.run(dir("fleet"), new BenchmarkModel(), 6, 3, 2);
        assertEquals(24, result.totalPartitionFiles(), "whole fleet persisted");
        assertTrue(result.residentPartitions() >= result.workingSet(),
                "each touched model loaded at least its root");
        assertTrue(result.residentPartitions() <= result.workingSet() * 3L,
                "resident tracks the working set (root + touched branch), not the fleet");
        assertTrue(result.residentPartitions() < result.totalPartitionFiles(),
                "partial load holds at fleet scale");
        assertTrue(result.footprintBytes() >= 0 && result.modelsPerGiB() >= 0);
    }

    @Test
    void requestCostHarnessShowsFinerGranularityCostsMoreRequests() {
        var coarse = RequestCostHarness.run(new BenchmarkModel(), 4, 3, 2, false); // fragment branches
        var fine = RequestCostHarness.run(new BenchmarkModel(), 4, 3, 2, true);    // + shelves

        assertTrue(fine.partitions() > coarse.partitions(), "fragmenting shelves adds partitions");
        assertTrue(fine.traverseGets() > coarse.traverseGets(),
                "finer granularity means more object-store GETs to traverse (§13.5-1)");
        assertTrue(fine.buildPuts() > coarse.buildPuts(), "and more PUTs to build");
        assertTrue(coarse.traverseCostUsdPer1k() >= 0 && fine.traverseCostUsdPer1k() > coarse.traverseCostUsdPer1k(),
                "the request-priced cost rises with granularity");
    }

    @Test
    void referenceCostHarnessRuns() throws IOException {
        var result = ReferenceCostHarness.run(dir("ref"), new BenchmarkModel(), 6, 2, 3);
        assertTrue(result.crossings() > 0, "cross-partition references were followed");
        assertTrue(result.intraNanosPerHop() >= 0 && result.crossMicrosPerResolve() >= 0);
    }

    private Path dir(String name) throws IOException {
        return Files.createDirectories(tmp.resolve(name));
    }
}
