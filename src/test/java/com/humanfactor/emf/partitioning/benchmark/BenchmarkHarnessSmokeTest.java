// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Exercises the benchmark harness on a tiny model so it stays correct and
 * runnable in CI (not a performance assertion).
 */
class BenchmarkHarnessSmokeTest {

    @TempDir
    Path tmp;

    @Test
    void bothModesRunAndPartitionedProducesMultipleFiles() throws IOException {
        BenchmarkModel model = new BenchmarkModel();
        Path monoDir = Files.createDirectories(tmp.resolve("mono"));
        Path partDir = Files.createDirectories(tmp.resolve("part"));

        BenchmarkResult mono = BenchmarkHarness.runMonolith(monoDir, model, 6, 2, 3, 10);
        BenchmarkResult part = BenchmarkHarness.runPartitioned(partDir, model, 6, 2, 3, 10, 2,
                BenchmarkHarness.Granularity.COARSE);

        assertEquals(mono.objectCount(), part.objectCount(), "same model in both modes");
        assertEquals(1, mono.fileCount(), "monolith is one file");
        assertTrue(part.fileCount() > 1, "partitioned into multiple files (root + branches)");
        assertTrue(mono.coldReadMillis() >= 0 && part.coldReadMillis() >= 0, "timings recorded");
        assertTrue(mono.peakHeapBytes() >= 0 && part.peakHeapBytes() >= 0, "heap sampled");
    }
}
