// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.benchmark.WorkloadAccess;

/**
 * Runs the experiment runner's smoke profile end to end (forked prepare and measurement JVMs) and
 * checks the three outputs, so CI catches a broken runner. Writes only under a temp directory.
 */
class ExperimentRunnerSmokeTest {

    @Test
    void smokeProfileWritesMeasurementsSummaryAndEnvironment(@TempDir Path temp) throws Exception {
        // Only the scenario: with -Pjmh the microbenchmarks are on the class path too, and have their own test.
        ExperimentRunner.Result result = ExperimentRunner.run(ExperimentRunner.Options.of(Profile.SMOKE)
                .withExperiments(List.of("cold-start")).withOut(temp.resolve("raw")).withWork(temp.resolve("work")));

        assertEquals(0, result.failures(), "failed forks: " + Files.readString(result.runDirectory().resolve("failures.csv")));
        Path run = result.runDirectory();
        assertTrue(run.getFileName().toString().matches("\\d{4}-\\d{2}-\\d{2}-.+"), run.toString());

        // measurements.csv: the agreed columns, both modes and hub policies, every measured iteration's metrics.
        List<String> lines = Files.readAllLines(run.resolve("measurements.csv"), StandardCharsets.UTF_8);
        assertEquals(String.join(",", MeasurementRow.HEADER), lines.get(0));
        assertEquals("experiment,mode,model_size_objects,granularity,eviction_budget,fork,iteration,metric,value,unit,"
                + "hub_policy,objects_per_partition,implementation,eviction_budget_unit,working_set,change_kind,"
                + "access_distribution,locality,heap_series,session_history,application_held,variant,access_mode,"
                + "changes,session", lines.get(0));
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(run.resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }
        assertEquals(result.measurementRows(), rows.size());
        assertEquals(Set.of("monolith", "tessera", "hand-split"), rows.stream().map(MeasurementRow::mode).collect(Collectors.toSet()));
        assertEquals(Set.of("root", "sharded"), rows.stream().map(MeasurementRow::hubPolicy).collect(Collectors.toSet()));
        // Plain access, and EMF Transaction too where it is on the class path (-Pemf-transaction).
        assertEquals(Set.copyOf(WorkloadAccess.modes(Profile.SMOKE)),
                rows.stream().map(MeasurementRow::accessMode).collect(Collectors.toSet()));
        // 5 branches of 89 objects; ROOT adds 20 shared writers to the root, SHARDED a region of 1 + 20.
        Map<String, Long> sizes = Map.of("root", 466L, "sharded", 467L);
        for (String mode : List.of("monolith", "tessera", "hand-split")) {
            List<MeasurementRow> forMode = rows.stream().filter(r -> r.mode().equals(mode)).toList();
            Set<String> metrics = forMode.stream().map(MeasurementRow::metric).collect(Collectors.toSet());
            assertTrue(metrics.containsAll(Set.of("open_first_access_time", "heap_used_before", "heap_used_after",
                    "heap_retained_delta", "heap_peak", "gc_pause_count", "gc_pause_time", "resources_loaded",
                    "intra_partition_reference_share")), mode + ": " + metrics);
            // The monolith loads its one file; a split mode the root and the branch read.
            assertTrue(forMode.stream().filter(r -> r.metric().equals("resources_loaded"))
                    .allMatch(r -> r.value() == (mode.equals("monolith") ? 1 : 2)), mode + " resources loaded");
            // The peak is at least the settled heap after the open.
            assertTrue(value(forMode, "heap_peak") >= value(forMode, "heap_used_before"), mode + " peak");
            assertEquals(mode.equals("monolith") ? Set.of("equal", "large") : Set.of("equal"),
                    forMode.stream().map(MeasurementRow::heapSeries).collect(Collectors.toSet()), mode + " heap series");
            Integer perPartition = mode.equals("monolith") ? null : 89;
            assertTrue(forMode.stream().allMatch(r -> r.experiment().equals("cold-start") && r.fork() == 1
                    && r.iteration() == 1 && r.modelSizeObjects() == sizes.get(r.hubPolicy())
                    && r.evictionBudget() == null && r.evictionBudgetUnit() == null
                    && r.implementation().equals("dynamic") && "medium".equals(r.locality())
                    && r.accessDistribution() == null
                    && java.util.Objects.equals(r.objectsPerPartition(), perPartition)), mode);
            double openNanos = forMode.stream().filter(r -> r.metric().equals("open_first_access_time"))
                    .findFirst().orElseThrow().value();
            assertTrue(openNanos > 0, mode + " open time " + openNanos);
        }

        // summary.csv: one row per configuration and metric, with the agreed statistics.
        List<String> summary = Files.readAllLines(run.resolve("summary.csv"), StandardCharsets.UTF_8);
        assertEquals("experiment,mode,model_size_objects,granularity,eviction_budget,metric,unit,count,median,"
                + "p25,p75,min,max,ci95_low,ci95_high,hub_policy,objects_per_partition,implementation,eviction_budget_unit,"
                + "working_set,change_kind,access_distribution,locality,heap_series,session_history,application_held,variant,"
                + "access_mode,changes,session", summary.get(0));
        long groups = rows.stream().map(r -> r.mode() + "|" + r.hubPolicy() + "|" + r.metric() + "|" + r.heapSeries()
                + "|" + r.accessMode()).distinct().count();
        assertEquals(groups, summary.size() - 1);
        for (List<String> cells : Csv.read(run.resolve("summary.csv"))) {
            assertEquals("1", cells.get(7), "one fork, one iteration");
            assertEquals(cells.get(8), cells.get(13), "with one value the CI is that value");
        }

        // environment.json: valid JSON carrying the run metadata.
        Map<String, Object> environment = asObject(new JsonReader(Files.readString(run.resolve("environment.json"))).value());
        assertTrue(environment.keySet().containsAll(Set.of("run_id", "profile", "start_time", "end_time", "git", "seeds",
                "jdk", "jvm", "host", "storage", "software", "memory_method", "runner")), environment.keySet().toString());
        assertEquals("smoke", environment.get("profile"));
        assertTrue(asObject(environment.get("git")).containsKey("commit"));
        assertTrue(asObject(environment.get("git")).containsKey("dirty"));
        Map<String, Object> jvm = asObject(environment.get("jvm"));
        Map<String, Object> equal = asObject(jvm.get("equal"));
        assertEquals("256m", equal.get("xmx"));
        assertEquals("256m", equal.get("xms"));
        assertEquals("G1", equal.get("gc"));
        assertEquals(Boolean.TRUE, equal.get("fork_flags_consistent"));
        Map<String, Object> large = asObject(jvm.get("large"));
        assertEquals("512m", large.get("xmx"));
        assertEquals(Boolean.TRUE, large.get("fork_flags_consistent"));
        assertEquals("large", jvm.get("prepare_series"));
        Map<String, Object> host = asObject(environment.get("host"));
        assertTrue(host.keySet().containsAll(Set.of("cpu_model", "logical_processors", "total_memory_bytes",
                "os_name", "os_version")));
        assertFalse(asObject(asObject(environment.get("software")).get("emf")).isEmpty());
        assertFalse(String.valueOf(asObject(environment.get("software")).get("tessera_version")).isBlank());
        assertTrue(asObject(environment.get("seeds")).containsKey("run"));

        assertTrue(Files.exists(run.resolve("failures.csv")));
        assertEquals(5, Files.readAllLines(run.resolve("sha256.csv")).size(), "header + 4 files");
    }

