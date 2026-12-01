// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.eclipse.emf.common.util.URI;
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

import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;

/**
 * Small-update save cost (JMH port of {@link SmallUpdateHarness}): change one book's title and save.
 * The monolith rewrites its whole document; Tessera re-saves the one dirty partition.
 *
 * <p>The model is built and saved once per fork, untimed. Each invocation alternates the title between
 * two values, so every save has a real change to write (setting an equal value would be a no-op
 * notification that leaves the resource clean). Tessera's manager is the one that partitioned the
 * model, so every partition is registered: the save's scan for dirty partitions covers all of them, as
 * in the original harness. A cold-opened session, which registers only touched partitions, is a
 * separate condition in the experiment plan.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class SmallUpdateBenchmark {

    /** {@code monolith} or {@code tessera}. */
    @Param({Configuration.TESSERA})
    public String mode;

    /** Branches of 4 shelves × 10 books: the model has 1 + 45 × branches objects. */
    @Param({"5"})
    public int branches;

    private Path directory;
    private BenchmarkModel model;
    private EObject book;
    private Runnable save;
    private boolean flip;

    @Setup(Level.Trial)
    public void build() throws IOException {
        directory = Files.createTempDirectory("tessera-jmh-small-update");
        model = new BenchmarkModel();
        if (Configuration.MONOLITH.equals(mode)) {
            Resource resource = UuidXmi.resourceSet(model)
                    .createResource(URI.createFileURI(directory.resolve("monolith.xmi").toString()));
            EObject library = model.populate(resource, branches, 4, 10);
            Bench.save(resource);
            book = Bench.firstBook(model, library);
            save = () -> Bench.save(resource); // rewrites the whole document
        } else {
            URI base = URI.createFileURI(directory.toString());
            DefaultPartitionManager manager = Bench.partitionedManager(base, model);
            UuidXmi.useLoadOptions(manager.resourceSet()); // the same load options as the monolith
            Resource source = manager.resourceSet().createResource(base.appendSegment("source.xmi"));
            EObject library = model.populate(source, branches, 4, 10);
            manager.partition(source);
            book = Bench.firstBook(model, library); // the one branch partition, now resident
            save = manager::save; // re-saves only dirty partitions
        }
    }

    @Benchmark
    public void updateAndSave() {
        flip = !flip;
        book.eSet(model.bookTitle, flip ? "updated-a" : "updated-b");
        save.run();
    }

    @TearDown(Level.Trial)
    public void delete() {
        Bench.deleteTree(directory);
    }
}
