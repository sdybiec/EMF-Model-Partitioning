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

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;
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

    /** Target model sizes per profile (the plan's 10⁴, 10⁵ and 10⁶ for full). */
    private static final Map<Profile, List<Long>> SIZES = Map.of(
            Profile.SMOKE, List.of(500L),
            Profile.FULL, List.of(10_000L, 100_000L, 1_000_000L));

    /** Warmup iterations, measured iterations and iteration length (ms) per profile. */
    private static final Map<Profile, int[]> ITERATIONS = Map.of(
            Profile.SMOKE, new int[] {1, 2, 100},
            Profile.FULL, new int[] {5, 20, 1_000});

    /** The data seed of every microbenchmark model: fixed, so every fork measures the same model. */
    static final String DATA_SEED = "1";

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

    /**
     * The model a benchmark measures in {@code mode} at target {@code size}: the scenarios' model under
     * hub policy {@code SHARDED}, medium locality, a partition per branch (and writer region). The
     * benchmark's {@code @Setup} and the runner's configuration both come from here, so they agree.
     */
    static Configuration model(String experiment, String mode, long size) {
        boolean monolith = mode.equals(Configuration.MONOLITH);
        return ScenarioSupport.configuration(experiment, mode, monolith ? ScenarioSupport.NONE : ScenarioSupport.BRANCH,
                ScenarioSupport.model(HubPolicy.SHARDED, size), null, null, Map.of("size", Long.toString(size)))
                .withParam(ExperimentRunner.DATA_SEED_PARAM, DATA_SEED);
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        int[] iterations = ITERATIONS.get(profile);
        List<Configuration> configs = new ArrayList<>();
        if (iterations == null) {
            return configs; // no cells in this profile (the pilot)
        }
        for (long size : SIZES.get(profile)) {
            for (String mode : List.of(Configuration.MONOLITH, Configuration.HAND_SPLIT, Configuration.TESSERA)) {
                configs.add(ScenarioSupport.forks(model(name, mode, size)
                        .withParam("iteration_ms", Integer.toString(iterations[2]))
                        .withIterations(iterations[0], iterations[1]), profile, ScenarioSupport.WARM_FORKS));
            }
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
                .param("size", config.param("size"))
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