    /**
     * The other scenarios (cold random read, partition-size sweep, eviction budget) in one smoke run:
     * every configuration ran under both hub policies, and the facts the smoke models fix hold, such as
     * file counts per partition size and residency within the eviction budget.
     */
    @Test
    void scenariosRunInTheSmokeProfile(@TempDir Path temp) throws Exception {
        ExperimentRunner.Result result = ExperimentRunner.run(ExperimentRunner.Options.of(Profile.SMOKE)
                .withExperiments(List.of("cold-random-read", "partition-size-sweep", "eviction-budget", "read-mix",
                        "update-save"))
                .withOut(temp.resolve("raw")).withWork(temp.resolve("work")));
        Path run = result.runDirectory();
        assertEquals(0, result.failures(), Files.readString(run.resolve("failures.csv")));
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(run.resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }

        for (String hub : List.of("root", "sharded")) {
            // Cold random read: the monolith holds its one resource; Tessera at most its budget of 4. Both
            // access distributions ran, over a hot set of W = 64 (here every one of the model's branches).
            List<MeasurementRow> coldRead = rows.stream()
                    .filter(r -> r.experiment().equals("cold-random-read") && r.hubPolicy().equals(hub)
                            && r.heapSeries().equals("equal")).toList();
            assertEquals(Set.of("monolith", "tessera", "hand-split"), coldRead.stream().map(MeasurementRow::mode).collect(Collectors.toSet()));
            assertEquals(Set.of("uniform", "zipf"), coldRead.stream().map(MeasurementRow::accessDistribution)
                    .collect(Collectors.toSet()));
            assertTrue(coldRead.stream().allMatch(r -> r.workingSet() == 64), "W = 64");
            assertTrue(coldRead.stream().map(MeasurementRow::metric).collect(Collectors.toSet())
                    .containsAll(Set.of("open_time", "read_time", "open_read_time", "read_latency_p50", "read_latency_p95",
                            "read_latency_p99", "read_latency_max", "resources_loaded", "resources_reloaded",
                            "resources_unloaded", "heap_peak", "resident_resources", "heap_retained_delta",
                            "intra_partition_reference_share")));
            assertTrue(coldRead.stream().filter(r -> r.metric().equals("intra_partition_reference_share"))
                    .allMatch(r -> r.value() > 0.5 && r.value() < 1), "medium locality keeps most references inside");
            assertEquals(1.0, value(coldRead, "monolith", "none", null, null, "resident_resources"));
            for (String split : SPLIT_MODES) {
                double resident = value(coldRead, split, "branch", 89, 4, "resident_resources");
                assertTrue(resident >= 1 && resident <= 4, split + " " + hub + " resident " + resident);
            }
            assertTrue(coldRead.stream().filter(r -> !r.mode().equals("monolith"))
                    .allMatch(r -> "partitions".equals(r.evictionBudgetUnit())), "a count budget");

            // Eviction budget: residency never exceeds the budget, except that the partition being read and
            // the one read before it stay: at B = 1, the root and those two.
            List<MeasurementRow> budget = rows.stream()
                    .filter(r -> r.experiment().equals("eviction-budget") && r.hubPolicy().equals(hub)
                            && r.heapSeries().equals("equal")).toList();
            for (String split : SPLIT_MODES) {
                for (int b : List.of(1)) {
                    double held = value(budget, split, "branch", 89, b, "resident_resources");
                    assertTrue(held >= 1 && held <= b + 2, split + " " + hub + " budget " + b + " held " + held);
                    assertTrue(value(budget, split, "branch", 89, b, "read_time") > 0);
                }
                // B = 1 reloads; B = all partitions loads each partition once.
                assertTrue(value(budget, split, "branch", 89, 1, "resources_reloaded") > 0, split + " " + hub + " B=1");
                int all = budget.stream().map(MeasurementRow::evictionBudget).filter(java.util.Objects::nonNull)
                        .max(Integer::compare).orElseThrow();
                assertEquals(0.0, value(budget, split, "branch", 89, all, "resources_reloaded"), split + " " + hub + " B=all");
            }
            // The monolith, opened before the counting starts, loads nothing more while it reads.
            assertEquals(0.0, value(budget, "monolith", "none", null, null, "resources_loaded"), "the monolith reference");
        }

        // Partition-size sweep at about 1,000 objects: files per level are the root, the writer regions
        // (SHARDED: one per 16 branches), a partition per branch, and at the book level one per book.
        // The read phase runs under one byte budget, 32 KiB, at every level.
        int bytes = 32 * 1024;
        List<MeasurementRow> sweep = rows.stream().filter(r -> r.experiment().equals("partition-size-sweep")).toList();
        Map<String, Map<Integer, Double>> files = Map.of(
                "root", Map.of(10, 1 + 98.0, 89, 1 + 11.0, 1, 1 + 11 + 440.0),
                "sharded", Map.of(10, 1 + 6 + 87.0, 89, 1 + 1 + 11.0, 1, 1 + 1 + 11 + 440.0));
        for (String hub : List.of("root", "sharded")) {
            List<MeasurementRow> forHub = sweep.stream().filter(r -> r.hubPolicy().equals(hub)
                    && r.heapSeries().equals("equal")).toList();
            assertEquals(1.0, value(forHub, "monolith", "none", null, null, "xmi_files"));
            for (String split : SPLIT_MODES) { // the hand-split lays out the same files as Tessera
                files.get(hub).forEach((perPartition, expected) -> {
                    String granularity = perPartition == 1 ? "book" : "branch";
                    String cell = split + " " + hub + " s=" + perPartition;
                    assertEquals(expected, value(forHub, split, granularity, perPartition, null, "xmi_files"), cell);
                    assertTrue(value(forHub, split, granularity, perPartition, null, "persist_time") > 0, cell);
                    assertTrue(value(forHub, split, granularity, perPartition, null, "heap_peak") > 0, cell);
                    assertTrue(value(forHub, split, granularity, perPartition, bytes, "read_time") > 0, cell);
                    double residentBytes = value(forHub, split, granularity, perPartition, bytes, "resident_bytes");
                    assertTrue(residentBytes > 0 && residentBytes <= bytes, cell + ": " + residentBytes);
                });
            }
            // The fixed model size: every level within a branch of the 1,000-object target.
            forHub.forEach(r -> assertTrue(Math.abs(r.modelSizeObjects() - 1_000) <= 50, r.toString()));
            forHub.stream().filter(r -> r.evictionBudget() != null)
                    .forEach(r -> assertEquals("bytes", r.evictionBudgetUnit(), r.toString()));
        }

        // Read mix: every cell ran its two measured iterations, carrying its working set, and with W = 8
        // above Tessera's budget of 4 partitions it evicted.
        List<MeasurementRow> mix = rows.stream().filter(r -> r.experiment().equals("read-mix")).toList();
        assertEquals(java.util.Set.of(1, 8), mix.stream().map(MeasurementRow::workingSet).collect(Collectors.toSet()));
        assertEquals(java.util.Set.of(1, 2), mix.stream().map(MeasurementRow::iteration).collect(Collectors.toSet()));
        assertTrue(mix.stream().filter(r -> !r.mode().equals("monolith") && r.workingSet() == 8
                && r.metric().equals("partition_unloads")).allMatch(r -> r.value() > 0), "W > B evicts");

        // Update and save: the monolith rewrites its one file; the hand-split writes the changed partitions only,
        // k of them, or for O three (the book's, the new author's and the shared writer's, in the root or a region);
        // Tessera writes those and its sidecars. Every change kind ran in every mode, at k = 1 in a cold-open session,
        // and A at k = 2 there and in the build session too.
        List<MeasurementRow> updates = rows.stream().filter(r -> r.experiment().equals("update-save")).toList();
        assertEquals(Set.of("A", "X", "O", "S"), updates.stream().map(MeasurementRow::changeKind)
                .collect(Collectors.toSet()));
        assertEquals(Set.of("A1cold_open", "X1cold_open", "O1cold_open", "S1cold_open", "A2cold_open",
                        "A1build_session", "A2build_session"),
                updates.stream().map(r -> r.changeKind() + r.changes() + r.session()).collect(Collectors.toSet()));
        assertTrue(updates.stream().filter(r -> r.session().equals("build_session"))
                .allMatch(r -> r.accessMode().equals("plain")), "the build session with plain access only");
        for (MeasurementRow r : updates) {
            if (r.metric().equals("files_written")) {
                double partitions = r.changeKind().equals("O") ? 3 * r.changes() : r.changes();
                assertTrue(switch (r.mode()) {
                    case "monolith" -> r.value() == 1;
                    case "hand-split" -> r.value() == partitions;
                    default -> r.value() >= partitions;
                }, r.toString());
            }
        }
        double monolithBytes = updates.stream().filter(r -> r.mode().equals("monolith") && r.metric().equals("bytes_written"))
                .mapToDouble(MeasurementRow::value).min().orElseThrow();
        assertTrue(updates.stream().filter(r -> r.mode().equals("hand-split") && r.metric().equals("bytes_written"))
                .allMatch(r -> r.value() < monolithBytes), "one branch is smaller than the whole model");
        // The logical change is the same objects in every mode, so the same size; writing it costs more. (In the build
        // session, A's title changes back and forth, so each iteration has a size of its own.)
        Map<String, Set<Double>> logical = updates.stream().filter(r -> r.metric().equals("logical_bytes_changed"))
                .collect(Collectors.groupingBy(r -> r.changeKind() + r.changes() + r.session() + r.hubPolicy()
                        + r.iteration(), Collectors.mapping(MeasurementRow::value, Collectors.toSet())));
        logical.forEach((cell, sizes) -> {
            assertEquals(1, sizes.size(), cell + ": one logical size across modes: " + sizes);
            assertTrue(sizes.iterator().next() > 20, cell + ": " + sizes);
        });
        assertTrue(updates.stream().filter(r -> r.metric().equals("write_amplification")).allMatch(r -> r.value() > 1));
        assertTrue(updates.stream().filter(r -> r.metric().equals("sidecar_bytes_written") && !r.mode().equals("tessera"))
                .allMatch(r -> r.value() == 0), "only Tessera writes sidecars");
        assertTrue(updates.stream().anyMatch(r -> r.metric().equals("files_deleted")));

        // Every experiment produced rows in every mode, and the monolith in both heap series.
        for (String experiment : List.of("cold-random-read", "partition-size-sweep", "eviction-budget", "read-mix",
                "update-save")) {
            List<MeasurementRow> forExperiment = rows.stream().filter(r -> r.experiment().equals(experiment)).toList();
            assertEquals(Set.of("monolith", "tessera", "hand-split"), forExperiment.stream().map(MeasurementRow::mode)
                    .collect(Collectors.toSet()), experiment + ": rows from every mode");
            assertEquals(Set.of("equal", "large"), forExperiment.stream().filter(r -> r.mode().equals("monolith"))
                    .map(MeasurementRow::heapSeries).collect(Collectors.toSet()), experiment + ": the monolith at both heaps");
        }

        long groups = rows.stream().map(r -> r.experiment() + "|" + r.mode() + "|" + r.modelSizeObjects() + "|"
                + r.granularity() + "|" + r.evictionBudget() + "|" + r.hubPolicy() + "|" + r.objectsPerPartition()
                + "|" + r.workingSet() + "|" + r.changeKind() + "|" + r.accessDistribution() + "|" + r.locality()
                + "|" + r.heapSeries() + "|" + r.accessMode() + "|" + r.changes() + "|" + r.session() + "|"
                + r.metric()).distinct().count();
        assertEquals(groups, Files.readAllLines(run.resolve("summary.csv")).size() - 1);
    }

