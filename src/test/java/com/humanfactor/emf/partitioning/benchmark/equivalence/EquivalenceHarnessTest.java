// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;

/**
 * The equivalence harness tested on itself, not on Tessera: the arms agree on an unedited model; a
 * divergence an arm is made to commit is found and shrunk to the one operation that caused it; a
 * sequence is deterministic; and the dump after a reopen catches a reference that no longer resolves.
 */
class EquivalenceHarnessTest {

    @TempDir
    Path work;

    private static Sequence.Cell cell(boolean handSplit, int budget, int ops) {
        return new Sequence.Cell(4242, 500, HubPolicy.SHARDED, budget, false, handSplit, ops);
    }

    @Test
    void everyArmBuildsAndReopensTheSameModel() {
        Sequence.Result result = Sequence.run(cell(true, 4, 0), work.resolve("s"));
        assertNull(result.divergence(), () -> String.valueOf(result.divergence()));
        assertEquals(1, result.checkpoints(), "the closing save, reopen and resolving dump");
        assertTrue(result.modelObjects() > 400);
    }

    @Test
    void aDivergenceIsFoundAndShrunkToTheOperationThatCausedIt() {
        // Tessera "forgets" every attribute edit; nothing else differs.
        Sequence.faultForTesting = (arm, op) -> arm.name.equals("tessera") && op.type() == Op.Type.SET_ATTRIBUTE;
        try {
            Sequence.Cell cell = cell(true, 64, 60);
            Sequence.Result result = Sequence.run(cell, work.resolve("run"));
            assertNotNull(result.divergence(), "attribute edits within 60 operations, then a dump, must expose it");
            assertEquals("tessera", result.divergence().arm());

            List<Op> minimal = Sequence.shrink(cell, work.resolve("shrink"), result.ops());
            assertEquals(1, minimal.size(), "shrunk to one operation: " + minimal);
            assertEquals(Op.Type.SET_ATTRIBUTE, minimal.get(0).type());
            assertNotNull(Sequence.replay(cell, work.resolve("again"), minimal).divergence(), "and it reproduces");
        } finally {
            Sequence.faultForTesting = null;
        }
    }

    @Test
    void aSequenceIsDeterministic() {
        Sequence.Cell cell = cell(true, 4, 40);
        Sequence.Result first = Sequence.run(cell, work.resolve("a"));
        Sequence.Result second = Sequence.run(cell, work.resolve("b"));
        assertEquals(first.ops(), second.ops());
        assertEquals(first.digest(), second.digest());
        assertTrue(first.unloads() > 0, "B = 4 evicts: the manipulation check");
        Sequence.Result replayed = Sequence.replay(cell, work.resolve("c"), first.ops());
        assertEquals(first.digest(), replayed.digest(), "replaying the recorded operations is the same run");
    }

    /** A reopened arm lets its closed model go: kept, 20 reopens of a 10⁵-object model ran a deep-tier fork out of heap. */
    @Test
    void aReopenedArmLetsItsClosedModelGo() {
        LibraryMetamodel mm = LibraryMetamodel.dynamic();
        ExtendedLibraryGenerator.Config model = cell(false, 4, 0).model();
        List<Arm> arms = List.of(new Arm.Monolith(mm, work.resolve("m"), model),
                new Arm.Tessera(mm, work.resolve("t"), model, 4));
        for (Arm arm : arms) {
            WeakReference<EObject> closed = new WeakReference<>(arm.root());
            arm.reopen();
            assertTrue(collected(closed), arm.name + ": the model before the reopen is unreachable");
            assertTrue(arm.loads() > 1, arm.name + ": loads before and after the reopen are still counted");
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

    @Test
    void theResolvingDumpMarksAReferenceThatNoLongerResolves() {
        LibraryMetamodel mm = LibraryMetamodel.dynamic();
        Arm.Monolith monolith = new Arm.Monolith(mm, work.resolve("m"), cell(false, 64, 0).model());
        EObject root = monolith.root();
        EObject book = mm.many(mm.many(root, mm.branches).get(1), mm.books).get(0);
        EObject stale = mm.create(mm.writer);
        ((InternalEObject) stale).eSetProxyURI(URI.createURI("nowhere.xmi#ghost"));
        book.eSet(mm.bookAuthor, stale);

        assertTrue(Dump.of(root, false).stream().anyMatch(l -> l.contains("author->ghost")), "unresolved: the proxy's ID");
        assertTrue(Dump.of(root, true).stream().anyMatch(l -> l.contains("author->!ghost")), "resolving: marked dangling");
        assertFalse(Dump.of(root, true).stream().anyMatch(l -> l.contains("author->ghost")));
    }
}
