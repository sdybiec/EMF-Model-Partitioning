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

    private Path dir(String name) throws IOException {
        return Files.createDirectories(tmp.resolve(name));
    }
}
