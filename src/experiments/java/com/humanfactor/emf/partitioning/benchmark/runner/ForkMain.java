// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * The entry point of a forked JVM. The {@link ExperimentRunner} starts one per prepare step and one
 * per measurement fork, so nothing from one fork (heap contents, JIT state, loaded classes) reaches
 * another.
 *
 * <pre>
 *   prepare &lt;configuration&gt; &lt;cache-dir&gt;
 *   measure &lt;configuration&gt; &lt;cache-dir&gt; &lt;scratch-dir&gt; &lt;fork&gt; &lt;rows.csv&gt; &lt;meta.properties&gt;
 *   probe   &lt;configuration&gt; &lt;cache-dir&gt; &lt;scratch-dir&gt; &lt;fork&gt; &lt;probe.properties&gt; &lt;meta.properties&gt;
 *   jmh     &lt;configuration&gt; &lt;forks&gt; &lt;rows.csv&gt; &lt;meta.properties&gt; &lt;harness.log&gt;
 * </pre>
 *
 * A {@code jmh} fork hosts one microbenchmark configuration; the harness forks the measurement JVMs
 * itself, with this JVM's own flags, so they get exactly the flags the runner configured. A {@code probe} fork is
 * one fork of a minimum-heap probe ({@link MinHeapSearch}): it runs the workload as a {@code measure} fork does, at
 * the heap the runner gives it, records nothing, and writes the workload's wall time and its collectors' time.
 *
 * Exits 0 on success and 1 with a stack trace on stderr on failure.
 */
public final class ForkMain {

    /** JVM input arguments that carry machine-specific paths, never written to the meta file. */
    private static final List<String> PRIVATE_ARGUMENT_PREFIXES = List.of("-Djava.class.path", "-Dsun.java.command");