    /**
     * The fan-out traversal and the full traversal in one smoke run: every mode visits the same objects, and the same
     * writers' books in the same partitions, and the split modes walk the whole model under their budget of 4,
     * evicting as they go.
     */
    @Test
    void traversalsVisitTheSameObjectsInEveryMode(@TempDir Path temp) throws Exception {
        ExperimentRunner.Result result = ExperimentRunner.run(ExperimentRunner.Options.of(Profile.SMOKE)
                .withExperiments(List.of("fan-out", "full-traversal"))
                .withOut(temp.resolve("raw")).withWork(temp.resolve("work")));
        Path run = result.runDirectory();
        assertEquals(0, result.failures(), Files.readString(run.resolve("failures.csv")));
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(run.resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }
        for (String experiment : List.of("fan-out", "full-traversal")) {
            List<MeasurementRow> forExperiment = rows.stream().filter(r -> r.experiment().equals(experiment)).toList();
            assertEquals(Set.of("monolith", "tessera", "hand-split"), forExperiment.stream().map(MeasurementRow::mode)
                    .collect(Collectors.toSet()), experiment + ": rows from every mode");
            assertEquals(Set.of("equal", "large"), forExperiment.stream().filter(r -> r.mode().equals("monolith"))
                    .map(MeasurementRow::heapSeries).collect(Collectors.toSet()), experiment + ": the monolith at both heaps");
        }
        Map<String, List<MeasurementRow>> cells = rows.stream()
                .collect(Collectors.groupingBy(r -> r.experiment() + "|" + r.hubPolicy() + "|" + r.accessMode()));
        for (Map.Entry<String, List<MeasurementRow>> cell : cells.entrySet()) {
            List<MeasurementRow> forCell = cell.getValue();
            if (cell.getKey().startsWith("full-traversal")) {
                long size = forCell.get(0).modelSizeObjects();
                assertEquals(Set.of(size - 1.0), metric(forCell, "objects_visited"),
                        cell.getKey() + ": every object under the root, once, in every mode");
                for (String split : SPLIT_MODES) {
                    assertTrue(value(forCell, split, "branch", 89, 4, "partition_unloads") > 0, split + " evicted");
                    double resident = value(forCell, split, "branch", 89, 4, "resident_resources");
                    assertTrue(resident >= 1 && resident <= 4 + 2, split + " " + cell.getKey() + " resident " + resident);
                    assertTrue(value(forCell, split, "branch", 89, 4, "heap_peak") > 0);
                }
            } else {
                Set<Double> books = metric(forCell, "books_visited");
                assertEquals(1, books.size(), cell.getKey() + ": the same books in every mode: " + books);
                assertTrue(books.iterator().next() > 0, cell.getKey());
                assertEquals(1.0, value(forCell, "monolith", "none", null, null, "partitions_touched"));
                assertEquals(value(forCell, "tessera", "branch", 89, 4, "partitions_touched"),
                        value(forCell, "hand-split", "branch", 89, 4, "partitions_touched"),
                        cell.getKey() + ": the same partitions in both split modes");
                assertTrue(value(forCell, "tessera", "branch", 89, 4, "partitions_touched") > 1,
                        cell.getKey() + ": a shared writer's books span partitions");
            }
        }
    }

