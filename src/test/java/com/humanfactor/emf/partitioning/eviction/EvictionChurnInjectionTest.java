package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.maintenance.PartitionDelta;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Adversarial eviction/reload churn (spec §7.3) against the guarantees the bulk-re-cut fix restored.
 * Where {@link EvictionTest} checks a single eviction pass, these tests drive continuous evict/reload
 * cycles under a tight budget and assert the framework-churn invariants hold throughout:
 *
 * <ul>
 *   <li>reloading a partition (XMI deserialization) and evicting one (unload) emit <b>no</b>
 *       maintenance deltas — churn is not a user edit;</li>
 *   <li>saving a partition scans its referrers <b>without resolving</b> cold neighbor partitions, so
 *       a save never drags the whole model back into memory;</li>
 *   <li>a cross-partition reference keeps resolving to the right target across many evict/reload
 *       cycles; and</li>
 *   <li>a bulk promote under a tight budget stays bounded and disjoint, and terminates (guards the
 *       reconciliation hang the fix removed).</li>
 * </ul>
 */
class EvictionChurnInjectionTest {

    @TempDir
    Path tmp;

    // --- churn must not feed maintenance --------------------------------------------------------

    @Test
    @Timeout(30)
    void reloadAndEvictChurnEmitsNoMaintenanceDeltas() {
        Fixture f = partitioned(6, 3);
        installBudget(f, 2);

        // Subscribe AFTER the initial partitioning, so only churn-era notifications are counted.
        List<PartitionDelta> churnDeltas = new ArrayList<>();
        f.mgr.accessStrategy().changeSource().subscribe(churnDeltas::add);

        // Round-robin over every branch several times: with budget 2 (+ protected root), each visit
        // evicts a cold partition and reloads the visited one — sustained deserialize/unload churn.
        boolean sawEviction = false;
        for (int pass = 0; pass < 4; pass++) {
            for (int b = 0; b < f.branchCount; b++) {
                readBook(f, b, 0); // resolves branch b's partition (deserializes it)
                sawEviction |= residentBranches(f) <= 3;
            }
        }

        assertTrue(sawEviction, "the budget should have forced evictions during the sweep");
        assertTrue(residentBranches(f) <= 3, "resident set stayed near the budget, not the whole model");
        assertEquals(List.of(), churnDeltas,
                "deserializing/unloading partitions during churn must emit no maintenance deltas");
    }

    // --- a save scan must not resolve cold neighbors --------------------------------------------

    @Test
    @Timeout(30)
    void savingAReferrerDoesNotResolveColdTargetPartitions() {
        Fixture f = partitioned(5, 2);
        installBudget(f, 2);

        // Warm branch 0 (the referrer holding the cross-reference); keep it and the root resident,
        // evict everything else — crucially, get the target's handle by id so we never navigate (and
        // thereby resolve/reload) it.
        EObject referrerBook = readBook(f, 0, 0);
        Partition referrer = f.mgr.partitionOf(referrerBook);
        Partition target = f.mgr.partitionById(f.branchId.get("B3"));
        evictAllExcept(f, referrer);
        assertFalse(target.isLoaded(), "precondition: the cross-reference target partition is cold");

        // Edit the referrer partition and save: this runs the inter-partition-target / referrer scans.
        f.mm.setName(referrerBook, "edited-referrer");
        f.mgr.save();

        assertFalse(target.isLoaded(),
                "a save's membership scan must not force-load a cold referenced partition (non-resolving traversal)");
    }

    // --- cross-partition references survive churn -----------------------------------------------

    @Test
    @Timeout(30)
    void crossPartitionReferenceSurvivesRepeatedEvictionChurn() {
        Fixture f = partitioned(6, 2);
        installBudget(f, 2);

        for (int cycle = 0; cycle < 5; cycle++) {
            evictAllBranches(f); // start each cycle cold
            EObject book = readBook(f, 0, 0); // load branch 0, then follow relatedBooks into branch 3
            @SuppressWarnings("unchecked")
            EList<EObject> related = (EList<EObject>) book.eGet(f.mm.relatedBooks);
            assertEquals(1, related.size(), "cycle " + cycle + ": the cross-reference is still present");
            assertEquals(f.crossRefTargetName, f.mm.getName(related.get(0)),
                    "cycle " + cycle + ": the cross-partition reference resolves to the same target after churn");
        }
    }

    // --- bulk promote under a tight budget stays bounded, disjoint, and terminates --------------

