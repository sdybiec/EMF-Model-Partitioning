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
        assertEquals(8, scenario.configurations(Profile.SMOKE).size(), "a smoke run covers what is there");
    }

    @Test
    void oneForkPerCellOfHubPolicyBudgetStorageAndAccess() {
        org.junit.jupiter.api.Assumptions.assumeTrue(EquivalenceRun.Access.EMF_TRANSACTION.available(),
                "a full run needs EMF Transaction: -Pemf-transaction");
        List<Configuration> full = scenario.configurations(Profile.FULL);
        long strategies = EquivalenceRun.Access.values().length;
        assertEquals(8 * strategies, full.size());
        assertEquals(full.size(), full.stream().distinct().count(), "every cell its own configuration");
        assertEquals(Map.of("FILE", 4 * strategies, "S3", 4 * strategies), full.stream()
                .collect(Collectors.groupingBy(c -> c.param(ExhaustiveScenario.STORAGE), Collectors.counting())));
        assertEquals(full.size(), full.stream().map(c -> List.of(c.hubPolicy(), c.evictionBudget(), c.variant()))
                .distinct().count(), "the result files' columns tell every cell apart");
        assertTrue(full.stream().anyMatch(c -> "s3/plain".equals(c.variant())), "storage and access, as the variant");
        assertTrue(full.stream().allMatch(c -> c.param(ExperimentRunner.FORKS_PARAM).equals("1")
                && c.intParam(ExhaustiveScenario.DEPTH) == ExhaustiveScenario.FULL_DEPTH
                && c.intParam(ExhaustiveScenario.FAULT_DEPTH) == ExhaustiveScenario.FULL_DEPTH
                && c.modelSizeObjects() == ExhaustiveScenario.OBJECTS && List.of(4, 64).contains(c.evictionBudget())));
        List<Configuration> smoke = scenario.configurations(Profile.SMOKE);
        assertEquals(full.size(), smoke.size());
        assertTrue(smoke.stream().allMatch(c -> c.intParam(ExhaustiveScenario.DEPTH) == 1));
        assertTrue(scenario.configurations(Profile.PILOT).isEmpty(), "no variance to estimate");
        assertEquals(scenario.name(), Scenarios.byName("exhaustive").name(), "the runner knows it");
    }

    @Test
    void aCellIsTheConfigurationsWithTheRunsSeed() {
        Configuration config = objectStoreCell().withParam(ExperimentRunner.DATA_SEED_PARAM, "7");
        assertEquals("seed 7, 66 objects, ROOT, B = 4, S3", ExhaustiveScenario.cell(config).toString());
        assertEquals("seed 1, 66 objects, ROOT, B = 4, S3", ExhaustiveScenario.cell(objectStoreCell()).toString());
    }

    @Test
    void aCleanRunRecordsItsTotals() throws IOException {
        Map<String, Double> recorded = measure(objectStoreCell());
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

    /** The smoke profile's object-store cell with plain access, ROOT and B = 4. */
    private Configuration objectStoreCell() {
        return scenario.configurations(Profile.SMOKE).stream()
                .filter(c -> c.param(ExhaustiveScenario.STORAGE).equals("S3") && c.param(ExhaustiveScenario.ACCESS).equals("PLAIN")
                        && c.hubPolicy().equals("root") && c.evictionBudget() == 4)
                .findFirst().orElseThrow();
    }

    private Map<String, Double> measure(Configuration config) throws IOException {
        Recorder recorder = new Recorder();
        scenario.measure(config, tmp.resolve("run"), recorder, tmp.resolve("failures"));
        return recorder.measurements().stream()
                .collect(Collectors.toMap(Recorder.Measurement::metric, Recorder.Measurement::value));
    }
}