    private static Set<Double> metric(List<MeasurementRow> rows, String metric) {
        return rows.stream().filter(r -> r.metric().equals(metric)).map(MeasurementRow::value).collect(Collectors.toSet());
    }

    /** The heap breakdown's terms must sum to the settled used heap within this share of it. */
    static final double BREAKDOWN_TOLERANCE = 0.10;

    /**
     * Workstream 4's heap breakdown in the smoke profile: Tessera and the hand-split each emit every term,
     * sub-term and the residual at every checkpoint, and M_runtime + M_metadata + M_resident +
     * M_application is within {@value #BREAKDOWN_TOLERANCE} of the settled used heap (the residual).
     */
    @Test
    void heapBreakdownTermsSumToTheSettledHeap(@TempDir Path temp) throws Exception {
        ExperimentRunner.Result result = ExperimentRunner.run(ExperimentRunner.Options.of(Profile.SMOKE)
                .withExperiments(List.of("heap-breakdown"))
                .withOut(temp.resolve("raw")).withWork(temp.resolve("work")));
        Path run = result.runDirectory();
        assertEquals(0, result.failures(), Files.readString(run.resolve("failures.csv")));
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(run.resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }
        assertEquals(Set.of("tessera", "hand-split"), rows.stream().map(MeasurementRow::mode).collect(Collectors.toSet()));
        assertEquals(Set.of("large"), rows.stream().map(MeasurementRow::heapSeries).collect(Collectors.toSet()));

        Map<String, List<MeasurementRow>> forks = rows.stream().collect(Collectors.groupingBy(r -> r.mode() + "|"
                + r.hubPolicy() + "|" + r.applicationHeld() + "|" + r.objectsPerPartition() + "|" + r.accessMode()
                + "|" + r.fork()));
        assertEquals((2 * 2 * 2 + 2 * 2) * WorkloadAccess.modes(Profile.SMOKE).size(), forks.size(), "two modes and two"
                + " hub policies at 89 objects a partition with R = 0 and 50, and at 10 objects a partition with R = 0,"
                + " in each access mode: " + forks.keySet());
        // The partition-size factor holds the working set in objects: 18 partitions of 10 against 2 of 89.
        assertEquals(Set.of(2, 18), rows.stream().map(MeasurementRow::workingSet).collect(Collectors.toSet()));
        assertTrue(rows.stream().filter(r -> r.objectsPerPartition() == 10).allMatch(r -> r.workingSet() == 18
                && r.applicationHeld() == 0), "s = 10 runs at W = 18 and R = 0");
        forks.forEach((cell, fork) -> {
            Map<String, Double> m = fork.stream().collect(Collectors.toMap(MeasurementRow::metric, MeasurementRow::value));
            double runtime = m.get("M_runtime");
            assertTrue(runtime > 0, cell);
            for (String at : List.of("@cold", "@touched", "@evicted")) {
                for (String metric : List.of("heap_used", "M_metadata", "M_resident", "M_application", "M_residual",
                        "M_resident.objects", "M_resident.stubs", "M_resident.evicted_subtree", "stubs", "dump_live",
                        "dump_intern_pools")) {
                    assertTrue(m.containsKey(metric + at), cell + ": " + metric + at + " in " + m.keySet());
                }
                double used = m.get("heap_used" + at);
                double sum = runtime + m.get("M_metadata" + at) + m.get("M_resident" + at) + m.get("M_application" + at);
                assertEquals(used - sum, m.get("M_residual" + at), 1, cell + at + ": the residual is the difference");
                assertTrue(Math.abs(used - sum) <= BREAKDOWN_TOLERANCE * used, cell + at + ": terms " + sum
                        + " against settled heap " + used);
                assertTrue(m.get("M_metadata" + at) > 0 && m.get("M_resident" + at) > 0, cell + at);
                assertTrue(m.get("stubs" + at) > 0 && m.get("M_resident.stubs" + at) > 0, cell + at + ": the root's stubs");
                assertTrue(m.keySet().stream().anyMatch(k -> k.startsWith("M_metadata.") && k.endsWith(at)), cell + at);
            }
            // The touched branches are resident at "touched".
            assertTrue(m.get("M_resident@touched") > m.get("M_resident@cold"), cell);
        });
    }

