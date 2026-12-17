// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.testutil;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;

import com.humanfactor.emf.partitioning.access.ModelAccessStrategy;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * Whether EMF's own resource-level notifications tell an application of every eviction and reload
 * (docs/research/proposal-eviction-events.md, step 1). A library of {@value #BRANCHES} branches, each a partition, is
 * read branch by branch, twice round, under a budget of two partitions, so nearly every read evicts one branch and
 * reloads another. Each step compares the {@code isLoaded} notifications a {@link ResourceLoadRecorder} saw with what
 * the manager says changed: which branches stopped being loaded, and which started.
 */
public final class EvictionNotificationScenario {

    /** Branches in the library; each is a partition of its own. */
    public static final int BRANCHES = 4;

    /** One read: what the manager says changed, and what the notifications said. */
    public record Step(int branch, Set<String> expected, Set<String> notified) {
    }

    private EvictionNotificationScenario() {
    }

    /**
     * @param access the access mode the model is read under; it is built under plain access
     * @param inRead runs each read as the access mode reads: plain, or in a read transaction
     */
    public static List<Step> run(URI base, Function<ResourceSet, ModelAccessStrategy> access,
            Function<DefaultPartitionManager, Consumer<Runnable>> inRead) {
        LibraryMetamodel mm = new LibraryMetamodel();
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm); // built plainly, read as given
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        List<EObject> built = new ArrayList<>();
        for (int b = 0; b < BRANCHES; b++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "Branch " + b);
            mm.add(library, mm.branches, branch);
            built.add(branch);
        }
        monolith.getContents().add(library);
        String rootId = builder.partition(monolith).id();
        builder.save();
        List<String> ids = built.stream().map(branch -> builder.partitionOf(branch).id()).toList();
        DefaultPartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        List<String> files = ids.stream().map(id -> resolver.partitionResourceUri(id).lastSegment()).toList();

        DefaultPartitionManager manager = LibraryManagers.branchFragmenting(base, mm, access);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2); // the root and one branch
        manager.installEviction(eviction);
        ResourceLoadRecorder recorder = ResourceLoadRecorder.on(manager.resourceSet());
        Consumer<Runnable> read = inRead.apply(manager);
        EObject[] root = new EObject[1];
        read.accept(() -> root[0] = manager.attachModel(rootId).root());
        recorder.drain();

        List<Step> steps = new ArrayList<>();
        for (int round = 0; round < 2; round++) {
            for (int b = 0; b < BRANCHES; b++) {
                Set<String> before = loaded(manager, ids, files);
                int index = b;
                read.accept(() -> mm.getName(mm.many(root[0], mm.branches).get(index)));
                Set<String> after = loaded(manager, ids, files);
                Set<String> expected = new TreeSet<>();
                before.stream().filter(f -> !after.contains(f)).forEach(f -> expected.add("unloaded " + f));
                after.stream().filter(f -> !before.contains(f)).forEach(f -> expected.add("loaded " + f));
                Set<String> notified = new TreeSet<>(recorder.drain());
                notified.removeIf(event -> files.stream().noneMatch(event::endsWith)); // branches only
                steps.add(new Step(b, expected, notified));
            }
        }
        return steps;
    }

    private static Set<String> loaded(DefaultPartitionManager manager, List<String> ids, List<String> files) {
        Set<String> loaded = new TreeSet<>();
        for (int i = 0; i < ids.size(); i++) {
            Partition partition = manager.partitionById(ids.get(i));
            if (partition != null && partition.isLoaded()) {
                loaded.add(files.get(i));
            }
        }
        return loaded;
    }
}
