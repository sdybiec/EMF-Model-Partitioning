// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.Reference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.MemoryProbe;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * Cold start to first access, ported from {@link ColdStartHarness} to the forked runner: open a
 * persisted model in a fresh JVM and read one book's title. The monolith loads the whole document;
 * Tessera loads the root partition plus the one branch partition holding the book.
 *
 * <p>Differences from the harness, both deliberate (docs/research/experiment-plan.md):
 * <ul>
 *   <li>The monolith is saved with UUIDs ({@code xmi:id}), like Tessera's partitions, so both modes
 *       serialize the same information. The harness saved it without IDs.</li>
 *   <li>Memory is measured by {@link MemoryProbe} (settled heap, GC activity, RSS) rather than one
 *       forced-GC sample, and the model is built in a separate prepare fork, so the measured fork only
 *       ever opens it.</li>
 * </ul>
 *
 * <p>The model is {@link BenchmarkModel} (library, branches, shelves, books), as in the harness; the
 * experiments move to the extended {@code LibraryDataGenerator} once it exists.
 */
public final class ColdStartScenario implements Scenario {

    static final String NAME = "cold-start";
    private static final int SHELVES = 4;
    private static final int BOOKS = 10;
    private static final String PREPARED = "prepared.properties";

    /** Branch counts per profile; with 4 shelves of 10 books a model has 1 + 45 × branches objects. */
    private static final Map<Profile, List<Integer>> BRANCHES = Map.of(
            Profile.SMOKE, List.of(5),
            Profile.FULL, List.of(222, 667, 2_222, 6_667, 22_222));

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        BenchmarkModel model = new BenchmarkModel();
        List<Configuration> configs = new ArrayList<>();
        for (int branches : BRANCHES.get(profile)) {
            long objects = model.objectCount(branches, SHELVES, BOOKS);
            Map<String, String> params = Map.of("branches", Integer.toString(branches),
                    "shelves", Integer.toString(SHELVES), "books", Integer.toString(BOOKS));
            // Cold by construction: no warmup, one measured iteration per fork, so every sample is a
            // JVM that has never opened a model.
            configs.add(new Configuration(NAME, Configuration.MONOLITH, objects, "none", null, 0, 1, params));
            configs.add(new Configuration(NAME, Configuration.TESSERA, objects, "coarse", null, 0, 1, params));
        }
        return configs;
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        BenchmarkModel model = new BenchmarkModel();
        int branches = config.intParam("branches");
        int shelves = config.intParam("shelves");
        int books = config.intParam("books");
        switch (config.mode()) {
            case Configuration.MONOLITH -> {
                Resource resource = uuidResourceSet(model).createResource(monolithUri(directory));
                model.populate(resource, branches, shelves, books);
                Bench.save(resource);
            }
            case Configuration.TESSERA -> {
                URI base = URI.createFileURI(directory.toAbsolutePath().toString());
                DefaultPartitionManager manager = Bench.partitionedManager(base, model);
                Resource source = manager.resourceSet().createResource(base.appendSegment("source.xmi"));
                model.populate(source, branches, shelves, books);
                Partition root = manager.partition(source);
                Properties prepared = new Properties();
                prepared.setProperty("root", root.id());
                try (OutputStream out = Files.newOutputStream(directory.resolve(PREPARED))) {
                    prepared.store(out, null);
                }
            }
            default -> throw new IllegalArgumentException(NAME + " has no mode " + config.mode());
        }
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        // Everything that is not the model is set up before the baseline reading, so the retained delta
        // is the opened model alone.
        BenchmarkModel model = new BenchmarkModel();
        ResourceSet resourceSet;
        URI first;
        if (config.mode().equals(Configuration.MONOLITH)) {
            resourceSet = uuidResourceSet(model);
            first = monolithUri(directory);
        } else {
            URI base = URI.createFileURI(directory.toAbsolutePath().toString());
            resourceSet = Bench.partitionedManager(base, model).resourceSet();
            Properties prepared = new Properties();
            try (InputStream in = Files.newInputStream(directory.resolve(PREPARED))) {
                prepared.load(in);
            }
            first = new DefaultPartitionUriResolver(base).partitionResourceUri(prepared.getProperty("root"));
        }

        MemoryProbe.ProcessMemory rssBefore = MemoryProbe.processMemory();
        MemoryProbe.HeapReading before = MemoryProbe.settledHeap();
        MemoryProbe.GcSnapshot gcStart = MemoryProbe.gcSnapshot();
        long start = System.nanoTime();
        Resource opened = resourceSet.getResource(first, true); // monolith: everything; Tessera: the root
        EObject book = Bench.firstBook(model, opened.getContents().get(0)); // Tessera: + one branch partition
        int titleLength = String.valueOf(book.eGet(model.bookTitle)).length();
        long elapsed = System.nanoTime() - start;
        MemoryProbe.GcSnapshot gc = MemoryProbe.gcSnapshot().minus(gcStart);
        MemoryProbe.HeapReading after = MemoryProbe.settledHeap();
        MemoryProbe.ProcessMemory rssAfter = MemoryProbe.processMemory();
        Reference.reachabilityFence(resourceSet); // the opened model must still be live at the second reading
        if (titleLength < 0) {
            throw new IllegalStateException("unreachable");
        }

        recorder.record("open_first_access_time", elapsed, "ns");
        recorder.record("heap_used_before", before.usedBytes(), "bytes");
        recorder.record("heap_used_after", after.usedBytes(), "bytes");
        recorder.record("heap_retained_delta", after.usedBytes() - before.usedBytes(), "bytes");
        recorder.record("heap_settle_rounds_before", before.rounds(), "count");
        recorder.record("heap_settle_rounds_after", after.rounds(), "count");
        recorder.record("heap_settled", before.settled() && after.settled() ? 1 : 0, "flag");
        recorder.record("gc_pause_count", gc.pauseCount(), "count");
        recorder.record("gc_pause_time", gc.pauseMillis(), "ms");
        recorder.record("gc_concurrent_count", gc.concurrentCount(), "count");
        recorder.record("gc_concurrent_time", gc.concurrentMillis(), "ms");
        rssBefore.rssBytes().ifPresent(v -> recorder.record("rss_before", v, "bytes"));
        rssAfter.rssBytes().ifPresent(v -> recorder.record("rss_after", v, "bytes"));
        rssAfter.peakRssBytes().ifPresent(v -> recorder.record("rss_peak", v, "bytes"));
    }

    private static URI monolithUri(Path directory) {
        return URI.createFileURI(directory.resolve("monolith.xmi").toAbsolutePath().toString());
    }

    /** An XMI resource set whose resources use UUIDs, as Tessera's partition resources do. */
    private static ResourceSet uuidResourceSet(BenchmarkModel model) {
        ResourceSet resourceSet = new ResourceSetImpl();
        XMIResourceFactoryImpl uuidXmi = new XMIResourceFactoryImpl() {
            @Override
            public Resource createResource(URI uri) {
                return new XMIResourceImpl(uri) {
                    @Override
                    protected boolean useUUIDs() {
                        return true;
                    }
                };
            }
        };
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap().put("xmi", uuidXmi);
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", uuidXmi);
        resourceSet.getPackageRegistry().put(model.pkg.getNsURI(), model.pkg);
        return resourceSet;
    }
}