    /**
     * A fork that runs out of heap is a result, not a lost row: with an equal heap too small for the
     * monolith (4 MiB, too small for any mode), its forks are recorded in failures.csv with the mode,
     * size, heap series, -Xmx and {@code OutOfMemoryError}, while the monolith's large-heap series still
     * completes.
     */
    @Test
    void anOutOfMemoryForkIsRecordedWithItsHeap(@TempDir Path temp) throws Exception {
        ExperimentRunner.Result result = ExperimentRunner.run(ExperimentRunner.Options.of(Profile.SMOKE)
                .withExperiments(List.of("cold-start"))
                .withJvmArgs(List.of("-Xms4m", "-Xmx4m", "-XX:+UseSerialGC", "-XX:+ExitOnOutOfMemoryError"))
                .withOut(temp.resolve("raw")).withWork(temp.resolve("work")));
        Path run = result.runDirectory();
        List<List<String>> failures = Csv.read(run.resolve("failures.csv"));
        List<String> header = List.of(Files.readAllLines(run.resolve("failures.csv"), StandardCharsets.UTF_8).get(0)
                .split(","));
        assertEquals(ExperimentRunner.FAILURE_HEADER, header);
        List<List<String>> monolithFailures = failures.stream().filter(f -> f.get(1).equals("monolith")).toList();
        assertFalse(monolithFailures.isEmpty(), "the monolith cannot open in 4 MiB: " + failures);
        for (List<String> failure : monolithFailures) {
            assertEquals("measure", failure.get(6));
            assertEquals("equal", failure.get(header.indexOf("heap_series")));
            assertEquals("4", failure.get(header.indexOf("xmx_mb")));
            assertEquals("OutOfMemoryError", failure.get(header.indexOf("error_class")), failure.toString());
        }
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(run.resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }
        assertTrue(rows.stream().anyMatch(r -> r.mode().equals("monolith") && r.heapSeries().equals("large")),
                "the large-heap series completes");
    }

