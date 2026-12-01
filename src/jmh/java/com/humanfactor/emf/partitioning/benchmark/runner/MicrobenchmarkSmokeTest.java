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

        // Smoke: 1 fork, 2 measured iterations (the warmup iteration is not recorded), every experiment in
        // all three modes, and the monolith at both heaps.
        Set<String> expected = new java.util.TreeSet<>();
        for (String mode : List.of("monolith", "hand-split", "tessera")) {
            expected.add("small-update|" + mode + "|update_save_time|equal");
            expected.add("reference-hop|" + mode + "|containment_hop_time|equal");
            expected.add("reference-hop|" + mode + "|cross_reference_time|equal");
        }
        expected.add("small-update|monolith|update_save_time|large");
        expected.add("reference-hop|monolith|containment_hop_time|large");
        expected.add("reference-hop|monolith|cross_reference_time|large");
        assertEquals(expected, rows.stream().map(r -> r.experiment() + "|" + r.mode() + "|" + r.metric() + "|"
                + r.heapSeries()).collect(Collectors.toCollection(java.util.TreeSet::new)));
        for (String experiment : List.of("small-update", "reference-hop")) {
            assertEquals(Set.of("monolith", "hand-split", "tessera"), rows.stream()
                    .filter(r -> r.experiment().equals(experiment)).map(MeasurementRow::mode)
                    .collect(Collectors.toSet()), experiment + ": rows from every mode");
        }
        assertEquals(expected.size() * 2, rows.size());
        long size = rows.get(0).modelSizeObjects();
        for (MeasurementRow row : rows) {
            assertEquals(1, row.fork(), row.toString());
            assertTrue(row.iteration() == 1 || row.iteration() == 2, row.toString());
            assertEquals("ns/op", row.unit(), row.toString());
            assertTrue(row.value() > 0, row.toString());
            assertEquals(size, row.modelSizeObjects(), "one model size: " + row);
            assertEquals("sharded", row.hubPolicy(), row.toString());
            assertEquals("medium", row.locality(), row.toString());
        }
        assertTrue(Math.abs(size - 500) <= 60, "about 500 objects: " + size);

        List<String> summary = Files.readAllLines(run.resolve("summary.csv"), StandardCharsets.UTF_8);
        assertEquals(expected.size() + 1, summary.size(), "one summary row per configuration and metric");
        for (List<String> cells : Csv.read(run.resolve("summary.csv"))) {
            assertEquals("2", cells.get(7), "two measured iterations pooled");
        }

        String environment = Files.readString(run.resolve("environment.json"));
        assertTrue(environment.contains("\"fork_flags_consistent\": true"), environment);
        assertTrue(environment.contains("\"xmx\": \"256m\"") && environment.contains("\"xmx\": \"512m\""),
                "the equal and the large heap: " + environment);
        assertTrue(environment.contains("\"small-update\"") && environment.contains("\"reference-hop\""), environment);
    }
}
