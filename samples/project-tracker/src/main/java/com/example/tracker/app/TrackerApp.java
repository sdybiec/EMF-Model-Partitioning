// SPDX-License-Identifier: EPL-2.0

package com.example.tracker.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;

import com.example.tracker.Portfolio;
import com.example.tracker.Project;
import com.example.tracker.Task;
import com.example.tracker.TrackerFactory;
import com.example.tracker.TrackerPackage;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * A minimal <b>standalone consumer</b> of Tessera. It owns its own EMF metamodel
 * ({@code model/tracker.ecore} → the generated {@code com.example.tracker} package) and depends on
 * the framework as an ordinary Maven artifact — nothing here reaches into Tessera internals.
 *
 * <p>It shows the whole lifecycle an application cares about: partition a model to disk, read it back
 * <em>cold</em> — loading only the partitions it touches and following a reference across a partition
 * boundary — and finally grow the model and persist just the change.
 *
 * <pre>
 *   mvn -q install -DskipTests   # in the framework root, once
 *   mvn -q exec:java             # here
 * </pre>
 */
public final class TrackerApp {

    private static final TrackerFactory FACTORY = TrackerFactory.eINSTANCE;

    private TrackerApp() {
    }

    /** Result of a run, so the test can assert on it. */
    public record Result(int partitionFiles, String crossPartitionDependencyTitle,
                        int residentAfterColdNavigation, int partitionsAfterEdit) {
    }

    public static void main(String[] args) throws IOException {
        Path dir = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("tracker");
        System.out.println("=== Tessera sample: partitioning a project tracker ===");
        Result r = run(dir);
        System.out.printf("partitioned into %d files; cold navigation resolved a cross-project "
                + "dependency ('%s') touching %d partitions; an edit added partition #%d.%n",
                r.partitionFiles(), r.crossPartitionDependencyTitle(),
                r.residentAfterColdNavigation(), r.partitionsAfterEdit());
        System.out.println("Partition files: " + dir.resolve("partitions"));
    }

    public static Result run(Path dir) {
        URI base = URI.createFileURI(dir.toString());

        // 1. Build a plain EMF model: a portfolio of projects, each with tasks, plus one
        //    cross-project dependency (a task in project 2 depends on a task in project 0).
        Portfolio portfolio = FACTORY.createPortfolio();
        portfolio.setName("Acme Portfolio");
        Task firstTaskOfProject0 = null;
        for (int p = 0; p < 4; p++) {
            Project project = FACTORY.createProject();
            project.setName("Project " + p);
            portfolio.getProjects().add(project);
            for (int t = 0; t < 3; t++) {
                Task task = FACTORY.createTask();
                task.setTitle("P" + p + "-T" + t);
                task.setDone(t == 0);
                project.getTasks().add(task);
                if (p == 0 && t == 0) {
                    firstTaskOfProject0 = task;
                }
                if (p == 2 && t == 0 && firstTaskOfProject0 != null) {
                    task.getDependsOn().add(firstTaskOfProject0); // cross-partition reference
                }
            }
        }

        // 2. Partition along Portfolio.projects — one file per project, plus the root.
        DefaultPartitionManager manager = newManager(base);
        Resource monolith = manager.resourceSet().createResource(base.appendSegment("tracker.monolith.xmi"));
        monolith.getContents().add(portfolio);
        Partition root = manager.partition(monolith);
        int partitionFiles = manager.partitions().size();

        // 3. Read cold: drop every partition but the root from memory (a cold cache), then navigate
        //    with ordinary getters. Only the projects actually touched reload, and the cross-project
        //    dependency resolves across the partition boundary transparently.
        evictAllExcept(manager, root);
        Portfolio loaded = (Portfolio) root.root();
        Project project2 = loaded.getProjects().get(2);          // loads project 2's partition
        Task dependent = project2.getTasks().get(0);
        Task dependency = dependent.getDependsOn().get(0);        // cross-partition → loads project 0
        String dependencyTitle = dependency.getTitle();
        int residentAfterColdNavigation = resident(manager);

        // 4. Grow the model and persist just the change — a new partition materializes on save.
        Project newProject = FACTORY.createProject();
        newProject.setName("Project 4");
        loaded.getProjects().add(newProject);
        manager.save();
        int partitionsAfterEdit = manager.partitions().size();

        return new Result(partitionFiles, dependencyTitle, residentAfterColdNavigation, partitionsAfterEdit);
    }

    /** Simulate a cold cache: unload every partition except the pinned root. */
    private static void evictAllExcept(DefaultPartitionManager manager, Partition keep) {
        for (Partition partition : manager.partitions()) {
            if (!partition.id().equals(keep.id())) {
                partition.resource().unload();
            }
        }
    }

    private static DefaultPartitionManager newManager(URI base) {
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.resourceSet().getPackageRegistry().put(TrackerPackage.eNS_URI, TrackerPackage.eINSTANCE);
        manager.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(TrackerPackage.eINSTANCE.getPortfolio_Projects())
                .build());
        return manager;
    }

    private static int resident(DefaultPartitionManager manager) {
        return (int) manager.partitions().stream().filter(Partition::isLoaded).count();
    }
}
