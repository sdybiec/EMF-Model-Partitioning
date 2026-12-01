// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Reference-hop cost (JMH port of {@link ReferenceCostHarness}).
 *
 * <ul>
 *   <li>{@link #containmentHop}: navigate branch → first shelf → first book and read its title, inside
 *       one resident partition (or the monolith). A pointer walk in both modes.</li>
 *   <li>{@link #crossReference}: follow {@code relatedBooks} from the first book of branch 0 to the first
 *       book of branch 1. In the monolith both are in the one loaded document. In Tessera branch 1 is
 *       another partition, unloaded before every invocation (untimed), so each invocation pays a cold
 *       proxy resolve: loading the target partition.</li>
 * </ul>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class ReferenceHopBenchmark {

    /** {@code monolith} or {@code tessera}. */
    @Param({Configuration.TESSERA})
    public String mode;

    /** Branches of 4 shelves × 10 books (at least 2): the model has 1 + 45 × branches objects. */
    @Param({"5"})
    public int branches;

    private Path directory;
    private BenchmarkModel model;
    private EObject warmBranch;
    private EObject source;
    private Partition target;

    @Setup(Level.Trial)
    @SuppressWarnings("unchecked")
    public void build() throws IOException {
        if (branches < 2) {
            throw new IllegalArgumentException("reference-hop needs at least 2 branches");
        }
        directory = Files.createTempDirectory("tessera-jmh-reference-hop");
        model = new BenchmarkModel();
        Resource resource;
        DefaultPartitionManager manager = null;
        if (Configuration.MONOLITH.equals(mode)) {
            resource = UuidXmi.resourceSet(model)
                    .createResource(URI.createFileURI(directory.resolve("monolith.xmi").toString()));
        } else {
            URI base = URI.createFileURI(directory.toString());
            manager = Bench.partitionedManager(base, model);
            UuidXmi.useLoadOptions(manager.resourceSet()); // the same load options as the monolith
            resource = manager.resourceSet().createResource(base.appendSegment("source.xmi"));
        }
        EObject library = model.populate(resource, branches, 4, 10);
        List<EObject> branchList = (List<EObject>) library.eGet(model.branches);
        // Chain each branch's first book to the next branch's: cross-partition in Tessera.
        for (int i = 0; i + 1 < branchList.size(); i++) {
            ((List<EObject>) firstBookOf(branchList.get(i)).eGet(model.relatedBooks))
                    .add(firstBookOf(branchList.get(i + 1)));
        }
        if (manager == null) {
            Bench.save(resource);
        } else {
            manager.partition(resource);
            target = manager.partitionOf(branchList.get(1));
        }
        warmBranch = branchList.get(0);
        source = firstBookOf(warmBranch);
    }

    @Benchmark
    @SuppressWarnings("unchecked")
    public Object containmentHop() {
        List<EObject> shelves = (List<EObject>) warmBranch.eGet(model.shelves);
        List<EObject> books = (List<EObject>) shelves.get(0).eGet(model.books);
        return books.get(0).eGet(model.bookTitle);
    }

    @Benchmark
    @SuppressWarnings("unchecked")
    public Object crossReference(ColdTarget cold) {
        EObject related = ((List<EObject>) source.eGet(model.relatedBooks)).get(0); // Tessera: loads branch 1
        return related.eGet(model.bookTitle);
    }

    /** Unloads Tessera's target partition before every {@link #crossReference} invocation. */
    @State(Scope.Benchmark)
    public static class ColdTarget {

        @Setup(Level.Invocation)
        public void unload(ReferenceHopBenchmark benchmark) {
            benchmark.unloadTarget();
        }
    }

    void unloadTarget() {
        if (target != null) {
            target.resource().unload(); // its objects become proxies; the next access reloads the file
        }
    }

    @TearDown(Level.Trial)
    public void delete() {
        Bench.deleteTree(directory);
    }

    @SuppressWarnings("unchecked")
    private EObject firstBookOf(EObject branch) {
        List<EObject> shelves = (List<EObject>) branch.eGet(model.shelves);
        return ((List<EObject>) shelves.get(0).eGet(model.books)).get(0);
    }
}
