// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.nio.file.Path;
import java.util.List;

/**
 * A scenario benchmark: a whole scenario measured once per iteration, in forked JVMs.
 *
 * <p>The runner calls {@link #prepare} once per configuration, in a fork of its own, to build the
 * model and write it to a cache directory. Each measurement fork then gets a fresh copy of that
 * directory per iteration and calls {@link #measure}, so the timed part never includes building the
 * model, and a write in one iteration cannot leak into the next.
 */
public interface Scenario {

    /** The experiment name used on the command line and in every result row, e.g. {@code cold-start}. */
    String name();

    /** The configurations this scenario runs under {@code profile}. */
    List<Configuration> configurations(Profile profile);

    /** Build the model for {@code config} and persist it under {@code directory}. Not timed. */
    void prepare(Configuration config, Path directory) throws Exception;

    /**
     * Run the scenario once against {@code directory}, a fresh copy of the prepared model, and
     * {@link Recorder#record record} its metrics. Called once per warmup or measured iteration.
     */
    void measure(Configuration config, Path directory, Recorder recorder) throws Exception;

    /**
     * Whether this scenario measures time or memory, so that its forks must run one at a time, on an otherwise
     * idle machine. Only a scenario that checks behaviour and records counts says no, and only such scenarios run
     * with {@code --parallel}.
     */
    default boolean timed() {
        return true;
    }

    /**
     * Whether a run can search this scenario's minimum heap ({@code --min-heap}, {@link MinHeapSearch}): whether its
     * workload is one an application runs, whose heap need is a result. A scenario that only checks behaviour has
     * none to report, nor has one whose forks take heap dumps.
     */
    default boolean minHeap() {
        return timed();
    }
}