    private ForkMain() {
    }

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
        System.exit(0);
    }

    static void run(String[] args) throws Exception {
        if (args.length < 3) {
            throw new IllegalArgumentException("usage: prepare|measure|probe|jmh <configuration> ...");
        }
        Configuration config = Configuration.decode(args[1]);
        if (args[0].equals("jmh")) {
            if (args.length != 6) {
                throw new IllegalArgumentException("jmh needs 6 arguments, got " + args.length);
            }
            Microbenchmark benchmark = Microbenchmarks.byName(config.experiment());
            List<String> flags = writeMeta(Path.of(args[4]));
            List<MeasurementRow> rows = benchmark.run(config, Integer.parseInt(args[2]), flags, Path.of(args[5]));
            Csv.write(Path.of(args[3]), MeasurementRow.HEADER, rows.stream().map(MeasurementRow::cells).toList());
            return;
        }
        Scenario scenario = Scenarios.byName(config.experiment());
        Path cache = Path.of(args[2]);
        switch (args[0]) {
            case "prepare" -> {
                // The prepared store is written in the cell's sidecar format, and marked as such (ADR 0017).
                System.setProperty("tessera.sidecars", config.sidecars());
                Files.createDirectories(cache);
                scenario.prepare(config, cache);
            }
            case "measure" -> {
                if (args.length != 7) {
                    throw new IllegalArgumentException("measure needs 7 arguments, got " + args.length);
                }
                measure(scenario, config, cache, Path.of(args[3]), Integer.parseInt(args[4]), Path.of(args[5]),
                        Path.of(args[6]));
            }
            case "probe" -> {
                if (args.length != 7) {
                    throw new IllegalArgumentException("probe needs 7 arguments, got " + args.length);
                }
                probe(scenario, config, cache, Path.of(args[3]), Path.of(args[5]), Path.of(args[6]));
            }
            default -> throw new IllegalArgumentException("unknown phase " + args[0]);
        }
    }

    /** The system properties a measured fork's Tessera reads, set for {@code config}. */
    private static void tesseraProperties(Configuration config) {
        // Read as each manager is made; this JVM is the fork's. Set either way, as the cells under the maps must not
        // take Tessera's default, which is the EMF model since ADR 0016.
        System.setProperty("tessera.bookkeeping", config.emfBookkeeping() ? "emf" : "map");
        System.setProperty("tessera.sidecars", config.sidecars()); // its store is marked so already; for a new one
    }

    /**
     * One fork of a minimum-heap probe: every iteration of the workload, each on a fresh copy of the prepared model,
     * nothing recorded, and the settled-heap readings reduced to one reading each ({@link MemoryProbe#PROBE_PROPERTY}),
     * so that the collections counted are the workload's own. Writes the workload's wall time, copies excluded, and
     * its collectors' pause and concurrent time over it. Running out of heap ends the fork, as in any other.
     */
    private static void probe(Scenario scenario, Configuration config, Path cache, Path scratch, Path resultFile,
                              Path metaFile) throws Exception {
        System.setProperty(MemoryProbe.PROBE_PROPERTY, "true");
        tesseraProperties(config);
        writeMeta(metaFile);
        long wallNanos = 0;
        MemoryProbe.GcSnapshot gc = new MemoryProbe.GcSnapshot(0, 0, 0, 0);
        int total = config.warmup() + config.iterations();
        for (int i = 1; i <= total; i++) {
            Path copy = scratch.resolve("iteration-" + i);
            FileTrees.copy(cache, copy);
            try {
                MemoryProbe.GcSnapshot before = MemoryProbe.gcSnapshot();
                long start = System.nanoTime();
                scenario.measure(config, copy, new Recorder());
                wallNanos += System.nanoTime() - start;
                MemoryProbe.GcSnapshot during = MemoryProbe.gcSnapshot().minus(before);
                gc = new MemoryProbe.GcSnapshot(gc.pauseCount() + during.pauseCount(),
                        gc.pauseMillis() + during.pauseMillis(), gc.concurrentCount() + during.concurrentCount(),
                        gc.concurrentMillis() + during.concurrentMillis());
            } finally {
                FileTrees.delete(copy);
            }
        }
        Properties result = new Properties();
        result.setProperty("wall_nanos", Long.toString(wallNanos));
        result.setProperty("gc_pause_count", Long.toString(gc.pauseCount()));
        result.setProperty("gc_pause_millis", Long.toString(gc.pauseMillis()));
        result.setProperty("gc_concurrent_count", Long.toString(gc.concurrentCount()));
        result.setProperty("gc_concurrent_millis", Long.toString(gc.concurrentMillis()));
        try (OutputStream out = Files.newOutputStream(resultFile)) {
            result.store(out, null);
        }
    }

    private static void measure(Scenario scenario, Configuration config, Path cache, Path scratch, int fork,
                                Path rowsFile, Path metaFile) throws Exception {
        tesseraProperties(config);
        writeMeta(metaFile);
        Recorder recorder = new Recorder();
        int total = config.warmup() + config.iterations();
        for (int i = 1; i <= total; i++) {
            boolean warmup = i <= config.warmup();
            recorder.begin(warmup ? 0 : i - config.warmup(), warmup);
            Path copy = scratch.resolve("iteration-" + i);
            FileTrees.copy(cache, copy);
            try {
                scenario.measure(config, copy, recorder);
            } finally {
                FileTrees.delete(copy);
            }
        }
        List<List<String>> rows = new ArrayList<>();
        for (Recorder.Measurement measurement : recorder.measurements()) {
            rows.add(MeasurementRow.of(config, fork, measurement).cells());
        }
        Csv.write(rowsFile, MeasurementRow.HEADER, rows);
    }

    /**
     * What this JVM actually runs with, so environment.json reports the forks' flags, not the runner's.
     * Returns those flags (minus machine-specific paths), which a {@code jmh} host passes on to its forks.
     */
    private static List<String> writeMeta(Path metaFile) throws IOException {
        Properties meta = new Properties();
        List<String> arguments = ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(arg -> PRIVATE_ARGUMENT_PREFIXES.stream().noneMatch(arg::startsWith))
                .toList();
        meta.setProperty("arguments", Integer.toString(arguments.size()));
        for (int i = 0; i < arguments.size(); i++) {
            meta.setProperty("argument." + i, arguments.get(i));
        }
        List<String> collectors = MemoryProbe.collectorNames();
        meta.setProperty("collectors", Integer.toString(collectors.size()));
        for (int i = 0; i < collectors.size(); i++) {
            meta.setProperty("collector." + i, collectors.get(i));
        }
        var heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        meta.setProperty("heap.init", Long.toString(heap.getInit()));
        meta.setProperty("heap.max", Long.toString(heap.getMax()));
        meta.setProperty("process_memory_available", Boolean.toString(MemoryProbe.processMemoryAvailable()));
        try (OutputStream out = Files.newOutputStream(metaFile)) {
            meta.store(out, null);
        }
        return arguments;
    }
}
