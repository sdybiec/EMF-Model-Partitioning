package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.access.ModelAccessStrategy;
import com.humanfactor.emf.partitioning.access.PlainModelAccessStrategy;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * The strategy-equivalence cross-check (spec §11.4, §12): the plain (eager) and EMF Transaction
 * (batched) change sources must drive maintenance to the <b>same partitioning</b>. Both feed the same
 * core off a normalized delta stream, so an identical workload must yield identical partition
 * structure — divergence means one source silently does less (or different) work.
 *
 * <p>This runs one workload — initial partitioning, an incremental add picked up by the change source,
 * and a manual {@code promoteToPartition} (§14) — under each strategy over its own store, then diffs
 * the resulting structure: partition count, the grouping of objects into partitions, and a
 * cross-partition reference. (xmi:ids are per-run UUIDs, so the comparison canonicalizes by the
 * model's own stable names rather than comparing raw bytes.)
 *
 * <p>Compiled and run only under the {@code emf-transaction} Maven profile — it needs both strategies.
 */
class EquivalenceCrossCheckTest {

    @TempDir
    Path tmp;

    /** The canonical, id-independent shape of a partitioned model, for cross-strategy comparison. */
    private record Structure(int partitionCount, Set<String> partitionSignatures, String crossRefTarget) {
    }

    @Test
    void plainAndTransactionStrategiesProduceIdenticalPartitioning() {
        Structure plain = runWorkload(rs -> new PlainModelAccessStrategy(), tmp.resolve("plain"));
        Structure txn = runWorkload(EmfTransactionModelAccessStrategy::over, tmp.resolve("txn"));

        assertEquals(plain.partitionCount(), txn.partitionCount(),
                "both strategies materialize the same number of partitions");
        assertEquals(plain.partitionSignatures(), txn.partitionSignatures(),
                "both strategies group the same objects into the same partitions");
        assertEquals(plain.crossRefTarget(), txn.crossRefTarget(),
                "the cross-partition reference resolves to the same target under both strategies");

        // Sanity: the workload actually produced a non-trivial layout (guards against both sides being
        // vacuously empty, which would make the equality assertions meaningless).
        assertTrue(plain.partitionCount() >= 6, "workload yields root + branches + a promoted book: "
                + plain.partitionSignatures());
        assertEquals("C2", plain.crossRefTarget(), "A1 references C2 across a boundary");
    }

    /**
     * Build the model, partition it, apply the same edits, save, and read back the canonical structure
     * — every model mutation and read routed through the access strategy so it runs identically under
     * the plain and transactional domains.
     */
    private Structure runWorkload(Function<ResourceSet, ModelAccessStrategy> strategy, Path dir) {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager mgr = new DefaultPartitionManager(base, strategy);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        // Build a deterministic model: 3 branches (A,B,C), each with one shelf of two named books,
        // and a cross-partition reference A1 -> C2. All inside a write so the transactional domain is
        // satisfied; the plain strategy simply runs the action.
        EObject[] a1 = new EObject[1];
        EObject[] c2 = new EObject[1];
        Resource[] mono = new Resource[1];
        EObject[] libraryHolder = new EObject[1];
        mgr.accessStrategy().write(() -> {
            EObject library = mm.create(mm.library);
            for (String b : List.of("A", "B", "C")) {
                EObject branch = mm.create(mm.branch);
                mm.setName(branch, "branch" + b);
                EObject shelf = mm.create(mm.shelf);
                mm.add(branch, mm.shelves, shelf);
                for (int i = 1; i <= 2; i++) {
                    EObject book = mm.create(mm.book);
                    mm.setName(book, b + i);
                    mm.add(shelf, mm.books, book);
                    if (b.equals("A") && i == 1) {
                        a1[0] = book;
                    }
                    if (b.equals("C") && i == 2) {
                        c2[0] = book;
                    }
                }
                mm.add(library, mm.branches, branch);
            }
            mm.add(a1[0], mm.relatedBooks, c2[0]); // cross-partition once branches fragment
            Resource m = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
            m.getContents().add(library);
            mono[0] = m;
            libraryHolder[0] = library;
        });

        mgr.partition(mono[0]);

        // Incremental edit observed by the change source: a fourth branch with one book.
        mgr.accessStrategy().write(() -> {
            EObject branchD = mm.create(mm.branch);
            mm.setName(branchD, "branchD");
            EObject shelf = mm.create(mm.shelf);
            mm.add(branchD, mm.shelves, shelf);
            EObject book = mm.create(mm.book);
            mm.setName(book, "D1");
            mm.add(shelf, mm.books, book);
            mm.add(libraryHolder[0], mm.branches, branchD);
        });

        // Manual structural promote (§14): pull book A1 into its own partition.
        mgr.promoteToPartition(a1[0]);

        mgr.save();

        return mgr.accessStrategy().read(() -> canonicalize(mgr, mm, a1[0]));
    }

    /** Reduce a partitioned model to its id-independent structure. */
    private Structure canonicalize(DefaultPartitionManager mgr, LibraryMetamodel mm, EObject a1) {
        Set<String> signatures = new TreeSet<>();
        for (Partition p : mgr.partitions()) {
            signatures.add(membershipSignature(p));
        }
        String crossRefTarget = firstRelatedBookName(mm, a1);
        return new Structure(mgr.partitions().size(), signatures, crossRefTarget);
    }

    /** A partition's signature: the sorted names of the named objects its own resource holds. */
    private String membershipSignature(Partition partition) {
        List<String> names = new ArrayList<>();
        // Filter by resource membership: a non-resolving getAllContents() still traverses already-loaded
        // fragment children, so restrict to objects this partition's resource actually contains.
        for (var it = EcoreUtil.getAllContents(partition.root(), false); it.hasNext(); ) {
            EObject object = (EObject) it.next();
            if (object.eResource() != partition.resource()) {
                continue;
            }
            String name = nameOf(object);
            if (name != null) {
                names.add(name);
            }
        }
        names.sort(null);
        return names.toString(); // e.g. "[C1, C2]" — order-independent, id-independent
    }

    private static String nameOf(EObject object) {
        EStructuralFeature name = object.eClass().getEStructuralFeature("name");
        return name == null ? null : (String) object.eGet(name);
    }

    @SuppressWarnings("unchecked")
    private static String firstRelatedBookName(LibraryMetamodel mm, EObject book) {
        List<EObject> related = (List<EObject>) book.eGet(mm.relatedBooks);
        return related.isEmpty() ? null : nameOf(related.get(0));
    }
}
