package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * A seeded, randomized <b>differential</b> property for the maintenance invariant (spec §6.4): after
 * any sequence of supported edits, incremental maintenance must produce the <em>same</em> partitioning
 * that a from-scratch {@code partition()} of the resulting model produces. These are two independent
 * code paths — the incremental {@link com.humanfactor.emf.partitioning.maintenance.DefaultMaintenanceCore}
 * driven by the change source at {@code save()}, versus the batch partitioner — so divergence over
 * random edit streams is a real bug, not a re-assertion of one implementation against itself.
 *
 * <p>Each seed drives a fixed number of edits drawn only from the strategy-supported set (add a
 * fragment root, add an intra-partition child, remove a fragment root, add a cross-reference); manual
 * structural ops (promote/inline) are covered separately by the equivalence and re-cut tests. Seeds
 * are fixed, so a failure is deterministically reproducible from the reported seed.
 */
class RandomizedMaintenanceInvariantTest {

    @ParameterizedTest(name = "seed={0}")
    @ValueSource(longs = {1, 2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47,
            101, 202, 303, 404, 505, 606, 707, 808, 909, 1234, 4321, 9999, 24680, 13579})
    void incrementalMaintenanceMatchesBatchRepartition(long seed, @TempDir Path tmp) {
        Random rnd = new Random(seed);
        LibraryMetamodel mm = new LibraryMetamodel();

        // --- Incremental path: build an empty model, partition, then apply random edits + save. ---
        URI incBase = URI.createFileURI(tmp.resolve("incremental").toString());
        DefaultPartitionManager inc = manager(incBase, mm);

        Resource mono = inc.resourceSet().createResource(incBase.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        mono.getContents().add(library);
        inc.partition(mono);

        Model model = new Model(mm, library);
        int edits = 6 + rnd.nextInt(15); // 6..20 edits
        for (int i = 0; i < edits; i++) {
            applyRandomEdit(model, rnd);
        }
        inc.save();

        Structure incremental = structureOf(inc);

        // --- Batch oracle: deep-copy the final model into one document and partition from scratch. ---
        URI batchBase = URI.createFileURI(tmp.resolve("batch").toString());
        DefaultPartitionManager batch = manager(batchBase, mm);
        Resource rebuilt = batch.resourceSet().createResource(batchBase.appendSegment("monolith.xmi"));
        rebuilt.getContents().add(EcoreUtil.copy(library)); // copy resolves the fragment proxies
        batch.partition(rebuilt);

        Structure fromScratch = structureOf(batch);

        assertEquals(fromScratch.partitionCount(), incremental.partitionCount(),
                "seed " + seed + ": incremental partition count diverged from a fresh re-partition");
        assertEquals(fromScratch.signatures(), incremental.signatures(),
                "seed " + seed + ": incremental object→partition grouping diverged from a fresh re-partition");
        // Disjointness/completeness sanity on the incremental result itself (§6.4).
        assertFalse(incremental.signatures().isEmpty(), "seed " + seed + ": model should have partitions");
        assertNoDuplicateMembers(incremental, seed);
    }

    // ---- random edits (only strategy-supported, grouping-affecting operations) --------------------

    private void applyRandomEdit(Model m, Random rnd) {
        LibraryMetamodel mm = m.mm;
        int choice = rnd.nextInt(100);
        if (choice < 35 || m.branches.isEmpty()) {
            // Add a fragment root (branch) with its own shelf → a new partition.
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "br" + m.nextId());
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            mm.add(m.library, mm.branches, branch);
            m.branches.add(branch);
            m.shelves.add(shelf);
        } else if (choice < 70) {
            // Add an intra-partition child (book) under a random existing branch's shelf.
            EObject shelf = m.shelves.get(rnd.nextInt(m.shelves.size()));
            EObject book = mm.create(mm.book);
            mm.setName(book, "bk" + m.nextId());
            mm.add(shelf, mm.books, book);
            m.books.add(book);
        } else if (choice < 85 && m.branches.size() > 1) {
            // Remove a fragment root → its partition should be dropped by maintenance.
            int idx = rnd.nextInt(m.branches.size());
            EObject branch = m.branches.remove(idx);
            @SuppressWarnings("unchecked")
            List<EObject> branchList = (List<EObject>) m.library.eGet(mm.branches);
            branchList.remove(branch);
            m.forgetSubtreeOf(branch);
        } else if (m.books.size() > 1) {
            // Add a cross-reference between two random books (does not change grouping).
            EObject from = m.books.get(rnd.nextInt(m.books.size()));
            EObject to = m.books.get(rnd.nextInt(m.books.size()));
            if (from != to) {
                mm.add(from, mm.relatedBooks, to);
            }
        }
    }

    // ---- canonical structure (id-independent) -----------------------------------------------------

    private record Structure(int partitionCount, Set<String> signatures, List<String> allMembers) {
    }

    private Structure structureOf(DefaultPartitionManager mgr) {
        Set<String> signatures = new TreeSet<>();
        List<String> allMembers = new ArrayList<>();
        for (Partition p : mgr.partitions()) {
            List<String> names = new ArrayList<>();
            // Attribute an object to a partition only if this partition's resource actually holds it.
            // A non-resolving getAllContents() still walks already-loaded cross-resource containment
            // (fragment children stay wired in memory after a save), so filter by resource membership
            // to avoid counting a child under both its own partition and its ancestor's.
            for (var it = EcoreUtil.getAllContents(p.root(), false); it.hasNext(); ) {
                EObject object = (EObject) it.next();
                if (object.eResource() != p.resource()) {
                    continue;
                }
                String name = nameOf(object);
                if (name != null) {
                    names.add(name);
                }
            }
            names.sort(null);
            allMembers.addAll(names);
            signatures.add(names.toString());
        }
        return new Structure(mgr.partitions().size(), signatures, allMembers);
    }

    /** Every named object lands in exactly one partition (disjointness, §6.4). */
    private void assertNoDuplicateMembers(Structure s, long seed) {
        Set<String> seen = new TreeSet<>();
        for (String name : s.allMembers()) {
            assertTrue(seen.add(name), "seed " + seed + ": object '" + name + "' appears in two partitions");
        }
    }

    private static String nameOf(EObject object) {
        EStructuralFeature name = object.eClass().getEStructuralFeature("name");
        return name == null ? null : (String) object.eGet(name);
    }

    private static DefaultPartitionManager manager(URI base, LibraryMetamodel mm) {
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return mgr;
    }

    /** The live model plus bookkeeping of the objects available to edit. */
    private static final class Model {
        final LibraryMetamodel mm;
        final EObject library;
        final List<EObject> branches = new ArrayList<>();
        final List<EObject> shelves = new ArrayList<>();
        final List<EObject> books = new ArrayList<>();
        private int counter;

        Model(LibraryMetamodel mm, EObject library) {
            this.mm = mm;
            this.library = library;
        }

        int nextId() {
            return counter++;
        }

        /** Drop tracked shelves/books that lived under a removed branch, so later edits don't touch them. */
        void forgetSubtreeOf(EObject branch) {
            Set<EObject> gone = new java.util.HashSet<>();
            for (var it = branch.eAllContents(); it.hasNext(); ) {
                gone.add(it.next());
            }
            shelves.removeIf(gone::contains);
            books.removeIf(gone::contains);
        }
    }
}
