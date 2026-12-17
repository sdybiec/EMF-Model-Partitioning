// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.PartitionLifecycleListener;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.testutil.ResourceLoadRecorder;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * The eviction events of ADR 0019: lifecycle listeners told of each eviction and reload, an advisor's say in which
 * partitions go, and {@code current}, which gives the live object for a dead copy.
 */
class EvictionEventsTest {

    private static final int BRANCHES = 6;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;
    private final List<String> branchIds = new ArrayList<>();

    /** A library of {@value #BRANCHES} branches, each a partition, saved; a manager over it with {@code budget}. */
    private DefaultPartitionManager open(int budget, EvictionAdvisor advisor) {
        base = URI.createFileURI(tmp.toString());
        if (rootId == null) {
            DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
            Resource monolith = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
            EObject library = mm.create(mm.library);
            List<EObject> branches = new ArrayList<>();
            for (int b = 0; b < BRANCHES; b++) {
                EObject branch = mm.create(mm.branch);
                mm.setName(branch, "Branch " + b);
                mm.add(library, mm.branches, branch);
                branches.add(branch);
            }
            monolith.getContents().add(library);
            rootId = builder.partition(monolith).id();
            builder.save();
            branches.forEach(branch -> branchIds.add(builder.partitionOf(branch).id()));
        }
        DefaultPartitionManager manager = LibraryManagers.branchFragmenting(base, mm);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(budget);
        eviction.setAdvisor(advisor);
        manager.installEviction(eviction);
        return manager;
    }

    private final java.util.Map<DefaultPartitionManager, EObject> roots = new java.util.IdentityHashMap<>();

    /** The library's root, attached once a manager, as an application keeps it. */
    private EObject root(DefaultPartitionManager manager) {
        return roots.computeIfAbsent(manager, m -> m.attachModel(rootId).root());
    }

    private String read(DefaultPartitionManager manager, int branch) {
        return mm.getName(mm.many(root(manager), mm.branches).get(branch));
    }

    private boolean loaded(DefaultPartitionManager manager, int branch) {
        Partition partition = manager.partitionById(branchIds.get(branch));
        return partition != null && partition.isLoaded();
    }

    private String file(String id) {
        return new DefaultPartitionUriResolver(base).partitionResourceUri(id).lastSegment();
    }

    @Test
    void listenersAreToldOfEveryEvictionAndReloadThatEmfsNotificationsTell() {
        DefaultPartitionManager manager = open(2, null);
        ResourceLoadRecorder recorder = ResourceLoadRecorder.on(manager.resourceSet());
        List<String> told = new ArrayList<>();
        Set<String> everLoaded = new TreeSet<>();
        manager.addLifecycleListener(new PartitionLifecycleListener() {
            @Override
            public void evicted(List<Partition> partitions) {
                partitions.forEach(p -> told.add("unloaded " + file(p.id())));
            }

            @Override
            public void reloaded(Partition partition) {
                told.add("loaded " + file(partition.id()));
            }
        });
        root(manager);
        recorder.drain();
        for (int round = 0; round < 2; round++) {
            for (int b = 0; b < BRANCHES; b++) {
                read(manager, b);
                Set<String> notified = new TreeSet<>(recorder.drain());
                notified.removeIf(e -> branchIds.stream().map(this::file).noneMatch(e::endsWith));
                // A first load is not a reload: the listeners hear only of partitions evicted before.
                notified.removeIf(e -> e.startsWith("loaded ") && everLoaded.add(e));
                assertEquals(notified, new TreeSet<>(told), "round " + round + ", branch " + b);
                told.clear();
            }
        }
        assertTrue(everLoaded.size() == BRANCHES, "every branch was loaded");
    }

    @Test
    void aListenerThatReadsTheModelStartsNoFurtherPass() {
        DefaultPartitionManager manager = open(2, null);
        List<Integer> evictedPerPass = new ArrayList<>();
        manager.addLifecycleListener(new PartitionLifecycleListener() {
            @Override
            public void evicted(List<Partition> partitions) {
                evictedPerPass.add(partitions.size());
                // Reads, loading the branches the pass just evicted: eviction is suspended, so no pass runs here.
                for (int b = 0; b < BRANCHES; b++) {
                    read(manager, b);
                }
            }
        });
        for (int b = 0; b < BRANCHES; b++) {
            assertEquals("Branch " + b, read(manager, b));
        }
        assertFalse(evictedPerPass.isEmpty(), "the budget evicted branches");
        assertTrue(evictedPerPass.stream().allMatch(n -> n > 0), "each pass tells what it evicted, once");
    }

