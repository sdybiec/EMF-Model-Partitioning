// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs both JMH microbenchmarks through the experiment runner's smoke profile (built only with
 * {@code -Pjmh}; CI runs it) and checks that every measured iteration of every fork became a row.
 */
class MicrobenchmarkSmokeTest {

    @Test
    void microbenchmarksRunThroughTheRunner(@TempDir Path temp) throws Exception {
        assertEquals(List.of("reference-hop", "small-update"),
                Microbenchmarks.all().stream().map(Microbenchmark::name).toList());

        ExperimentRunner.Result result = ExperimentRunner.run(ExperimentRunner.Options.of(Profile.SMOKE)
                .withExperiments(List.of("small-update", "reference-hop"))
                .withOut(temp.resolve("raw")).withWork(temp.resolve("work")));

        Path run = result.runDirectory();
        assertEquals(0, result.failures(), Files.readString(run.resolve("failures.csv")));
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(run.resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }
        assertEquals(result.measurementRows(), rows.size());

        // Smoke: 1 fork, 2 measured iterations (the warmup iteration is not recorded), both modes.
        Set<String> expected = Set.of(
                "small-update|monolith|update_save_time", "small-update|tessera|update_save_time",
                "reference-hop|monolith|containment_hop_time", "reference-hop|tessera|containment_hop_time",
                "reference-hop|monolith|cross_reference_time", "reference-hop|tessera|cross_reference_time");
        assertEquals(expected, rows.stream().map(r -> r.experiment() + "|" + r.mode() + "|" + r.metric())
                .collect(Collectors.toSet()));
        assertEquals(expected.size() * 2, rows.size());
        for (MeasurementRow row : rows) {
            assertEquals(1, row.fork(), row.toString());
            assertTrue(row.iteration() == 1 || row.iteration() == 2, row.toString());
            assertEquals("ns/op", row.unit(), row.toString());
            assertTrue(row.value() > 0, row.toString());
            assertEquals(226, row.modelSizeObjects(), row.toString());
        }

        List<String> summary = Files.readAllLines(run.resolve("summary.csv"), StandardCharsets.UTF_8);
        assertEquals(expected.size() + 1, summary.size(), "one summary row per configuration and metric");
        for (List<String> cells : Csv.read(run.resolve("summary.csv"))) {
            assertEquals("2", cells.get(7), "two measured iterations pooled");
        }

        String environment = Files.readString(run.resolve("environment.json"));
        assertTrue(environment.contains("\"fork_flags_consistent\": true"), environment);
        assertTrue(environment.contains("\"xmx\": \"256m\""), environment);
        assertTrue(environment.contains("\"small-update\"") && environment.contains("\"reference-hop\""), environment);
    }
}
