// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.humanfactor.emf.partitioning.benchmark.ReadMixScenario;

/**
 * The steady-state read mix, in process: its design per profile, and what one smoke iteration does in
 * each mode. In the smoke design the model has 22 branches and Tessera a budget of 4 partitions, so
 * W = 1 stays resident (no loads or unloads once primed) while W = 8 cannot and must evict and reload
 * (the plan's manipulation check: evictions above 0 when W > B).
 */
class ReadMixScenarioTest {

    @ParameterizedTest
    @CsvSource({
        "monolith, root, 8, 0, 0",
        "tessera, root, 1, 0, 0",
        "tessera, sharded, 8, 1, 1",
        "hand-split, root, 1, 0, 0",
        "hand-split, sharded, 8, 1, 1",
    })
    void oneIterationMeasuresTheMixAndItsResidency(String mode, String hub, int w, int minLoads, int minUnloads,
                                                   @TempDir Path dir) throws Exception {
        ReadMixScenario scenario = new ReadMixScenario();
        Configuration config = scenario.configurations(Profile.SMOKE).stream()
                .filter(c -> c.mode().equals(mode) && c.hubPolicy().equals(hub) && c.workingSet() == w)
                .findFirst().orElseThrow().withParam(ExperimentRunner.DATA_SEED_PARAM, "1");
        scenario.prepare(config, dir);
        Recorder recorder = new Recorder();
        scenario.measure(config, dir, recorder);
        Map<String, Double> m = recorder.measurements().stream()
                .collect(Collectors.toMap(Recorder.Measurement::metric, Recorder.Measurement::value));

        assertTrue(m.get("read_mix_time") > 0);
        assertTrue(m.get("op_time_p50") <= m.get("op_time_p95") && m.get("op_time_p95") <= m.get("op_time_p99"), m.toString());
        assertTrue(m.keySet().containsAll(List.of("point_read_time_p95", "browse_time_p95", "query_time_p95",
                "heap_retained_delta", "resident_resources")), m.keySet().toString());
        double loads = m.get("partition_loads");
        double unloads = m.get("partition_unloads");
        if (minLoads == 0 && minUnloads == 0) {
            assertEquals(0.0, loads, "a primed hot set within budget, or the monolith, loads nothing more");
            assertEquals(0.0, unloads);
        } else {
            assertTrue(loads >= minLoads && unloads >= minUnloads, "W > B must reload and evict: " + loads + "/" + unloads);
        }
        if (!mode.equals("monolith")) {
            assertTrue(m.get("resident_resources") <= 4, "within the budget of 4: " + m.get("resident_resources"));
            assertTrue(m.containsKey("resident_bytes"));
        } else {
            assertEquals(1.0, m.get("resident_resources"));
        }
    }

    @Test
    void designsCoverTheGridWithinTheBranchCount() {
        List<Configuration> full = new ReadMixScenario().configurations(Profile.FULL);
        // 5 sizes × 4 W × 2 hub policies × 3 modes, less W = 256 at 10⁴ (112 branches) in both hub policies and all
        // modes; and each in both access modes, plain and EMF Transaction
        assertEquals(2 * (5 * 4 * 2 * 3 - 6), full.size());
        assertEquals(full.size() / 2, full.stream().filter(c -> c.accessMode().equals(Configuration.PLAIN)).count());
        assertTrue(full.stream().allMatch(c -> c.workingSet() != null && c.warmup() == 5 && c.iterations() == 20));
        assertTrue(full.stream().filter(c -> !c.mode().equals("monolith"))
                .allMatch(c -> c.evictionBudget() == 64 && c.evictionBudgetUnit().equals("partitions")));
        assertFalse(full.stream().anyMatch(c -> c.workingSet() > Integer.parseInt(c.param("branches"))));
        List<Configuration> pilot = new ReadMixScenario().configurations(Profile.PILOT).stream()
                .filter(c -> c.accessMode().equals(Configuration.PLAIN)).toList();
        assertEquals(2 * 2 * 3, pilot.size(), "N = 10⁴ and 10⁶, both hub policies, all three modes, W = 8");
        assertTrue(pilot.stream().allMatch(c -> c.workingSet() == 8));
    }

    /** The read mix is a warm timing: the plan's floor is 10 forks a cell in the full profile, not its default 5. */
    @Test
    void theFullProfileRunsTheWarmFloorOfForks() {
        List<Configuration> full = new ReadMixScenario().configurations(Profile.FULL);
        assertFalse(full.isEmpty());
        assertTrue(full.stream().allMatch(c -> "10".equals(c.params().get(ExperimentRunner.FORKS_PARAM))),
                "every read-mix cell sets 10 forks");
        assertTrue(new ReadMixScenario().configurations(Profile.PILOT).stream()
                .noneMatch(c -> c.params().containsKey(ExperimentRunner.FORKS_PARAM)), "the pilot keeps its 30");
    }

    @Test
    void theHotSetIsDistinctInRangeAndSeeded() {
        int[] hot = ReadMixScenario.hotSet(112, 64, 13);
        assertEquals(64, Arrays.stream(hot).distinct().count());
        assertTrue(Arrays.stream(hot).allMatch(b -> b >= 0 && b < 112));
        assertArrayEquals(hot, ReadMixScenario.hotSet(112, 64, 13));
        assertFalse(Arrays.equals(hot, ReadMixScenario.hotSet(112, 64, 14)));
    }
}
