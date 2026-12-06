// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.util.InternalEList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * The equivalence harness tested on itself, not on Tessera: the arms agree on an unedited model; a
 * divergence Tessera is made to commit is caught at the next checkpoint; split and merge change the
 * partitions but not the logical model; a move within a partition is told from one across partitions;
 * the invariants catch an inconsistent opposite; the dump after a reopen catches a reference that no
 * longer resolves; and a reopened arm lets its closed model go.
 */
class EquivalenceHarnessTest {

    @TempDir
    Path work;

    private static EquivalenceRun.Cell cell(int budget) {
        return new EquivalenceRun.Cell(4242, 500, HubPolicy.SHARDED, budget);
    }

    @Test
    void aCellNamesItsBookkeepingOnlyWhenItIsNotTheMaps() {
        EquivalenceRun.Cell emf = new EquivalenceRun.Cell(6, 500, HubPolicy.SHARDED, 4, EquivalenceRun.Storage.S3,
                EquivalenceRun.Access.PLAIN, EquivalenceRun.Eviction.FAIR, EquivalenceRun.Bookkeeping.EMF_BOOKKEEPING);
        assertEquals("seed 6, 500 objects, SHARDED, B = 4, S3, FAIR, EMF_BOOKKEEPING", emf.toString());
        assertEquals(emf, EquivalenceRun.Cell.parse(emf.toString()));
        assertEquals("seed 4242, 500 objects, SHARDED, B = 4", cell(4).toString());
        assertEquals(EquivalenceRun.Bookkeeping.MAP_BOOKKEEPING, EquivalenceRun.Cell.parse(cell(4).toString()).bookkeeping());
    }

    @Test
    void aManagerMadeForABookkeepingKeepsItAndTheSwitchIsPutBack() throws ReflectiveOperationException {
        String before = System.getProperty(EquivalenceRun.Bookkeeping.SWITCH);
        for (EquivalenceRun.Bookkeeping kind : EquivalenceRun.Bookkeeping.values()) {
            DefaultPartitionManager manager = kind.construct(
                    () -> new DefaultPartitionManager(URI.createFileURI(work.resolve(kind.name()).toString() + "/")));
            java.lang.reflect.Field field = DefaultPartitionManager.class.getDeclaredField("bookkeeping");
            field.setAccessible(true);
            String expected = kind == EquivalenceRun.Bookkeeping.EMF_BOOKKEEPING ? "EmfBookkeeping" : "MapBookkeeping";
            assertEquals(expected, field.get(manager).getClass().getSimpleName());
            assertEquals(before, System.getProperty(EquivalenceRun.Bookkeeping.SWITCH));
        }
    }

    @Test
    void aCellNamesItsSidecarFormatOnlyWhenItIsNotProperties() {
        EquivalenceRun.Cell xmi = cell(4).withSidecars(EquivalenceRun.Sidecars.XMI_SIDECARS);
        assertEquals("seed 4242, 500 objects, SHARDED, B = 4, XMI_SIDECARS", xmi.toString());
        assertEquals(xmi, EquivalenceRun.Cell.parse(xmi.toString()));
        EquivalenceRun.Cell all = new EquivalenceRun.Cell(6, 500, HubPolicy.SHARDED, 4, EquivalenceRun.Storage.S3,
                EquivalenceRun.Access.PLAIN, EquivalenceRun.Eviction.FAIR, EquivalenceRun.Bookkeeping.EMF_BOOKKEEPING,
                EquivalenceRun.Sidecars.BINARY_SIDECARS);
        assertEquals("seed 6, 500 objects, SHARDED, B = 4, S3, FAIR, EMF_BOOKKEEPING, BINARY_SIDECARS", all.toString());
        assertEquals(all, EquivalenceRun.Cell.parse(all.toString()));
        assertEquals(EquivalenceRun.Sidecars.PROPERTIES_SIDECARS,
                EquivalenceRun.Cell.parse(cell(4).toString()).sidecars());
        assertEquals(EquivalenceRun.Sidecars.XMI_SIDECARS, EquivalenceRun.Sidecars.of("xmi"));
        assertThrows(IllegalArgumentException.class, () -> EquivalenceRun.Sidecars.of("json"));
    }

