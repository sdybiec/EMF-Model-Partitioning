// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/** Shared utilities for the experiment harnesses (§12). */
final class Bench {

    private Bench() {
    }

    /** Milliseconds to run {@code action}. */
    static long millis(Runnable action) {
        long start = System.nanoTime();
        action.run();
        return (System.nanoTime() - start) / 1_000_000L;
    }

    /** Microseconds to run {@code action} (finer resolution for small operations). */
    static long micros(Runnable action) {
        long start = System.nanoTime();
        action.run();
        return (System.nanoTime() - start) / 1_000L;
    }

    /** Used heap after forcing GC, for approximate footprint measurement. */
    static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        for (int i = 0; i < 3; i++) {
            runtime.gc();
            try {
                Thread.sleep(30);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return runtime.totalMemory() - runtime.freeMemory();
    }

    static ResourceSet plainResourceSet(BenchmarkModel model) {
        ResourceSet rs = new ResourceSetImpl();
        rs.getResourceFactoryRegistry().getExtensionToFactoryMap().put("xmi", new XMIResourceFactoryImpl());
        rs.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", new XMIResourceFactoryImpl());
        rs.getPackageRegistry().put(model.pkg.getNsURI(), model.pkg);
        return rs;
    }

    static DefaultPartitionManager partitionedManager(URI base, BenchmarkModel model) {
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(model.pkg.getNsURI(), model.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(model.branches).build());
        return mgr;
    }

    static void save(Resource resource) {
        try {
            resource.save(Map.of());
        } catch (IOException e) {
            throw new UncheckedIOException("save failed", e);
        }
    }

    /** Run {@code action} and return its wall-clock duration in milliseconds. */
    static long time(Runnable action) {
        long start = System.nanoTime();
        action.run();
        return (System.nanoTime() - start) / 1_000_000L;
    }

    /** Navigate to the first book under the first branch/shelf of {@code library}. */
    @SuppressWarnings("unchecked")
    static EObject firstBook(BenchmarkModel model, EObject library) {
        List<EObject> branches = (List<EObject>) library.eGet(model.branches);
        EObject branch = branches.get(0);
        List<EObject> shelves = (List<EObject>) branch.eGet(model.shelves);
        List<EObject> books = (List<EObject>) shelves.get(0).eGet(model.books);
        return books.get(0);
    }

    static int countPartitionFiles(Path workdir) {
        Path dir = workdir.resolve("partitions");
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        try (Stream<Path> files = Files.list(dir)) {
            return (int) files.filter(p -> p.toString().endsWith(".xmi")).count();
        } catch (IOException e) {
            throw new UncheckedIOException("failed to list partitions", e);
        }
    }

    static Path tempDir(String prefix) {
        try {
            return Files.createTempDirectory(prefix);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void deleteTree(Path dir) {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // best-effort
                }
            });
        } catch (IOException ignored) {
            // best-effort
        }
    }
}
