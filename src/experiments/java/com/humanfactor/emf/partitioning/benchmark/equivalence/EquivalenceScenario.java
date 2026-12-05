// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * The long run of the equivalence property (docs/research/experiment-plan.md, workstream 5): the property
 * {@code mvn test} runs at its CI size ({@code TesseraEquivalenceProperties}), run through the experiment
 * runner at a size set per profile, with its totals recorded as measurement rows.
 *
 * <p>One configuration per cell, hub policy (ROOT, SHARDED) × budget (B = 4, 64), each a fork of its own.
 * Where Tessera stores its partitions, local files or the object store, is not a cell: the property draws
 * it per sequence, so every fork runs both.
 * A fork sets the property's system properties to its cell and launches the property through the JUnit
 * Platform launcher, with {@code jqwik.tries.default} set to the sequences still to run. jqwik stops a
 * property at its first failing try; the fork records it as a divergence, and launches again for the rest,
 * up to {@value #MAX_DIVERGENCES} divergences. Each divergence's minimal sequence, shrunk by delta
 * debugging, is written to {@value #FAILURES_ENV} (default {@code target/equivalence-failures}), in the
 * format of the regression cases, and printed in the fork's log. A divergence is a finding, not a failed
 * fork: the fork still exits 0 and writes its totals, and {@code divergences} is the metric to check.
 *
 * <p>Metrics, all counts, over the fork: {@code sequences} (passed), {@code divergences} (failing tries:
 * a mismatch, Tessera throwing, or a harness error), {@code operations} (generated) and
 * {@code operations_applied} (applied to both arms; the rest named objects the model no longer had),
 * {@code checkpoints} (comparisons), {@code mismatches}, {@code unloads} (Tessera's partition unloads),
 * {@code splits}, {@code merges}, {@code moves_within_partition} and {@code moves_across_partitions}. The
 * shrinking of a divergence replays sequences that are not counted. Wall time: {@code wall_time}, ms.
 *
 * <p>The full profile runs 2,500 sequences of 100 operations a cell on a model of 2,000 objects: 10,000
 * sequences, a million operations. In a 4-core container a sequence took about 0.7 s at B = 4 and 0.45 s
 * at B = 64, so a cell takes about half an hour, near the profile's one-hour fork timeout on a slower
 * host; the documented command (docs/research/README.md) raises it to three hours.
 *
 * <p>Sizes per profile, overridable by environment variable, which forks inherit:
 * {@value #SEQUENCES_ENV} (sequences per cell) and {@value #LENGTH_ENV} (operations per sequence). The
 * pilot profile runs none: there is no variance to estimate. jqwik draws a fresh seed per launch, so a run
 * is not repeatable as a whole; every divergence is, from its minimal sequence.
 */
public final class EquivalenceScenario implements Scenario {

    static final String NAME = "equivalence";
    /** The property's class, by name: it is test code. It holds the one property. */
    static final String PROPERTY = "com.humanfactor.emf.partitioning.benchmark.equivalence.TesseraEquivalenceProperties";
    static final int MAX_DIVERGENCES = 10;
    static final String SEQUENCES = "sequences";
    static final String LENGTH = "length";

    /** Sequences per cell, overriding the profile's. */
    public static final String SEQUENCES_ENV = "EQUIVALENCE_SEQUENCES";
    /** Operations per sequence, overriding the profile's. */
    public static final String LENGTH_ENV = "EQUIVALENCE_LENGTH";
    /** Where divergences' minimal sequences are written. */
    public static final String FAILURES_ENV = "EQUIVALENCE_FAILURES";
    /**
     * The access strategies a run covers, comma-separated ({@code PLAIN}, {@code EMF_TRANSACTION}); both by default.
     * Shared with {@link ExhaustiveScenario}.
     */
    public static final String ACCESS_ENV = "EQUIVALENCE_ACCESS";
    static final String ACCESS = "access";

    private record Design(long objects, int sequences, int length) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(200, 3, 15),
            Profile.FULL, new Design(2_000, 2_500, 100));

    @Override
    public String name() {
        return NAME;
    }

    /**
     * It checks behaviour and counts what it ran: its wall time is a note for planning runs, not a result, so its
     * forks can run at once ({@code --parallel}).
     */
    @Override
    public boolean timed() {
        return false;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        if (design == null) {
            return List.of();
        }
        int sequences = positive(SEQUENCES_ENV, design.sequences());
        int length = positive(LENGTH_ENV, design.length());
        List<Configuration> configs = new ArrayList<>();
        for (EquivalenceRun.Access access : accesses(profile)) {
            for (HubPolicy hub : List.of(HubPolicy.ROOT, HubPolicy.SHARDED)) {
                for (int budget : List.of(4, 64)) {
                    EquivalenceRun.Cell cell = new EquivalenceRun.Cell(0, design.objects(), hub, budget);
                    Configuration config = new Configuration(NAME, Configuration.TESSERA, design.objects(), "branch",
                            budget, Configuration.PARTITIONS, hub.name().toLowerCase(Locale.ROOT),
                            cell.model().objectsPerBranch(), Configuration.DYNAMIC, null, null, 0, 1,
                            Map.of(SEQUENCES, Integer.toString(sequences), LENGTH, Integer.toString(length),
                                    ACCESS, access.name(),
                                    // The result files have no column for it: the rows' variant names it.
                                    Configuration.VARIANT_PARAM, access.name().toLowerCase(Locale.ROOT)));
                    // One fork a cell: every fork draws fresh sequences, so more forks would only mean more sequences.
                    configs.add(profile == Profile.FULL ? config.withParam(ExperimentRunner.FORKS_PARAM, "1") : config);
                }
            }
        }
        return configs;
    }

    /**
     * The access strategies a run covers: plain and EMF Transaction, unless {@link #ACCESS_ENV} names fewer. A full run
     * is a confirmatory one, and must cover what it names: it refuses to start without EMF Transaction on the
     * classpath ({@code -Pexperiments,emf-transaction}) rather than leave it out unnoticed. A smoke run covers what is
     * there.
     */
    static List<EquivalenceRun.Access> accesses(Profile profile) {
        String named = System.getenv(ACCESS_ENV);
        List<EquivalenceRun.Access> wanted = named == null || named.isBlank()
                ? List.of(EquivalenceRun.Access.values())
                : java.util.Arrays.stream(named.split(",")).map(String::strip)
                        .map(each -> EquivalenceRun.Access.valueOf(each.toUpperCase(Locale.ROOT))).toList();
        List<EquivalenceRun.Access> covered = new ArrayList<>();
        for (EquivalenceRun.Access access : wanted) {
            if (access.available()) {
                covered.add(access);
            } else if (profile == Profile.FULL) {
                throw new IllegalStateException("a full run covers " + access + ", which is not on the classpath: run"
                        + " with -Pexperiments,emf-transaction, or set " + ACCESS_ENV + "=PLAIN to leave it out");
            }
        }
        return covered;
    }

    /** Nothing to prepare: each sequence generates its own model from the cell's seed. */
    @Override
    public void prepare(Configuration config, Path directory) {
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws Exception {
        measure(config, directory, recorder, failuresDirectory());
    }

    /** As {@link #measure(Configuration, Path, Recorder)}, writing minimal sequences to {@code failures}. */
    void measure(Configuration config, Path directory, Recorder recorder, Path failures) {
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("equivalence.objects", Long.toString(config.modelSizeObjects()));
        properties.put("equivalence.hub", config.hubPolicy().toUpperCase(Locale.ROOT));
        properties.put("equivalence.budget", Integer.toString(config.evictionBudget()));
        String access = config.params().get(ACCESS);
        if (access != null) {
            properties.put("equivalence.access", access);
        }
        properties.put("equivalence.length", config.param(LENGTH));
        properties.put("equivalence.work", directory.resolve("work").toString());
        properties.put("equivalence.failures", failures.toString());
        Map<String, String> previous = new LinkedHashMap<>();
        properties.forEach((key, value) -> previous.put(key, System.setProperty(key, value)));
        try {
            run(config, directory, recorder, failures);
        } finally {
            previous.forEach((key, value) -> {
                if (value == null) {
                    System.clearProperty(key);
                } else {
                    System.setProperty(key, value);
                }
            });
        }
    }

    private static void run(Configuration config, Path directory, Recorder recorder, Path failures) {
        try {
            Files.createDirectories(directory);
            Files.createDirectories(failures);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        long target = Long.parseLong(config.param(SEQUENCES));

        EquivalenceRun.Totals.reset();
        long started = System.nanoTime();
        int divergences = 0;
        for (int launch = 0; ; launch++) {
            long remaining = target - EquivalenceRun.Totals.SEQUENCES.get() - divergences;
            if (remaining <= 0 || divergences >= MAX_DIVERGENCES) {
                break;
            }
            LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(PROPERTY))
                    .configurationParameter("jqwik.tries.default", Long.toString(remaining))
                    // A fresh failure database per launch: the default reruns the last failing seed first.
                    .configurationParameter("jqwik.database", directory.resolve("jqwik-" + launch).toString())
                    .build();
            SummaryGeneratingListener listener = new SummaryGeneratingListener();
            LauncherFactory.create().execute(request, listener);
            TestExecutionSummary summary = listener.getSummary();
            if (summary.getTestsFoundCount() != 1) {
                throw new IllegalStateException("expected to find the property " + PROPERTY + ", found "
                        + summary.getTestsFoundCount() + " tests");
            }
            if (summary.getTotalFailureCount() == 0) {
                break; // every try passed
            }
            for (TestExecutionSummary.Failure failure : summary.getFailures()) {
                if (!failure.getTestIdentifier().isTest()) {
                    // The engine or the class failed, not a try: a broken setup, not a finding.
                    throw new IllegalStateException("the property did not run: " + failure.getException(),
                            failure.getException());
                }
                divergences++;
                System.out.println("DIVERGENCE " + divergences + " (minimal sequence also in " + failures + "):\n"
                        + failure.getException().getMessage());
            }
        }
        long wallMillis = (System.nanoTime() - started) / 1_000_000;

        Map<String, Long> totals = EquivalenceRun.Totals.snapshot();
        recorder.record("sequences", totals.get("sequences"), "count");
        recorder.record("divergences", divergences, "count");
        totals.forEach((metric, value) -> {
            if (!metric.equals("sequences")) {
                recorder.record(metric, value, "count");
            }
        });
        recorder.record("wall_time", wallMillis, "ms");
    }

    static Path failuresDirectory() throws java.io.IOException {
        String named = System.getenv(FAILURES_ENV);
        Path directory = (named == null || named.isBlank() ? Path.of("target", "equivalence-failures")
                : Path.of(named)).toAbsolutePath();
        return Files.createDirectories(directory);
    }

    static int positive(String variable, int fallback) {
        String value = System.getenv(variable);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        int parsed = Integer.parseInt(value.strip());
        if (parsed < 1) {
            throw new IllegalArgumentException(variable + " must be at least 1: " + value);
        }
        return parsed;
    }
}