    /**
     * {@code --parallel} runs the forks of an experiment that times nothing several at once, and records every
     * fork's rows as a run of one at a time would: here the exhaustive sequences, every cell at depth 1.
     */
    @Test
    void parallelForksOfTheExhaustiveSequencesRecordEveryCell(@TempDir Path temp) throws Exception {
        ExperimentRunner.Result result = ExperimentRunner.run(ExperimentRunner.Options.of(Profile.SMOKE)
                .withExperiments(List.of("exhaustive")).withParallel(4)
                .withOut(temp.resolve("raw")).withWork(temp.resolve("work")));
        assertEquals(0, result.failures(), "failed forks: " + Files.readString(result.runDirectory().resolve("failures.csv")));
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(result.runDirectory().resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }
        List<MeasurementRow> divergences = rows.stream().filter(r -> r.metric().equals("divergences")).toList();
        assertEquals(new com.humanfactor.emf.partitioning.benchmark.equivalence.ExhaustiveScenario()
                .configurations(Profile.SMOKE).size(), divergences.size(), "one row a cell");
        assertTrue(divergences.stream().allMatch(r -> r.value() == 0), divergences.toString());
        assertTrue(rows.stream().anyMatch(r -> r.variant().endsWith("/emf")), "the EMF bookkeeping's cells");
        assertTrue(Files.readString(result.runDirectory().resolve("environment.json")).contains("\"parallel_forks\": 4"),
                "the run records how many forks ran at once");
    }

