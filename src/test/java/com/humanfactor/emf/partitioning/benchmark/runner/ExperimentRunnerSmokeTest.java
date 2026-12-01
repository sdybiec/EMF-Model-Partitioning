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

        // measurements.csv: the agreed columns, both modes, every measured iteration's metrics.
        List<String> lines = Files.readAllLines(run.resolve("measurements.csv"), StandardCharsets.UTF_8);
        assertEquals(String.join(",", MeasurementRow.HEADER), lines.get(0));
        assertEquals("experiment,mode,model_size_objects,granularity,eviction_budget,fork,iteration,metric,value,unit",
                lines.get(0));
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(run.resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }
        assertEquals(result.measurementRows(), rows.size());
        assertEquals(Set.of("monolith", "tessera"), rows.stream().map(MeasurementRow::mode).collect(Collectors.toSet()));
        for (String mode : List.of("monolith", "tessera")) {
            List<MeasurementRow> forMode = rows.stream().filter(r -> r.mode().equals(mode)).toList();
            Set<String> metrics = forMode.stream().map(MeasurementRow::metric).collect(Collectors.toSet());
            assertTrue(metrics.containsAll(Set.of("open_first_access_time", "heap_used_before", "heap_used_after",
                    "heap_retained_delta", "gc_pause_count", "gc_pause_time")), mode + ": " + metrics);
            assertTrue(forMode.stream().allMatch(r -> r.experiment().equals("cold-start") && r.fork() == 1
                    && r.iteration() == 1 && r.modelSizeObjects() == 226 && r.evictionBudget() == null), mode);
            double openNanos = forMode.stream().filter(r -> r.metric().equals("open_first_access_time"))
                    .findFirst().orElseThrow().value();
            assertTrue(openNanos > 0, mode + " open time " + openNanos);
        }

        // summary.csv: one row per configuration and metric, with the agreed statistics.
        List<String> summary = Files.readAllLines(run.resolve("summary.csv"), StandardCharsets.UTF_8);
        assertEquals("experiment,mode,model_size_objects,granularity,eviction_budget,metric,unit,count,median,"
                + "p25,p75,min,max,ci95_low,ci95_high", summary.get(0));
        long groups = rows.stream().map(r -> r.mode() + "|" + r.metric()).distinct().count();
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
     * The other scenario ports (cold random read, granularity sweep, eviction budget) in one smoke run:
     * every configuration ran, and the facts the smoke model fixes hold, such as file counts per
     * granularity and residency within the eviction budget.
     */
    @Test
    void scenarioPortsRunInTheSmokeProfile(@TempDir Path temp) throws Exception {
        ExperimentRunner.Result result = ExperimentRunner.run(ExperimentRunner.Options.of(Profile.SMOKE)
                .withExperiments(List.of("cold-random-read", "granularity-sweep", "eviction-budget"))
                .withOut(temp.resolve("raw")).withWork(temp.resolve("work")));
        Path run = result.runDirectory();
        assertEquals(0, result.failures(), Files.readString(run.resolve("failures.csv")));
        List<MeasurementRow> rows = new ArrayList<>();
        for (List<String> cells : Csv.read(run.resolve("measurements.csv"))) {
            rows.add(MeasurementRow.parse(cells));
        }

        // Cold random read: the monolith holds its one resource; Tessera at most its budget of 4.
        List<MeasurementRow> coldRead = rows.stream().filter(r -> r.experiment().equals("cold-random-read")).toList();
        assertEquals(Set.of("monolith", "tessera"), coldRead.stream().map(MeasurementRow::mode).collect(Collectors.toSet()));
        assertTrue(coldRead.stream().map(MeasurementRow::metric).collect(Collectors.toSet())
                .containsAll(Set.of("open_time", "read_time", "open_read_time", "resident_resources", "heap_retained_delta")));
        assertEquals(1.0, value(coldRead, "monolith", "none", null, "resident_resources"));
        double resident = value(coldRead, "tessera", "coarse", 4, "resident_resources");
        assertTrue(resident >= 1 && resident <= 4, "resident " + resident);

        // Granularity sweep: files per granularity for 5 branches × 4 shelves × 10 books.
        List<MeasurementRow> sweep = rows.stream().filter(r -> r.experiment().equals("granularity-sweep")).toList();
        assertEquals(1.0, value(sweep, "monolith", "none", null, "xmi_files"));
        assertEquals(6.0, value(sweep, "tessera", "coarse", null, "xmi_files"), "root + 5 branches");
        assertEquals(26.0, value(sweep, "tessera", "medium", null, "xmi_files"), "+ 20 shelves");
        assertEquals(226.0, value(sweep, "tessera", "fine", null, "xmi_files"), "+ 200 books");
        for (String granularity : List.of("coarse", "medium", "fine")) {
            assertTrue(value(sweep, "tessera", granularity, null, "persist_time") > 0, granularity);
            assertTrue(value(sweep, "tessera", granularity, 4, "read_time") > 0, granularity);
            assertTrue(value(sweep, "tessera", granularity, 4, "resident_resources") <= 4, granularity);
        }

        // Eviction budget: residency never exceeds the budget.
        List<MeasurementRow> budget = rows.stream().filter(r -> r.experiment().equals("eviction-budget")).toList();
        for (int b : List.of(1, 4)) {
            double held = value(budget, "tessera", "coarse", b, "resident_resources");
            assertTrue(held >= 1 && held <= b, "budget " + b + " held " + held);
            assertTrue(value(budget, "tessera", "coarse", b, "read_time") > 0);
        }

        long groups = rows.stream().map(r -> r.experiment() + "|" + r.mode() + "|" + r.granularity() + "|"
                + r.evictionBudget() + "|" + r.metric()).distinct().count();
        assertEquals(groups, Files.readAllLines(run.resolve("summary.csv")).size() - 1);
    }

    private static double value(List<MeasurementRow> rows, String mode, String granularity, Integer budget,
                                String metric) {
        return rows.stream().filter(r -> r.mode().equals(mode) && r.granularity().equals(granularity)
                        && java.util.Objects.equals(r.evictionBudget(), budget) && r.metric().equals(metric))
                .findFirst().orElseThrow(() -> new AssertionError("no " + mode + "/" + granularity + "/" + budget
                        + "/" + metric)).value();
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
