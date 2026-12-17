// SPDX-License-Identifier: EPL-2.0

package com.example.tracker.edit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.command.BasicCommandStack;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.edit.domain.AdapterFactoryEditingDomain;
import org.eclipse.emf.edit.provider.ComposedAdapterFactory;
import org.eclipse.emf.edit.provider.ReflectiveItemProviderAdapterFactory;
import org.eclipse.emf.edit.provider.resource.ResourceItemProviderAdapterFactory;

import com.example.tracker.Portfolio;
import com.example.tracker.Project;
import com.example.tracker.Task;
import com.example.tracker.TrackerFactory;
import com.example.tracker.TrackerPackage;
import com.example.tracker.provider.TrackerItemProviderAdapterFactory;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * One editor session over the tracker model, as an editor built on EMF.Edit opens it: an
 * {@link AdapterFactoryEditingDomain} with a {@link BasicCommandStack} and the generated item providers, over either a
 * model in one resource (the reference) or a model Tessera partitions, with or without an eviction budget.
 */
final class EditorSession {

    /** Where the model is, and how it is held in memory. */
    enum Cell {
        /** One XMI file, no Tessera: what the editor was written for, and what every other cell is judged against. */
        ONE_RESOURCE(0),
        /** Tessera, one partition a project, no eviction. */
        NO_EVICTION(0),
        /** Tessera with a budget of three partitions: the root and two projects. */
        BUDGET_3(3),
        /** Tessera with a budget of two partitions: the root and one project. */
        BUDGET_2(2);

        final int budget;

        Cell(int budget) {
            this.budget = budget;
        }

        boolean partitioned() {
            return this != ONE_RESOURCE;
        }
    }

    static final int PROJECTS = 4;
    static final int TASKS = 3;
    private static final String MONOLITH = "tracker.xmi";
    private static final String ROOT_ID = "root-id.txt";

    final Cell cell;
    final Path dir;
    final ResourceSet resourceSet;
    final DefaultPartitionManager manager;
    final ComposedAdapterFactory adapterFactory;
    final AdapterFactoryEditingDomain domain;
    final Portfolio root;

    private EditorSession(Cell cell, Path dir) {
        this.cell = cell;
        this.dir = dir;
        URI base = URI.createFileURI(dir.toString());
        if (cell.partitioned()) {
            manager = manager(base);
            if (cell.budget > 0) {
                DefaultEvictionManager eviction = new DefaultEvictionManager();
                eviction.setResidentBudget(cell.budget);
                manager.installEviction(eviction);
            }
            resourceSet = manager.resourceSet();
            root = (Portfolio) manager.attachModel(read(dir.resolve(ROOT_ID))).root();
        } else {
            manager = null;
            resourceSet = plainResourceSet();
            root = (Portfolio) resourceSet.getResource(base.appendSegment(MONOLITH), true).getContents().get(0);
        }
        adapterFactory = new ComposedAdapterFactory(ComposedAdapterFactory.Descriptor.Registry.INSTANCE);
        adapterFactory.addAdapterFactory(new ResourceItemProviderAdapterFactory());
        adapterFactory.addAdapterFactory(new TrackerItemProviderAdapterFactory());
        adapterFactory.addAdapterFactory(new ReflectiveItemProviderAdapterFactory());
        domain = new AdapterFactoryEditingDomain(adapterFactory, new BasicCommandStack(), resourceSet);
    }

    /** Opens the model stored in {@code dir} for {@code cell}. */
    static EditorSession open(Cell cell, Path dir) {
        return new EditorSession(cell, dir);
    }

    /**
     * Writes the same model for {@code cell} into {@code dir}: {@value #PROJECTS} projects of {@value #TASKS} tasks,
     * with three dependencies, two of them across projects.
     */
    static void create(Cell cell, Path dir) {
        Portfolio portfolio = model();
        URI base = URI.createFileURI(dir.toString());
        try {
            Files.createDirectories(dir);
            if (cell.partitioned()) {
                DefaultPartitionManager manager = manager(base);
                Resource monolith = manager.resourceSet().createResource(base.appendSegment("monolith.xmi"));
                monolith.getContents().add(portfolio);
                String id = manager.partition(monolith).id();
                manager.save();
                Files.writeString(dir.resolve(ROOT_ID), id);
            } else {
                Resource resource = plainResourceSet().createResource(base.appendSegment(MONOLITH));
                resource.getContents().add(portfolio);
                resource.save(Map.of());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Portfolio model() {
        TrackerFactory factory = TrackerFactory.eINSTANCE;
        Portfolio portfolio = factory.createPortfolio();
        portfolio.setName("Acme");
        List<List<Task>> tasks = new ArrayList<>();
        for (int p = 0; p < PROJECTS; p++) {
            Project project = factory.createProject();
            project.setName("Project " + p);
            portfolio.getProjects().add(project);
            List<Task> inProject = new ArrayList<>();
            for (int t = 0; t < TASKS; t++) {
                Task task = factory.createTask();
                task.setTitle("P" + p + "-T" + t);
                task.setDone(t == 0);
                project.getTasks().add(task);
                inProject.add(task);
            }
            tasks.add(inProject);
        }
        tasks.get(2).get(0).getDependsOn().add(tasks.get(0).get(0)); // across projects
        tasks.get(1).get(0).getDependsOn().add(tasks.get(0).get(1)); // across projects: the one DELETE removes
        tasks.get(3).get(1).getDependsOn().add(tasks.get(3).get(2)); // within a project
        return portfolio;
    }

    private static DefaultPartitionManager manager(URI base) {
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.resourceSet().getPackageRegistry().put(TrackerPackage.eNS_URI, TrackerPackage.eINSTANCE);
        manager.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(TrackerPackage.Literals.PORTFOLIO__PROJECTS)
                .build());
        return manager;
    }

    private static ResourceSet plainResourceSet() {
        ResourceSet resourceSet = new ResourceSetImpl();
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap().put("xmi", new XMIResourceFactoryImpl());
        resourceSet.getPackageRegistry().put(TrackerPackage.eNS_URI, TrackerPackage.eINSTANCE);
        return resourceSet;
    }

    private static String read(Path file) {
        try {
            return Files.readString(file).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
