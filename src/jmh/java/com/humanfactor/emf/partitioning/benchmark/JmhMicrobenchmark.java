// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.openjdk.jmh.results.BenchmarkResult;
import org.openjdk.jmh.results.IterationResult;
import org.openjdk.jmh.results.Result;
import org.openjdk.jmh.results.RunResult;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.MeasurementRow;
import com.humanfactor.emf.partitioning.benchmark.runner.Microbenchmark;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;

/**
 * Runs one JMH benchmark class for the experiment runner and turns every measured iteration of every
 * fork into a {@code measurements.csv} row. JMH forks the measurement JVMs itself, with the flags it is
 * given (the runner's, unchanged), runs the configured warmup and measured iterations, and keeps only
 * the measured ones in its results, which is what is recorded.
 */
abstract class JmhMicrobenchmark implements Microbenchmark {

    private static final int SHELVES = 4;
    private static final int BOOKS = 10;

    /** Branch counts per profile; a model has 1 + 45 × branches objects (10⁴, 10⁵ and 10⁶ for full). */
    private static final Map<Profile, List<Integer>> BRANCHES = Map.of(
            Profile.SMOKE, List.of(5),
            Profile.FULL, List.of(222, 2_222, 22_222));

    /** Warmup iterations, measured iterations and iteration length (ms) per profile. */
    private static final Map<Profile, int[]> ITERATIONS = Map.of(
            Profile.SMOKE, new int[] {1, 2, 100},
            Profile.FULL, new int[] {5, 20, 1_000});

    private final String name;
    private final Class<?> benchmark;
    private final Map<String, String> metricByMethod;

    JmhMicrobenchmark(String name, Class<?> benchmark, Map<String, String> metricByMethod) {
        this.name = name;
        this.benchmark = benchmark;
        this.metricByMethod = metricByMethod;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        BenchmarkModel model = new BenchmarkModel();
        int[] iterations = ITERATIONS.get(profile);
        List<Configuration> configs = new ArrayList<>();
        if (iterations == null) {
            return configs; // no cells in this profile (the pilot)
        }
        for (int branches : BRANCHES.get(profile)) {
            long objects = model.objectCount(branches, SHELVES, BOOKS);
            Map<String, String> params = Map.of("branches", Integer.toString(branches),
                    "iteration_ms", Integer.toString(iterations[2]));
            // BenchmarkModel: dynamic objects, no hub; a coarse partition is one branch with its shelves and books.
            configs.add(new Configuration(name, Configuration.MONOLITH, objects, "none", null, null, "none", null,
                    Configuration.DYNAMIC, null, null, iterations[0], iterations[1], params));
            configs.add(new Configuration(name, Configuration.TESSERA, objects, "coarse", null, null, "none",
                    1 + SHELVES + SHELVES * BOOKS, Configuration.DYNAMIC, null, null, iterations[0], iterations[1], params));
        }
        return configs;
    }

    @Override
    public List<MeasurementRow> run(Configuration config, int forks, List<String> jvmArgs, Path log)
            throws Exception {
        TimeValue iteration = TimeValue.milliseconds(config.intParam("iteration_ms"));
        Options options = new OptionsBuilder()
                .include("^" + Pattern.quote(benchmark.getName()) + "\\.")
                .param("mode", config.mode())
                .param("branches", config.param("branches"))
                .forks(forks)
                .warmupIterations(config.warmup())
                .warmupTime(iteration)
                .measurementIterations(config.iterations())
                .measurementTime(iteration)
                .threads(1)
                .jvmArgs(jvmArgs.toArray(String[]::new))
                .shouldFailOnError(true)
                .output(log.toString())
                .build();
        Collection<RunResult> results = new Runner(options).run();

        List<MeasurementRow> rows = new ArrayList<>();
        for (RunResult result : results) {
            String method = result.getParams().getBenchmark();
            method = method.substring(method.lastIndexOf('.') + 1);
            String metric = metricByMethod.get(method);
            if (metric == null) {
                throw new IllegalStateException(benchmark.getSimpleName() + "." + method + " has no metric name");
            }
            int fork = 0;
            for (BenchmarkResult forkResult : result.getBenchmarkResults()) {
                fork++;
                int number = 0;
                for (IterationResult measured : forkResult.getIterationResults()) {
                    number++;
                    Result<?> primary = measured.getPrimaryResult();
                    rows.add(MeasurementRow.of(config, fork, number, metric, primary.getScore(),
                            primary.getScoreUnit()));
                }
            }
        }
        return rows;
    }

    /** {@code small-update}: {@link SmallUpdateBenchmark}. */
    public static final class SmallUpdate extends JmhMicrobenchmark {
        public SmallUpdate() {
            super("small-update", SmallUpdateBenchmark.class, Map.of("updateAndSave", "update_save_time"));
        }
    }

    /** {@code reference-hop}: {@link ReferenceHopBenchmark}. */
    public static final class ReferenceHop extends JmhMicrobenchmark {
        public ReferenceHop() {
            super("reference-hop", ReferenceHopBenchmark.class, Map.of(
                    "containmentHop", "containment_hop_time",
                    "crossReference", "cross_reference_time"));
        }
    }
}
