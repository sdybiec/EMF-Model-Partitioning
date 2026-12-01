// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * The run profiles (docs/research/README.md). {@link #SMOKE} proves the whole pipeline works in well
 * under a minute and is run by a unit test; {@link #PILOT} estimates between-fork variance before the
 * confirmatory runs; {@link #FULL} runs the experiment plan's sizes and fork counts. Pilot and full
 * runs write the results that may be committed.
 */
public enum Profile {

    /** Tiny models, one fork, a small heap; writes under {@code target/}, so it never dirties the tree. */
    SMOKE(1, List.of("-Xms256m", "-Xmx256m", "-XX:+UseG1GC"), Duration.ofMinutes(2),
            "target/experiments/raw", false),

    /**
     * The plan's pilot (docs/research/experiment-plan.md, "Pilot"): 30 forks at the two ends of the size
     * range, N = 10⁴ and N = 10⁶, with the full profile's JVM flags. Only scenarios with pilot cells
     * run; the others have no configurations in this profile.
     */
    PILOT(30, List.of("-Xms4g", "-Xmx4g", "-XX:+UseG1GC"), Duration.ofHours(1),
            "docs/research/results/raw", true),

    /** The plan's sizes; five forks by default; refuses a dirty working tree unless overridden. */
    FULL(5, List.of("-Xms4g", "-Xmx4g", "-XX:+UseG1GC"), Duration.ofHours(1),
            "docs/research/results/raw", true);

    private final int defaultForks;
    private final List<String> defaultJvmArgs;
    private final Duration defaultTimeout;
    private final String defaultOutput;
    private final boolean requiresCleanTree;

    Profile(int defaultForks, List<String> defaultJvmArgs, Duration defaultTimeout, String defaultOutput,
            boolean requiresCleanTree) {
        this.defaultForks = defaultForks;
        this.defaultJvmArgs = defaultJvmArgs;
        this.defaultTimeout = defaultTimeout;
        this.defaultOutput = defaultOutput;
        this.requiresCleanTree = requiresCleanTree;
    }

    /** Forks per configuration unless {@code --forks} overrides it. */
    public int defaultForks() {
        return defaultForks;
    }

    /** JVM flags every measurement fork gets unless {@code --jvm-arg} replaces them. */
    public List<String> defaultJvmArgs() {
        return defaultJvmArgs;
    }

    /** Per-fork wall-clock limit unless {@code --timeout} overrides it. */
    public Duration defaultTimeout() {
        return defaultTimeout;
    }

    /** Where run directories go, relative to the repository root, unless {@code --out} overrides it. */
    public String defaultOutput() {
        return defaultOutput;
    }

    /** Whether a dirty working tree refuses the run (overridable with {@code --allow-dirty}). */
    public boolean requiresCleanTree() {
        return requiresCleanTree;
    }

    /** The profile's name as written on the command line and in environment.json. */
    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Profile parse(String value) {
        for (Profile profile : values()) {
            if (profile.label().equals(value)) {
                return profile;
            }
        }
        throw new IllegalArgumentException("unknown profile '" + value + "' (expected smoke, pilot or full)");
    }
}
