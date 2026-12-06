// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenarios;

/**
 * The exhaustive sequences' scenario ({@link ExhaustiveScenario}), in-process: its cells, its totals, and what
 * it does with a divergence.
 */
class ExhaustiveScenarioTest {

    @TempDir
    Path tmp;

    private final ExhaustiveScenario scenario = new ExhaustiveScenario();

    @AfterEach
    void noFault() {
        EquivalenceRun.faultForTesting = null;
    }

    @Test
    void aFullRunRefusesToLeaveEmfTransactionOut() {
        if (EquivalenceRun.Access.EMF_TRANSACTION.available()) {
            return; // there to cover: the test below covers it
        }
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> scenario.configurations(Profile.FULL));
        assertTrue(refused.getMessage().contains("-Pexperiments,emf-transaction"), refused.getMessage());
        assertEquals(16, scenario.configurations(Profile.SMOKE).size(), "a smoke run covers what is there");
    }

    @Test
    void oneForkPerCellOfHubPolicyBudgetStorageAccessAndBookkeeping() {
        org.junit.jupiter.api.Assumptions.assumeTrue(EquivalenceRun.Access.EMF_TRANSACTION.available(),
                "a full run needs EMF Transaction: -Pemf-transaction");
        List<Configuration> full = scenario.configurations(Profile.FULL);
        long strategies = EquivalenceRun.Access.values().length;
        assertEquals(16 * strategies, full.size());
        assertEquals(full.size(), full.stream().distinct().count(), "every cell its own configuration");
        assertEquals(Map.of("FILE", 8 * strategies, "S3", 8 * strategies), full.stream()
                .collect(Collectors.groupingBy(c -> c.param(ExhaustiveScenario.STORAGE), Collectors.counting())));
        assertEquals(full.size(), full.stream().map(c -> List.of(c.hubPolicy(), c.evictionBudget(), c.variant()))
                .distinct().count(), "the result files' columns tell every cell apart");
        assertTrue(full.stream().anyMatch(c -> "s3/plain".equals(c.variant())), "storage and access, as the variant");
        assertTrue(full.stream().anyMatch(c -> "s3/plain/emf".equals(c.variant())), "and the EMF bookkeeping");
        assertEquals(Map.of("MAP_BOOKKEEPING", 8 * strategies, "EMF_BOOKKEEPING", 8 * strategies), full.stream()
                .collect(Collectors.groupingBy(c -> c.param(ExhaustiveScenario.BOOKKEEPING), Collectors.counting())));
        assertTrue(full.stream().allMatch(c -> c.intParam(ExhaustiveScenario.READ_FAULT_DEPTH)
                == ExhaustiveScenario.FULL_READ_FAULT_DEPTH), "every read failed in turn up to depth 2");
        assertTrue(full.stream().allMatch(c -> c.param(ExperimentRunner.FORKS_PARAM).equals("1")
                && c.intParam(ExhaustiveScenario.DEPTH) == ExhaustiveScenario.FULL_DEPTH
                && c.intParam(ExhaustiveScenario.FAULT_DEPTH) == ExhaustiveScenario.FULL_DEPTH
                && c.modelSizeObjects() == ExhaustiveScenario.OBJECTS && List.of(4, 64).contains(c.evictionBudget())));
        List<Configuration> smoke = scenario.configurations(Profile.SMOKE);
        assertEquals(full.size(), smoke.size());
        assertTrue(smoke.stream().allMatch(c -> c.intParam(ExhaustiveScenario.DEPTH) == 1
                && c.intParam(ExhaustiveScenario.READ_FAULT_DEPTH) == 1));
        assertTrue(scenario.configurations(Profile.PILOT).isEmpty(), "no variance to estimate");
        assertEquals(scenario.name(), Scenarios.byName("exhaustive").name(), "the runner knows it");
    }

    @Test
    void aCellIsTheConfigurationsWithTheRunsSeed() {
        Configuration config = objectStoreCell().withParam(ExperimentRunner.DATA_SEED_PARAM, "7");
        assertEquals("seed 7, 66 objects, ROOT, B = 4, S3", ExhaustiveScenario.cell(config).toString());
        assertEquals("seed 1, 66 objects, ROOT, B = 4, S3", ExhaustiveScenario.cell(objectStoreCell()).toString());
        assertEquals("seed 1, 66 objects, ROOT, B = 4, S3, EMF_BOOKKEEPING",
                ExhaustiveScenario.cell(objectStoreCell(EquivalenceRun.Bookkeeping.EMF_BOOKKEEPING)).toString());
        assertEquals("seed 1, 66 objects, ROOT, B = 4, S3", ExhaustiveScenario.cell(objectStoreCell().withParam(
                ExhaustiveScenario.BOOKKEEPING, "MAP_BOOKKEEPING")).toString());
    }

    @Test
    void aCellNamesItsSidecarFormatAndTheVariantTooWhenItIsNotProperties() {
        Configuration xmi = objectStoreCell().withParam(ExhaustiveScenario.SIDECARS, "XMI_SIDECARS");
        assertEquals("seed 1, 66 objects, ROOT, B = 4, S3, XMI_SIDECARS", ExhaustiveScenario.cell(xmi).toString());
        assertEquals("s3/plain", ExhaustiveScenario.variant(EquivalenceRun.Storage.S3, EquivalenceRun.Access.PLAIN,
                EquivalenceRun.Bookkeeping.MAP_BOOKKEEPING, EquivalenceRun.Sidecars.PROPERTIES_SIDECARS));
        assertEquals("s3/plain/emf/binary", ExhaustiveScenario.variant(EquivalenceRun.Storage.S3,
                EquivalenceRun.Access.PLAIN, EquivalenceRun.Bookkeeping.EMF_BOOKKEEPING,
                EquivalenceRun.Sidecars.BINARY_SIDECARS));
        assertEquals(List.of(EquivalenceRun.Sidecars.PROPERTIES_SIDECARS), ExhaustiveScenario.sidecars(),
                "properties alone, unless " + ExhaustiveScenario.SIDECARS_ENV + " names more");
    }

    /** Every write and read failed in turn, in each of the other formats, as in .properties: no divergence. */
    @Test
    void theSequencesRunCleanWithSidecarsInEachOtherFormat() throws IOException {
        for (EquivalenceRun.Sidecars format : List.of(EquivalenceRun.Sidecars.XMI_SIDECARS,
                EquivalenceRun.Sidecars.BINARY_SIDECARS)) {
            Map<String, Double> recorded = measure(objectStoreCell().withParam(ExhaustiveScenario.SIDECARS,
                    format.name()));
            assertEquals(0, recorded.get("divergences"), format + ": " + recorded);
            assertTrue(recorded.get("fault_runs") > 0 && recorded.get("read_faults_injected") > 0, format + ": "
                    + recorded);
        }
    }

    /** Failing every read in turn replays each sequence once more per read, and under the EMF bookkeeping too. */
    @Test
    void readFaultsAddReplaysUnderEitherBookkeeping() throws IOException {
        for (EquivalenceRun.Bookkeeping bookkeeping : EquivalenceRun.Bookkeeping.values()) {
            Configuration cell = objectStoreCell(bookkeeping);
            Map<String, Double> withReads = measure(cell);
            Map<String, Double> writesOnly = measure(cell.withParam(ExhaustiveScenario.READ_FAULT_DEPTH, "0"));
            assertEquals(0, withReads.get("divergences"), bookkeeping + ": " + withReads);
            assertEquals(writesOnly.get("sequences"), withReads.get("sequences"), "the same sequences");
            assertTrue(withReads.get("fault_runs") > writesOnly.get("fault_runs"),
                    bookkeeping + ": a read of a partition to fail: " + withReads + " " + writesOnly);
            assertTrue(withReads.get("read_faults_injected") > 0, bookkeeping + ": " + withReads);
        }
    }

    @Test
    void aCleanRunRecordsItsTotals() throws IOException {
        // Writes failed only: the read faults have a test of their own, below.
        Map<String, Double> recorded = measure(objectStoreCell().withParam(ExhaustiveScenario.READ_FAULT_DEPTH, "0"));
        double alphabet = recorded.get("alphabet");
        assertTrue(alphabet >= 20, "every kind of operation at the first step: " + recorded);
        assertEquals(alphabet, recorded.get("sequences"), "depth 1: each operation once");
        assertEquals(0, recorded.get("divergences"));
        assertEquals(0, recorded.get("mismatches"));
        // Of the operations on a saved model, only a split and a merge write (docs/adr/0012-split-and-merge-save.md):
        // their writes are the failure points at depth 1, and each replay fails one of them.
        assertTrue(recorded.get("fault_runs") > 0, "a split and a merge write: " + recorded);
        assertEquals(recorded.get("fault_runs"), recorded.get("faults_injected"), "each replay fails one write");
        assertTrue(recorded.get("other_session_commits") >= 1, "the other session committed: " + recorded);
        assertTrue(recorded.containsKey("wall_time"));
    }

    /** Tessera "forgets" every attribute edit: each sequence that shows it is a divergence, written as a case. */
    @Test
    void aDivergenceIsRecordedAndItsSequenceWritten() throws IOException {
        EquivalenceRun.faultForTesting = (arm, op) -> op.type() == Op.Type.SET_ATTRIBUTE;
        Map<String, Double> recorded = measure(objectStoreCell());
        double divergences = recorded.get("divergences");
        assertTrue(divergences >= 2, "the attribute edits of the first step: " + recorded);
        assertEquals(recorded.get("alphabet"), recorded.get("sequences") + divergences);
        List<Path> written;
        try (Stream<Path> files = Files.list(tmp.resolve("failures"))) {
            written = files.toList();
        }
        assertEquals((int) divergences, written.size());
        List<String> lines = Files.readAllLines(written.get(0));
        assertTrue(lines.get(0).startsWith("# "), lines.toString());
        assertTrue(lines.get(1).startsWith("cell: seed 1, 66 objects"), lines.toString());
        assertTrue(lines.stream().anyMatch(line -> line.contains("SET_ATTRIBUTE ")), lines.toString());
    }

    /** The smoke profile's object-store cell with plain access, ROOT and B = 4, under the maps. */
    private Configuration objectStoreCell() {
        return objectStoreCell(EquivalenceRun.Bookkeeping.MAP_BOOKKEEPING);
    }

    /** The smoke profile's object-store cell with plain access, ROOT and B = 4, under {@code bookkeeping}. */
    private Configuration objectStoreCell(EquivalenceRun.Bookkeeping bookkeeping) {
        return scenario.configurations(Profile.SMOKE).stream()
                .filter(c -> c.param(ExhaustiveScenario.STORAGE).equals("S3") && c.param(ExhaustiveScenario.ACCESS).equals("PLAIN")
                        && c.hubPolicy().equals("root") && c.evictionBudget() == 4
                        && c.param(ExhaustiveScenario.BOOKKEEPING).equals(bookkeeping.name()))
                .findFirst().orElseThrow();
    }

    private Map<String, Double> measure(Configuration config) throws IOException {
        Recorder recorder = new Recorder();
        scenario.measure(config, Files.createTempDirectory(tmp, "run"), recorder, tmp.resolve("failures"));
        return recorder.measurements().stream()
                .collect(Collectors.toMap(Recorder.Measurement::metric, Recorder.Measurement::value));
    }
}