    /**
     * {@code --min-heap} searches each configuration's minimum heap in probe forks, and records every probe fork in
     * {@code min-heap.csv} and the heap found in {@code measurements.csv}: here cold start's smallest model, in a
     * range low enough that the monolith runs out of heap in some probes.
     */
    @Test
    void minHeapSearchesEachConfigurationsSmallestHeap(@TempDir Path temp) throws Exception {
        ExperimentRunner.Result result = ExperimentRunner.run(ExperimentRunner.Options.parse(new String[] {
                "--profile", "smoke", "--experiment", "cold-start", "--min-heap", "--min-heap-floor", "2",
                "--min-heap-ceiling", "64", "--mode", "monolith", "--mode", "tessera", "--only", "hub=sharded",
                "--only", "access_mode=plain"}).withOut(temp.resolve("raw")).withWork(temp.resolve("work")));
        Path run = result.runDirectory();
        assertEquals(0, result.failures(), Files.readString(run.resolve("failures.csv")));
        List<String> header = List.of(Files.readAllLines(run.resolve("min-heap.csv"), StandardCharsets.UTF_8).get(0)
                .split(","));
        assertEquals(ExperimentRunner.MIN_HEAP_HEADER, header);
        List<List<String>> probes = Csv.read(run.resolve("min-heap.csv"));
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(run.resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }
        List<MeasurementRow> found = rows.stream().filter(r -> r.metric().equals("min_heap")).toList();
        assertEquals(Set.of("monolith", "tessera"), found.stream().map(MeasurementRow::mode).collect(Collectors.toSet()),
                "one minimum a configuration, the monolith's heap series one: " + found);
        assertEquals(2, found.size());
        int xmx = header.indexOf("probe_xmx_mb");
        int completed = header.indexOf("completed");
        for (MeasurementRow row : found) {
            long mb = (long) (row.value() / (1024 * 1024));
            assertEquals("equal", row.heapSeries());
            List<List<String>> mine = probes.stream().filter(p -> p.get(1).equals(row.mode())).toList();
            assertTrue(mine.stream().anyMatch(p -> Long.parseLong(p.get(xmx)) == mb && p.get(completed).equals("true")),
                    "the minimum is a heap that completed: " + mine);
            assertTrue(mine.stream().filter(p -> Long.parseLong(p.get(xmx)) < mb)
                    .allMatch(p -> p.get(completed).equals("false")), "every smaller heap tried failed: " + mine);
        }
        assertTrue(probes.stream().anyMatch(p -> p.get(header.indexOf("error_class")).equals("OutOfMemoryError")),
                "some probe ran out of heap: " + probes);
        assertTrue(Files.readString(run.resolve("environment.json")).contains("\"min_heap\""));
        assertTrue(Files.readString(run.resolve("sha256.csv")).contains("min-heap.csv"));
    }

