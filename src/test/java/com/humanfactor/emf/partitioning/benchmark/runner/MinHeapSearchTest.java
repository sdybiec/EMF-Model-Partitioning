// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The minimum-heap bisection, against workloads whose need is known. */
class MinHeapSearchTest {

    /** A workload that runs out of heap below {@code needMb}, and otherwise completes with little GC. */
    private static MinHeapSearch.Prober needs(long needMb) {
        return (xmx, fork) -> xmx >= needMb
                ? new MinHeapSearch.ProbeFork(xmx, fork, true, 0.02, 1.0, 0, "")
                : new MinHeapSearch.ProbeFork(xmx, fork, false, Double.NaN, Double.NaN, 3, "OutOfMemoryError");
    }

    @ParameterizedTest
    @ValueSource(longs = {33, 40, 100, 333, 1_000, 4_096, 12_000, 16_000})
    void findsTheNeedToTheResolution(long need) throws Exception {
        MinHeapSearch.Result result = MinHeapSearch.search(MinHeapSearch.FLOOR_MB, MinHeapSearch.CEILING_MB, 3,
                needs(need));
        long found = result.minHeapMb();
        assertTrue(found >= need, found + " completes, so it is at least the need, " + need);
        long failedBelow = result.forks().stream().filter(f -> !f.completed()).mapToLong(MinHeapSearch.ProbeFork::xmxMb)
                .max().orElseThrow();
        assertTrue(MinHeapSearch.resolved(failedBelow, found), failedBelow + " failed and " + found + " completed");
        assertTrue(found - need <= Math.max(MinHeapSearch.RESOLUTION_MB, 0.05 * found), found + " for " + need);
        assertFalse(result.atFloor());
        assertTrue(result.forks().size() <= 3 * 10, "a few probes, not a scan: " + result.forks().size());
    }

    @Test
    void aProbeSucceedsOnlyIfEveryForkCompletesAndStopsAtTheFirstThatDoesNot() throws Exception {
        // The second fork of every probe at 500 MiB or less spends too long collecting.
        MinHeapSearch.Prober flaky = (xmx, fork) -> new MinHeapSearch.ProbeFork(xmx, fork, true,
                fork == 2 && xmx <= 500 ? 0.4 : 0.1, 1.0, 0, "");
        MinHeapSearch.Result result = MinHeapSearch.search(32, 16_384, 3, flaky);
        assertTrue(result.minHeapMb() > 500, "GC above 25% of the time in one fork fails the probe: " + result);
        for (long xmx : result.forks().stream().map(MinHeapSearch.ProbeFork::xmxMb).distinct().toList()) {
            List<MinHeapSearch.ProbeFork> forks = result.forks().stream().filter(f -> f.xmxMb() == xmx).toList();
            assertEquals(xmx <= 500 ? 2 : 3, forks.size(), "forks run at " + xmx + " MiB");
        }
    }

    @Test
    void aWorkloadThatFitsTheFloorIsReportedThereAsAnUpperBound() throws Exception {
        MinHeapSearch.Result result = MinHeapSearch.search(32, 16_384, 1, needs(10));
        assertEquals(32L, result.minHeapMb());
        assertTrue(result.atFloor());
        assertEquals(32L, result.forks().get(result.forks().size() - 1).xmxMb(), "the floor itself was tried");
    }

    @Test
    void aWorkloadThatDoesNotFitTheCeilingHasNoMinimum() throws Exception {
        MinHeapSearch.Result result = MinHeapSearch.search(32, 16_384, 3, needs(20_000));
        assertNull(result.minHeapMb());
        assertEquals(16_384L, result.forks().get(result.forks().size() - 1).xmxMb(), "the ceiling itself was tried");
        assertTrue(result.forks().stream().noneMatch(MinHeapSearch.ProbeFork::completed));
    }

    @Test
    void theCeilingIsTheAnswerWhenOnlyItCompletes() throws Exception {
        MinHeapSearch.Result result = MinHeapSearch.search(32, 16_384, 1, needs(16_384));
        assertEquals(16_384L, result.minHeapMb());
        assertFalse(result.atFloor());
    }

    @Test
    void refusesAnEmptyRange() {
        assertThrows(IllegalArgumentException.class, () -> MinHeapSearch.search(64, 64, 3, needs(1)));
        assertThrows(IllegalArgumentException.class, () -> MinHeapSearch.search(32, 64, 0, needs(1)));
        assertThrows(IllegalArgumentException.class, () -> new ExperimentRunner.MinHeap(0, 64));
    }
}
