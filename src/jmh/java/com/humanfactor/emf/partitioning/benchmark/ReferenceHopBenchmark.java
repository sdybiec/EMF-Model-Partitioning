// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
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

import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;

/**
 * Reference-hop cost (JMH port of {@link ReferenceCostHarness}), on the {@code ExtendedLibraryGenerator}'s
 * model under hub policy {@code SHARDED}, built once per fork as the scenarios build it.
 *
 * <ul>
 *   <li>{@link #containmentHop}: navigate branch 0 → its first book and read its title, inside one
 *       resident partition (or the monolith). A pointer walk in every mode.</li>
 *   <li>{@link #crossReference}: follow a loan's {@code item} to a book in another branch, the first such
 *       loan the generator made, and read the book's title. In the monolith both are in the one loaded
 *       document. In Tessera and the hand-split the book's branch is another partition, unloaded before
 *       every invocation (untimed), so each invocation pays a cold proxy resolve: loading the target
 *       partition.</li>
 * </ul>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class ReferenceHopBenchmark {

    /** {@code monolith}, {@code hand-split} or {@code tessera}. */
    @Param({Configuration.TESSERA})
    public String mode;

    /** Target model size in objects; the model takes the nearest whole number of branches. */
    @Param({"500"})
    public long size;

    private Path directory;
    private LibraryMetamodel mm;
    private EObject warmBranch;
    private EObject source;
    private Resource target;

    @Setup(Level.Trial)
    public void build() throws IOException {
        directory = Files.createTempDirectory("tessera-jmh-reference-hop");
        Configuration config = JmhMicrobenchmark.model("reference-hop", mode, size);
        ScenarioSupport.Session session = ScenarioSupport.buildSession(config, directory);
        mm = session.mm();
        warmBranch = session.branch(0);
        int branches = config.intParam("branches");
        for (int b = 1; b < branches && source == null; b++) {
            EObject branch = session.branch(b);
            for (EObject loan : mm.many(branch, mm.loans)) {
                EObject item = (EObject) loan.eGet(mm.loanItem);
                if (item != null && item.eContainer() != branch) {
                    source = loan;
                    target = item.eResource() == loan.eResource() ? null : item.eResource();
                    break;
                }
            }
        }
        if (source == null) {
            throw new IllegalStateException("no loan of a book in another branch in a model of " + size + " objects");
        }
    }

    @Benchmark
    public Object containmentHop() {
        List<EObject> books = mm.many(warmBranch, mm.books);
        return books.get(0).eGet(mm.bookTitle);
    }

    @Benchmark
    public Object crossReference(ColdTarget cold) {
        EObject item = (EObject) source.eGet(mm.loanItem); // split modes: loads the book's branch
        return item.eGet(mm.bookTitle);
    }

    /** Unloads the target partition before every {@link #crossReference} invocation. */
    @State(Scope.Benchmark)
    public static class ColdTarget {

        @Setup(Level.Invocation)
        public void unload(ReferenceHopBenchmark benchmark) {
            benchmark.unloadTarget();
        }
    }

    void unloadTarget() {
        if (target != null) {
            target.unload(); // its objects become proxies; the next access reloads the file
        }
    }

    @TearDown(Level.Trial)
    public void delete() {
        Bench.deleteTree(directory);
    }
}
