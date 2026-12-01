// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.nio.file.Path;
import java.util.List;

/**
 * A microbenchmark: a small operation timed many times per iteration by a harness that does its own
 * forking (JMH). Implementations live in {@code src/jmh/java}, are compiled only with the {@code jmh}
 * Maven profile, and are found through {@link java.util.ServiceLoader}, so the runner itself never
 * depends on JMH.
 *
 * <p>The runner starts one host JVM per configuration, with the profile's flags and a clean
 * environment, and calls {@link #run} there. The implementation forks {@code forks} measurement JVMs
 * with the host's own flags, runs {@link Configuration#warmup()} warmup and
 * {@link Configuration#iterations()} measured iterations in each, and returns one row per measured
 * iteration per metric.
 */
public interface Microbenchmark {

    /** The experiment name used on the command line and in every result row, e.g. {@code small-update}. */
    String name();

    /** The configurations this microbenchmark runs under {@code profile}. */
    List<Configuration> configurations(Profile profile);

    /**
     * Measure {@code config} in {@code forks} forked JVMs started with {@code jvmArgs}.
     *
     * @param log where the harness's own output goes, for diagnosing a failed run
     */
    List<MeasurementRow> run(Configuration config, int forks, List<String> jvmArgs, Path log) throws Exception;
}
