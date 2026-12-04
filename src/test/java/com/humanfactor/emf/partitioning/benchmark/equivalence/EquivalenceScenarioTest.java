// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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

/**
 * The long run's scenario ({@link EquivalenceScenario}), in-process: its cells, its totals, and what it does
 * with a divergence. The runner end to end is the smoke profile's job ({@code --experiment equivalence}).
 */
class EquivalenceScenarioTest {

    @TempDir
    Path tmp;

    private final EquivalenceScenario scenario = new EquivalenceScenario();

    @AfterEach
    void noFault() {
        EquivalenceRun.faultForTesting = null;
    }

    /**
     * A full run covers plain access and EMF Transaction, each in every cell of hub policy and budget: without EMF
     * Transaction on the classpath it refuses to start rather than leave it out. A smoke run covers what is there.
     */
    @Test
    void oneForkPerCellOfHubPolicyBudgetAndAccess() {
        assertTrue(scenario.configurations(Profile.PILOT).isEmpty(), "no variance to estimate");
        if (!EquivalenceRun.Access.EMF_TRANSACTION.available()) {
            IllegalStateException refused = assertThrows(IllegalStateException.class,
                    () -> scenario.configurations(Profile.FULL));
            assertTrue(refused.getMessage().contains("-Pexperiments,emf-transaction"), refused.getMessage());
            List<Configuration> smoke = scenario.configurations(Profile.SMOKE);
            assertEquals(4, smoke.size(), "plain access in each cell of hub policy and budget");
            assertTrue(smoke.stream().allMatch(c -> "plain".equals(c.variant())));
            return;
        }
        List<Configuration> full = scenario.configurations(Profile.FULL);
        assertEquals(8, full.size());
        assertEquals(Map.of("plain", 4L, "emf_transaction", 4L),
                full.stream().collect(Collectors.groupingBy(Configuration::variant, Collectors.counting())));
        assertEquals(full.size(), full.stream().map(c -> List.of(c.hubPolicy(), c.evictionBudget(), c.variant()))
                .distinct().count(), "the result files' columns tell every cell apart");
        assertTrue(full.stream().allMatch(c -> c.param(ExperimentRunner.FORKS_PARAM).equals("1")
                && c.mode().equals(Configuration.TESSERA) && List.of(4, 64).contains(c.evictionBudget())));
        assertEquals(8, scenario.configurations(Profile.SMOKE).size());
    }

    @Test
    void aCleanRunRecordsItsTotals() {
        Map<String, Double> recorded = measure(cell(2));
        assertEquals(2, recorded.get("sequences"));
        assertEquals(0, recorded.get("divergences"));
        assertEquals(0, recorded.get("mismatches"));
        assertEquals(2 * 15, recorded.get("operations"), "every sequence ran to its length");
        // Each sequence ends with a comparison, unless a conflict with the other session ended it first: nothing can
        // be compared after one (EquivalenceRun.applyOther). The sequences are drawn afresh at each launch, so either
        // can draw one.
        double closed = recorded.get("sequences") - recorded.get("conflicts");
        assertTrue(recorded.get("checkpoints") >= closed,
                "a closing comparison for each sequence no conflict ended: " + recorded);
        assertTrue(recorded.containsKey("wall_time"));
        assertNull(System.getProperty("equivalence.hub"), "the cell's system properties are cleared afterwards");
    }

    /**
     * Tessera "forgets" every attribute edit. Every sequence that edits an attribute diverges; each is a
     * divergence, not a failed fork, and its minimal sequence, one edit, is written as a regression case.
     * On local files, where no other session commits: a conflict with one ends a sequence before anything is
     * compared, and with three sequences all of them could end so, leaving the fault unseen.
     */
    @Test
    void aDivergenceIsRecordedAndItsMinimalSequenceWritten() throws IOException {
        EquivalenceRun.faultForTesting = (arm, op) -> op.type() == Op.Type.SET_ATTRIBUTE;
        Map<String, Double> recorded;
        System.setProperty("equivalence.storage", EquivalenceRun.Storage.FILE.name());
        try {
            recorded = measure(cell(3));
        } finally {
            System.clearProperty("equivalence.storage");
        }
        assertEquals(0, recorded.get("other_session_commits"), "no other session on local files");
        double divergences = recorded.get("divergences");
        assertTrue(divergences >= 1, "a planted fault diverges: " + recorded);
        assertEquals(3, recorded.get("sequences") + divergences, "and the run goes on to its sequence count");
        assertEquals(divergences, recorded.get("mismatches"), "shrinking's replays are not counted");
        List<Path> written;
        try (Stream<Path> files = Files.list(tmp.resolve("failures"))) {
            written = files.toList();
        }
        assertEquals((int) divergences, written.size());
        List<String> lines = Files.readAllLines(written.get(0));
        assertTrue(lines.get(1).startsWith("cell: "), lines.toString());
        assertTrue(lines.stream().anyMatch(line -> line.startsWith("SET_ATTRIBUTE ")), lines.toString());
    }

    private Configuration cell(int sequences) {
        return scenario.configurations(Profile.SMOKE).get(0).withParam(EquivalenceScenario.SEQUENCES,
                Integer.toString(sequences));
    }

    private Map<String, Double> measure(Configuration config) {
        Recorder recorder = new Recorder();
        scenario.measure(config, tmp.resolve("run"), recorder, tmp.resolve("failures"));
        return recorder.measurements().stream()
                .collect(Collectors.toMap(Recorder.Measurement::metric, Recorder.Measurement::value));
    }
}