    /** A cell's managers write a new store's sidecars in its format, and the switch is put back after making each. */
    @Test
    void aCellsStoreIsWrittenInItsSidecarFormat() throws java.io.IOException {
        String before = System.getProperty(EquivalenceRun.Sidecars.SWITCH);
        for (EquivalenceRun.Sidecars format : EquivalenceRun.Sidecars.values()) {
            List<String> shards;
            try (EquivalenceRun run = EquivalenceRun.start(cell(4).withSidecars(format), work.resolve(format.name()))) {
                run.finish();
                try (var files = Files.walk(work.resolve(format.name()))) { // before the run's close deletes them
                    shards = files.map(f -> f.getFileName().toString())
                            .filter(n -> n.startsWith("partition-catalog-")).toList();
                }
            }
            assertEquals(before, System.getProperty(EquivalenceRun.Sidecars.SWITCH));
            String extension = switch (format) {
                case PROPERTIES_SIDECARS -> ".properties";
                case XMI_SIDECARS -> ".sxmi";
                case BINARY_SIDECARS -> ".sbin";
            };
            assertFalse(shards.isEmpty(), format + ": the catalog is stored");
            assertTrue(shards.stream().allMatch(n -> n.endsWith(extension)), format + ": " + shards);
        }
    }

    @AfterEach
    void noFault() {
        EquivalenceRun.faultForTesting = null;
    }

    private static Op op(String line) {
        return Op.parse(line);
    }

    /** The first branch (not a writer region) of the monolith, and its first book. */
    private static EObject[] branchAndBook(EquivalenceRun run) {
        LibraryMetamodel mm = run.monolith().mm;
        for (EObject library : mm.many(run.monolith().root(), mm.branches)) {
            if (!String.valueOf(library.eGet(mm.libraryName)).startsWith("Writer region")
                    && !mm.many(library, mm.books).isEmpty()) {
                return new EObject[] {library, mm.many(library, mm.books).get(0)};
            }
        }
        throw new AssertionError("a branch with a book");
    }

    @Test
    void bothArmsBuildAndReopenTheSameModel() {
        try (EquivalenceRun run = EquivalenceRun.start(cell(4), work)) {
            run.finish();
            assertEquals(1, run.checkpoints(), "the closing save, reopen and resolving comparison");
        }
    }

    @Test
    void aDivergenceIsCaughtAtTheNextCheckpoint() {
        // Tessera "forgets" every attribute edit; nothing else differs.
        EquivalenceRun.faultForTesting = (arm, op) -> op.type() == Op.Type.SET_ATTRIBUTE;
        try (EquivalenceRun run = EquivalenceRun.start(cell(64), work)) {
            String book = Arm.idOf(branchAndBook(run)[1]);
            run.apply(op("SET_ATTRIBUTE " + book + " pages 1234")); // not a checkpoint: no comparison yet
            AssertionError mismatch = assertThrows(AssertionError.class, () -> run.apply(op("SAVE")));
            assertTrue(mismatch.getMessage().contains("pages=1234"), mismatch.getMessage());
        }
    }

    @Test
    void splitAndMergeChangeThePartitionsButNotTheModel() {
        try (EquivalenceRun run = EquivalenceRun.start(cell(4), work)) {
            EObject[] found = branchAndBook(run);
            String branch = Arm.idOf(found[0]);
            String book = Arm.idOf(found[1]);
            assertTrue(partitionFile(run, branch), "a branch is a partition");
            assertFalse(partitionFile(run, book), "a book is not");
            run.apply(op("SPLIT " + book));
            run.apply(op("SAVE"));
            assertTrue(partitionFile(run, book), "after a split and a save, the book is a partition of its own");
            run.apply(op("MERGE " + branch));
            run.apply(op("SAVE"));
            assertFalse(partitionFile(run, branch), "after a merge and a save, the branch's file is gone");
            assertTrue(run.tessera().librariesInRootPartition().contains(branch));
            run.apply(op("REOPEN"));
            run.finish();
            assertEquals(5, run.applied(), "every operation applied");
        }
    }

