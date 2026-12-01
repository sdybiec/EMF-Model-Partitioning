// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
                + "hub_policy,objects_per_partition,implementation,eviction_budget_unit,working_set,change_kind", lines.get(0));
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(run.resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }
        assertEquals(result.measurementRows(), rows.size());
        assertEquals(Set.of("monolith", "tessera", "hand-split"), rows.stream().map(MeasurementRow::mode).collect(Collectors.toSet()));
        assertEquals(Set.of("root", "sharded"), rows.stream().map(MeasurementRow::hubPolicy).collect(Collectors.toSet()));
        // 5 branches of 89 objects; ROOT adds 20 shared writers to the root, SHARDED a region of 1 + 20.
        Map<String, Long> sizes = Map.of("root", 466L, "sharded", 467L);
        for (String mode : List.of("monolith", "tessera", "hand-split")) {
            List<MeasurementRow> forMode = rows.stream().filter(r -> r.mode().equals(mode)).toList();
            Set<String> metrics = forMode.stream().map(MeasurementRow::metric).collect(Collectors.toSet());
            assertTrue(metrics.containsAll(Set.of("open_first_access_time", "heap_used_before", "heap_used_after",
                    "heap_retained_delta", "gc_pause_count", "gc_pause_time")), mode + ": " + metrics);
            Integer perPartition = mode.equals("monolith") ? null : 89;
            assertTrue(forMode.stream().allMatch(r -> r.experiment().equals("cold-start") && r.fork() == 1
                    && r.iteration() == 1 && r.modelSizeObjects() == sizes.get(r.hubPolicy())
                    && r.evictionBudget() == null && r.evictionBudgetUnit() == null
                    && r.implementation().equals("dynamic")
                    && java.util.Objects.equals(r.objectsPerPartition(), perPartition)), mode);
            double openNanos = forMode.stream().filter(r -> r.metric().equals("open_first_access_time"))
                    .findFirst().orElseThrow().value();
            assertTrue(openNanos > 0, mode + " open time " + openNanos);
        }

        // summary.csv: one row per configuration and metric, with the agreed statistics.
        List<String> summary = Files.readAllLines(run.resolve("summary.csv"), StandardCharsets.UTF_8);
        assertEquals("experiment,mode,model_size_objects,granularity,eviction_budget,metric,unit,count,median,"
                + "p25,p75,min,max,ci95_low,ci95_high,hub_policy,objects_per_partition,implementation,eviction_budget_unit,"
                + "working_set,change_kind",
                summary.get(0));
        long groups = rows.stream().map(r -> r.mode() + "|" + r.hubPolicy() + "|" + r.metric()).distinct().count();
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
        assertEquals("256m", jvm.get("xmx"));
        assertEquals("256m", jvm.get("xms"));
        assertEquals("G1", jvm.get("gc"));
        assertEquals(Boolean.TRUE, jvm.get("fork_flags_consistent"));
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
            // Cold random read: the monolith holds its one resource; Tessera at most its budget of 4.
            List<MeasurementRow> coldRead = rows.stream()
                    .filter(r -> r.experiment().equals("cold-random-read") && r.hubPolicy().equals(hub)).toList();
            assertEquals(Set.of("monolith", "tessera", "hand-split"), coldRead.stream().map(MeasurementRow::mode).collect(Collectors.toSet()));
            assertTrue(coldRead.stream().map(MeasurementRow::metric).collect(Collectors.toSet())
                    .containsAll(Set.of("open_time", "read_time", "open_read_time", "resident_resources", "heap_retained_delta")));
            assertEquals(1.0, value(coldRead, "monolith", "none", null, null, "resident_resources"));
            for (String split : SPLIT_MODES) {
                double resident = value(coldRead, split, "branch", 89, 4, "resident_resources");
                assertTrue(resident >= 1 && resident <= 4, split + " " + hub + " resident " + resident);
            }
            assertTrue(coldRead.stream().filter(r -> !r.mode().equals("monolith"))
                    .allMatch(r -> "partitions".equals(r.evictionBudgetUnit())), "a count budget");

            // Eviction budget: residency never exceeds the budget, except that the partition being read
            // stays while it is read: at B = 1, the root and that partition.
            List<MeasurementRow> budget = rows.stream()
                    .filter(r -> r.experiment().equals("eviction-budget") && r.hubPolicy().equals(hub)).toList();
            for (String split : SPLIT_MODES) {
                for (int b : List.of(1, 4)) {
                    double held = value(budget, split, "branch", 89, b, "resident_resources");
                    assertTrue(held >= 1 && held <= Math.max(b, 2), split + " " + hub + " budget " + b + " held " + held);
                    assertTrue(value(budget, split, "branch", 89, b, "read_time") > 0);
                }
            }
        }

        // Partition-size sweep at about 1,000 objects: files per level are the root, the writer regions
        // (SHARDED: one per 16 branches), a partition per branch, and at the book level one per book.
        // The read phase runs under one byte budget, 32 KiB, at every level.
        int bytes = 32 * 1024;
        List<MeasurementRow> sweep = rows.stream().filter(r -> r.experiment().equals("partition-size-sweep")).toList();
        Map<String, Map<Integer, Double>> files = Map.of(
                "root", Map.of(10, 1 + 98.0, 100, 1 + 10.0, 1, 1 + 11 + 440.0),
                "sharded", Map.of(10, 1 + 6 + 87.0, 100, 1 + 1 + 10.0, 1, 1 + 1 + 11 + 440.0));
        for (String hub : List.of("root", "sharded")) {
            List<MeasurementRow> forHub = sweep.stream().filter(r -> r.hubPolicy().equals(hub)).toList();
            assertEquals(1.0, value(forHub, "monolith", "none", null, null, "xmi_files"));
            for (String split : SPLIT_MODES) { // the hand-split lays out the same files as Tessera
                files.get(hub).forEach((perPartition, expected) -> {
                    String granularity = perPartition == 1 ? "book" : "branch";
                    String cell = split + " " + hub + " s=" + perPartition;
                    assertEquals(expected, value(forHub, split, granularity, perPartition, null, "xmi_files"), cell);
                    assertTrue(value(forHub, split, granularity, perPartition, null, "persist_time") > 0, cell);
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

        // Update and save: the monolith rewrites its one file; the hand-split writes the changed branch only;
        // Tessera writes it and its sidecars. Every change kind ran in every mode.
        List<MeasurementRow> updates = rows.stream().filter(r -> r.experiment().equals("update-save")).toList();
        assertEquals(Set.of("A", "S"), updates.stream().map(MeasurementRow::changeKind).collect(Collectors.toSet()));
        for (MeasurementRow r : updates) {
            if (r.metric().equals("files_written")) {
                assertTrue(r.mode().equals("tessera") ? r.value() >= 1 : r.value() == 1, r.toString());
            }
        }
        double monolithBytes = updates.stream().filter(r -> r.mode().equals("monolith") && r.metric().equals("bytes_written"))
                .mapToDouble(MeasurementRow::value).min().orElseThrow();
        assertTrue(updates.stream().filter(r -> r.mode().equals("hand-split") && r.metric().equals("bytes_written"))
                .allMatch(r -> r.value() < monolithBytes), "one branch is smaller than the whole model");

        long groups = rows.stream().map(r -> r.experiment() + "|" + r.mode() + "|" + r.modelSizeObjects() + "|"
                + r.granularity() + "|" + r.evictionBudget() + "|" + r.hubPolicy() + "|" + r.objectsPerPartition()
                + "|" + r.workingSet() + "|" + r.changeKind() + "|" + r.metric()).distinct().count();
        assertEquals(groups, Files.readAllLines(run.resolve("summary.csv")).size() - 1);
    }

    private static final List<String> SPLIT_MODES = List.of("tessera", "hand-split");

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