    @Test
    @Timeout(30)
    void bulkPromoteUnderTightBudgetStaysBoundedAndDisjoint() {
        Fixture f = partitioned(6, 4);
        installBudget(f, 3);

        long peakResident = 0;
        EList<EObject> branches = branches(f);
        for (int b = 0; b < f.branchCount; b++) {
            EObject shelf = (EObject) list(branches.get(b), f.mm.shelves).get(0);
            for (EObject book : new ArrayList<>(list(shelf, f.mm.books))) {
                f.mgr.promoteToPartition(book); // split each book into its own partition
            }
            f.mgr.save(); // checkpoint this branch; eviction can shed it next
            peakResident = Math.max(peakResident, residentTotal(f));
        }

        assertTrue(peakResident <= 3 + 3,
                "peak resident stayed near the budget during the bulk promote: " + peakResident);
        assertEquals(1 + f.branchCount + f.branchCount * f.booksPerBranch, f.mgr.partitions().size(),
                "root + branches + one partition per promoted book");
        assertNoObjectInTwoPartitions(f);
    }

    // --- fixture --------------------------------------------------------------------------------

    private record Fixture(DefaultPartitionManager mgr, Partition root, LibraryMetamodel mm, URI base,
                           EObject library, int branchCount, int booksPerBranch, String crossRefTargetName,
                           java.util.Map<String, String> branchId) {
    }

    /** A per-branch/per-book library with an inter-partition cross-reference (branch 0 book 0 → branch 3 book 0). */
    private Fixture partitioned(int branchCount, int booksPerBranch) {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        int id = 0;
        EObject b0book0 = null;
        EObject b3book0 = null;
        for (int b = 0; b < branchCount; b++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "B" + b);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            for (int k = 0; k < booksPerBranch; k++) {
                EObject book = mm.create(mm.book);
                mm.setName(book, "bk" + (id++));
                mm.add(shelf, mm.books, book);
                if (b == 0 && k == 0) {
                    b0book0 = book;
                }
                if (b == 3 && k == 0) {
                    b3book0 = book;
                }
            }
            mm.add(library, mm.branches, branch);
        }
        String crossRefTargetName = null;
        if (b0book0 != null && b3book0 != null) {
            mm.add(b0book0, mm.relatedBooks, b3book0); // inter-partition once branches fragment
            crossRefTargetName = mm.getName(b3book0);
        }
        mono.getContents().add(library);

        Partition root = mgr.partition(mono);

        // Record each branch partition's id by branch name while everything is still resident, so
        // tests can grab a partition handle later without navigating (which would resolve/reload it).
        java.util.Map<String, String> branchId = new java.util.HashMap<>();
        for (Partition p : mgr.partitions()) {
            if (!p.id().equals(root.id())) {
                branchId.put(mm.getName(p.root()), p.id());
            }
        }
        return new Fixture(mgr, root, mm, base, library, branchCount, booksPerBranch, crossRefTargetName, branchId);
    }

    private void installBudget(Fixture f, int budget) {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(budget); // root auto-protected so we can always navigate from it
        f.mgr.installEviction(eviction);
    }

    private EList<EObject> branches(Fixture f) {
        return list(f.library, f.mm.branches);
    }

    @SuppressWarnings("unchecked")
    private static EList<EObject> list(EObject owner, EStructuralFeature feature) {
        return (EList<EObject>) owner.eGet(feature);
    }

    /** Resolve branch b's book k from the model root (forces the partition to load). */
    private EObject readBook(Fixture f, int b, int k) {
        EObject branch = branches(f).get(b);            // resolves the branch proxy
        EObject shelf = list(branch, f.mm.shelves).get(0);
        return list(shelf, f.mm.books).get(k);
    }

    /** Force eviction of every branch partition (root stays, being auto-protected and pinned here). */
    private void evictAllBranches(Fixture f) {
        evictAllExcept(f, f.root);
    }

    /** Evict every partition except the root and {@code keep} (pinned), via a budget-0 pressure pass. */
    private void evictAllExcept(Fixture f, Partition keep) {
        DefaultEvictionManager e = new DefaultEvictionManager();
        e.setResidentBudget(0);
        e.pin(f.root); // keep the navigation origin resident
        e.pin(keep);
        new ArrayList<>(f.mgr.partitions()).forEach(e::touch);
        e.onMemoryPressure();
    }

    private long residentBranches(Fixture f) {
        return f.mgr.partitions().stream()
                .filter(p -> !p.id().equals(f.root.id()))
                .filter(Partition::isLoaded).count();
    }

    private long residentTotal(Fixture f) {
        return f.mgr.partitions().stream().filter(Partition::isLoaded).count();
    }

    private void assertNoObjectInTwoPartitions(Fixture f) {
        Set<String> seen = new HashSet<>();
        for (Partition p : f.mgr.partitions()) {
            for (var it = EcoreUtil.getAllContents(p.root(), false); it.hasNext(); ) {
                EObject o = (EObject) it.next();
                if (o.eResource() != p.resource()) {
                    continue;
                }
                EStructuralFeature nameFeat = o.eClass().getEStructuralFeature("name");
                if (nameFeat == null) {
                    continue;
                }
                String name = (String) o.eGet(nameFeat);
                if (name != null) {
                    assertTrue(seen.add(name), "object '" + name + "' appears in two partitions");
                }
            }
        }
    }
}