    /** A scenario whose forks dump the heap has no minimum heap to search, and the run refuses it. */
    @Test
    void minHeapRefusesTheHeapBreakdown(@TempDir Path temp) {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> ExperimentRunner.run(
                ExperimentRunner.Options.of(Profile.SMOKE).withExperiments(List.of("heap-breakdown"))
                        .withMinHeap(32, 64).withOut(temp.resolve("raw")).withWork(temp.resolve("work"))));
        assertTrue(refused.getMessage().contains("heap-breakdown has none"), refused.getMessage());
        assertFalse(Files.exists(temp.resolve("raw")), "nothing written");
    }

    /** A timed experiment's forks would load one another: {@code --parallel} refuses it before writing anything. */
    @Test
    void parallelRefusesATimedExperiment(@TempDir Path temp) {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> ExperimentRunner.run(
                ExperimentRunner.Options.of(Profile.SMOKE).withExperiments(List.of("cold-start")).withParallel(2)
                        .withOut(temp.resolve("raw")).withWork(temp.resolve("work"))));
        assertTrue(refused.getMessage().contains("cold-start is timed"), refused.getMessage());
        assertFalse(Files.exists(temp.resolve("raw")), "nothing written");
        assertEquals(3, ExperimentRunner.Options.parse(new String[] {"--profile", "smoke", "--parallel", "3"}).parallel());
        assertEquals(1, ExperimentRunner.Options.parse(new String[] {"--profile", "smoke"}).parallel());
        assertThrows(IllegalArgumentException.class,
                () -> ExperimentRunner.Options.parse(new String[] {"--profile", "smoke", "--parallel", "0"}));
    }

    @Test
    void forkFailuresAreClassified() {
        assertEquals("OutOfMemoryError", ExperimentRunner.ForkLauncher.errorClass(List.of(
                "Terminating due to java.lang.OutOfMemoryError: Java heap space")));
        assertEquals("IllegalStateException", ExperimentRunner.ForkLauncher.errorClass(List.of(
                "java.lang.IllegalStateException: boom", "\tat x.Y.z(Y.java:1)",
                "Caused by: java.io.IOException: disk")));
        assertEquals("exit", ExperimentRunner.ForkLauncher.errorClass(List.of("no output")));
        assertEquals(1024, ExperimentRunner.megabytes("1g"));
        assertEquals(12 * 1024, ExperimentRunner.megabytes("12g"));
        assertEquals(256, ExperimentRunner.megabytes("256m"));
    }

    private static final List<String> SPLIT_MODES = List.of("tessera", "hand-split");

    private static double value(List<MeasurementRow> rows, String metric) {
        return rows.stream().filter(r -> r.metric().equals(metric)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + metric)).value();
    }

    private static double value(List<MeasurementRow> rows, String mode, String granularity, Integer perPartition,
                                Integer budget, String metric) {
        return rows.stream().filter(r -> r.mode().equals(mode) && r.granularity().equals(granularity)
                        && java.util.Objects.equals(r.objectsPerPartition(), perPartition)
                        && java.util.Objects.equals(r.evictionBudget(), budget) && r.metric().equals(metric))
                .findFirst().orElseThrow(() -> new AssertionError("no " + mode + "/" + granularity + "/s="
                        + perPartition + "/" + budget + "/" + metric)).value();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Object value) {
        assertTrue(value instanceof Map, "expected a JSON object, got " + value);
        return (Map<String, Object>) value;
    }

    /** Just enough JSON to prove environment.json parses. */
    private static final class JsonReader {
        private final String text;
        private int at;

        JsonReader(String text) {
            this.text = text;
        }

        Object value() {
            skip();
            char c = text.charAt(at);
            Object value;
            if (c == '{') {
                Map<String, Object> map = new LinkedHashMap<>();
                at++;
                skip();
                if (text.charAt(at) == '}') {
                    at++;
                    return map;
                }
                do {
                    skip();
                    String key = (String) value();
                    skip();
                    expect(':');
                    map.put(key, value());
                    skip();
                } while (text.charAt(at++) == ',');
                assertEquals('}', text.charAt(at - 1));
                value = map;
            } else if (c == '[') {
                List<Object> list = new ArrayList<>();
                at++;
                skip();
                if (text.charAt(at) == ']') {
                    at++;
                    return list;
                }
                do {
                    list.add(value());
                    skip();
                } while (text.charAt(at++) == ',');
                assertEquals(']', text.charAt(at - 1));
                value = list;
            } else if (c == '"') {
                StringBuilder s = new StringBuilder();
                at++;
                while (text.charAt(at) != '"') {
                    char ch = text.charAt(at++);
                    if (ch == '\\') {
                        char escaped = text.charAt(at++);
                        s.append(switch (escaped) {
                            case 'n' -> '\n';
                            case 't' -> '\t';
                            case 'r' -> '\r';
                            case 'u' -> {
                                char u = (char) Integer.parseInt(text.substring(at, at + 4), 16);
                                at += 4;
                                yield u;
                            }
                            default -> escaped;
                        });
                    } else {
                        s.append(ch);
                    }
                }
                at++;
                value = s.toString();
            } else if (text.startsWith("true", at)) {
                at += 4;
                value = Boolean.TRUE;
            } else if (text.startsWith("false", at)) {
                at += 5;
                value = Boolean.FALSE;
            } else if (text.startsWith("null", at)) {
                at += 4;
                value = null;
            } else {
                int start = at;
                while (at < text.length() && "+-0123456789.eE".indexOf(text.charAt(at)) >= 0) {
                    at++;
                }
                assertTrue(at > start, "unexpected character '" + c + "' at " + start);
                value = Double.valueOf(text.substring(start, at));
            }
            return value;
        }

        private void expect(char c) {
            assertEquals(c, text.charAt(at), "at " + at);
            at++;
        }

        private void skip() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
        }
    }
}
