// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.eclipse.emf.ecore.EObject;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;

/**
 * Small-update save cost (JMH port of {@link SmallUpdateHarness}): change one book's title and save.
 * The monolith rewrites its whole document; Tessera and the hand-split re-save the one dirty partition.
 *
 * <p>The model is the {@code ExtendedLibraryGenerator}'s, under hub policy {@code SHARDED}, built and
 * written once per fork exactly as the scenarios build it ({@link ScenarioSupport#buildSession}),
 * untimed. Each invocation alternates the title of branch {@value #BRANCH}'s first book between two
 * values, so every save has a real change to write (setting an equal value would be a no-op
 * notification that leaves the resource clean). The session is the one that wrote the model, so every
 * partition is loaded and, in Tessera, registered: the save's scan for dirty partitions covers all of
 * them (the plan's build-session). The {@code update-save} scenario measures the cold-open session.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class SmallUpdateBenchmark {

    static final int BRANCH = 2;

    /** {@code monolith}, {@code hand-split} or {@code tessera}. */
    @Param({Configuration.TESSERA})
    public String mode;

    /** Target model size in objects; the model takes the nearest whole number of branches. */
    @Param({"500"})
    public long size;

    private Path directory;
    private ScenarioSupport.Session session;
    private EObject book;
    private boolean flip;

    @Setup(Level.Trial)
    public void build() throws IOException {
        directory = Files.createTempDirectory("tessera-jmh-small-update");
        session = ScenarioSupport.buildSession(JmhMicrobenchmark.model("small-update", mode, size), directory);
        book = session.mm().many(session.branch(BRANCH), session.mm().books).get(0);
    }

    @Benchmark
    public void updateAndSave() {
        flip = !flip;
        book.eSet(session.mm().bookTitle, flip ? "updated-a" : "updated-b");
        session.save().run();
    }

    @TearDown(Level.Trial)
    public void delete() {
        Bench.deleteTree(directory);
    }
}