    /**
     * Under a budget of four, reading the branches in turn evicts the least recently used first, branch 0 among the
     * first. An advisor that reports branch 0 in use keeps it loaded throughout, and others go in its place.
     */
    @Test
    void aPartitionInUseIsEvictedAfterTheOthers() {
        DefaultPartitionManager plain = open(4, null);
        for (int b = 0; b < BRANCHES; b++) {
            read(plain, b);
        }
        assertFalse(loaded(plain, 0), "without advice, the least recently used goes");

        DefaultPartitionManager advised = open(4, partition -> partition.id().equals(branchIds.get(0)));
        for (int b = 0; b < BRANCHES; b++) {
            read(advised, b);
            assertTrue(loaded(advised, 0), "branch 0 is in use, so others go first (after branch " + b + ")");
        }
        assertFalse(loaded(advised, 1), "branch 1 went in its place");
    }

    @Test
    void anAdvisorIsAdviceNotAVeto() {
        DefaultPartitionManager manager = open(2, partition -> true); // everything in use
        for (int b = 0; b < BRANCHES; b++) {
            read(manager, b);
        }
        long resident = branchIds.stream().filter(id -> {
            Partition partition = manager.partitionById(id);
            return partition != null && partition.isLoaded();
        }).count();
        assertTrue(resident < BRANCHES, "the budget still evicts, though every branch is in use");
    }

    @Test
    void currentGivesTheLiveObjectForADeadCopy() {
        DefaultPartitionManager manager = open(2, null);
        EObject branch = mm.many(root(manager), mm.branches).get(0);
        assertSame(branch, manager.current(branch), "a live object is itself");

        read(manager, 1);
        read(manager, 2); // the pass evicts branches 0 and 1
        assertFalse(loaded(manager, 0));
        assertTrue(branch.eIsProxy(), "the branch the application kept is a dead copy");

        EObject live = manager.current(branch);
        assertNotSame(branch, live);
        assertFalse(live.eIsProxy());
        assertEquals("Branch 0", mm.getName(live));
        assertTrue(loaded(manager, 0), "current loaded its partition");
        assertNull(manager.current(null));
    }

    @Test
    void currentFindsAnObjectWhosePartitionWasMergedAway() {
        DefaultPartitionManager setup = open(2, null);
        EObject shelf = mm.create(mm.shelf);
        mm.add(mm.many(root(setup), mm.branches).get(0), mm.shelves, shelf);
        setup.save();

        DefaultPartitionManager session = open(2, null);
        EObject kept = mm.many(mm.many(root(session), mm.branches).get(0), mm.shelves).get(0);
        read(session, 1);
        read(session, 2); // evicts branch 0: the shelf the session kept is a dead copy
        assertTrue(kept.eIsProxy());

        EObject branch = mm.many(root(session), mm.branches).get(0);
        session.inlinePartition(session.partitionOf(branch)); // branch 0 into the root's partition; its file goes
        assertFalse(java.nio.file.Files.exists(tmp.resolve(file(branchIds.get(0)))),
                "the partition the dead copy names is stored no longer");
        assertTrue(kept.eIsProxy());

        EObject live = session.current(kept);
        assertNotNull(live, "the shelf moved; it was not deleted");
        assertFalse(live.eIsProxy());
        assertSame(branch, live.eContainer());
    }

    @Test
    void currentIsNullForAnObjectDeletedSince() {
        DefaultPartitionManager setup = open(2, null);
        EObject shelf = mm.create(mm.shelf);
        mm.add(mm.many(root(setup), mm.branches).get(0), mm.shelves, shelf);
        setup.save();

        DefaultPartitionManager session = open(2, null);
        EObject kept = mm.many(mm.many(root(session), mm.branches).get(0), mm.shelves).get(0);
        read(session, 1);
        read(session, 2); // evicts branch 0: the shelf the session kept is a dead copy
        assertTrue(kept.eIsProxy());

        DefaultPartitionManager other = LibraryManagers.branchFragmenting(base, mm); // another session deletes it
        mm.many(mm.many(other.attachModel(rootId).root(), mm.branches).get(0), mm.shelves).clear();
        other.save();

        assertNull(session.current(kept), "the shelf is gone from the stored branch");
    }
}