    /** Whether Tessera's store has a partition file for the object with {@code id}. */
    private static boolean partitionFile(EquivalenceRun run, String id) {
        URI uri = new DefaultPartitionUriResolver(Arm.base(run.tessera().dir)).partitionResourceUri(id);
        return Files.exists(Path.of(uri.toFileString()));
    }

    @Test
    void aMoveWithinThePartitionIsToldFromOneAcross() {
        try (EquivalenceRun run = EquivalenceRun.start(cell(64), work)) {
            EObject[] found = branchAndBook(run);
            String branch = Arm.idOf(found[0]);
            String book = Arm.idOf(found[1]);
            String root = Arm.idOf(run.monolith().root());
            long within = EquivalenceRun.Totals.MOVES_WITHIN.get();
            run.apply(op("MERGE " + branch));
            run.apply(op("MOVE_BOOK " + book + " " + root)); // the branch now shares the root's partition
            assertEquals(within + 1, EquivalenceRun.Totals.MOVES_WITHIN.get());
            run.apply(op("SAVE"));
            run.finish();
        }
    }

    @Test
    void generatedOperationsApplyAndEvict() {
        try (EquivalenceRun run = EquivalenceRun.start(cell(4), work)) {
            Random random = new Random(7);
            for (int i = 0; i < 60; i++) {
                run.apply(run.generate(random));
            }
            run.finish();
            assertTrue(run.applied() > 40, "most generated operations apply: " + run.applied());
            assertTrue(run.unloads() > 0, "B = 4 evicts: the manipulation check");
        }
    }

    @Test
    void theInvariantsCatchAnInconsistentOpposite() {
        try (EquivalenceRun run = EquivalenceRun.start(cell(64), work)) {
            LibraryMetamodel mm = run.monolith().mm;
            EObject book = branchAndBook(run)[1];
            EObject stranger = mm.create(mm.writer);
            mm.add(book.eContainer(), mm.writers, stranger);
            @SuppressWarnings("unchecked")
            InternalEList<EObject> books = (InternalEList<EObject>) stranger.eGet(mm.writerBooks);
            books.basicAdd(book, null); // one end only: the book's author is still its own writer
            List<String> violations = Invariants.violations(run.monolith().root(), 5);
            assertTrue(violations.stream().anyMatch(v -> v.startsWith("opposite:")), violations.toString());
        }
    }

    @Test
    void theResolvingDumpMarksAReferenceThatNoLongerResolves() {
        try (EquivalenceRun run = EquivalenceRun.start(cell(64), work)) {
            LibraryMetamodel mm = run.monolith().mm;
            EObject root = run.monolith().root();
            EObject book = branchAndBook(run)[1];
            EObject stale = mm.create(mm.writer);
            ((InternalEObject) stale).eSetProxyURI(URI.createURI("nowhere.xmi#ghost"));
            book.eSet(mm.bookAuthor, stale);

            assertTrue(Dump.of(root, false).stream().anyMatch(l -> l.contains("author->ghost")), "unresolved: the proxy's ID");
            assertTrue(Dump.of(root, true).stream().anyMatch(l -> l.contains("author->!ghost")), "resolving: marked dangling");
            assertFalse(Dump.of(root, true).stream().anyMatch(l -> l.contains("author->ghost")));
            assertTrue(Invariants.violations(root, 5).stream().anyMatch(v -> v.startsWith("dangling:")));
        }
    }

    /** A reopened arm lets its closed model go: kept, 20 reopens of a 10⁵-object model ran a long run out of heap. */
    @Test
    void aReopenedArmLetsItsClosedModelGo() {
        try (EquivalenceRun run = EquivalenceRun.start(cell(4), work)) {
            for (Arm arm : List.of(run.monolith(), run.tessera())) {
                WeakReference<EObject> closed = new WeakReference<>(arm.root());
                arm.reopen();
                assertTrue(collected(closed), arm.name + ": the model before the reopen is unreachable");
                assertTrue(arm.loads() > 1, arm.name + ": loads before and after the reopen are still counted");
            }
        }
    }

    private static boolean collected(WeakReference<?> ref) {
        for (int i = 0; i < 50 && ref.get() != null; i++) {
            System.gc();
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return ref.get() == null;
    }
}
