// SPDX-License-Identifier: EPL-2.0

package com.example.tracker.editor;

import com.example.tracker.Portfolio;
import com.example.tracker.Project;
import com.example.tracker.Task;
import com.example.tracker.TrackerFactory;
import com.example.tracker.TrackerPackage;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;

/**
 * The demo editor's store: a tracker model that Tessera partitions one project a partition, in a directory. The ID of
 * the model's root partition is kept beside it, in {@value #ROOT_ID}.
 */
public final class TrackerStore {

    static final String ROOT_ID = "root-id.txt";

    private TrackerStore() {
    }

    /** A manager over the store in {@code dir}: one partition a project. */
    public static DefaultPartitionManager manager(Path dir) {
        DefaultPartitionManager manager = new DefaultPartitionManager(URI.createFileURI(dir.toString()));
        manager.resourceSet().getPackageRegistry().put(TrackerPackage.eNS_URI, TrackerPackage.eINSTANCE);
        manager.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(TrackerPackage.Literals.PORTFOLIO__PROJECTS)
                .build());
        return manager;
    }

    /** Whether {@code dir} holds a store. */
    public static boolean exists(Path dir) {
        return Files.exists(dir.resolve(ROOT_ID));
    }

    /** The ID of the root partition of the store in {@code dir}. */
    public static String rootId(Path dir) {
        try {
            return Files.readString(dir.resolve(ROOT_ID)).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Writes a portfolio of {@code projects} projects of {@code tasks} tasks into a new store in {@code dir}. */
    public static void create(Path dir, int projects, int tasks) {
        TrackerFactory factory = TrackerFactory.eINSTANCE;
        Portfolio portfolio = factory.createPortfolio();
        portfolio.setName("Acme");
        for (int p = 0; p < projects; p++) {
            Project project = factory.createProject();
            project.setName("Project " + p);
            portfolio.getProjects().add(project);
            for (int t = 0; t < tasks; t++) {
                Task task = factory.createTask();
                task.setTitle("P" + p + "-T" + t);
                task.setDone(t == 0);
                project.getTasks().add(task);
            }
        }
        try {
            Files.createDirectories(dir);
            DefaultPartitionManager manager = manager(dir);
            URI base = URI.createFileURI(dir.toString());
            Resource monolith = manager.resourceSet().createResource(base.appendSegment("monolith.xmi"));
            monolith.getContents().add(portfolio);
            String id = manager.partition(monolith).id();
            manager.save();
            Files.writeString(dir.resolve(ROOT_ID), id);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
