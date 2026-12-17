// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;

/**
 * The crash check inside saves ({@link EquivalenceRun#checkCrashesInsideSaves}): after each of Tessera's storage
 * writes, the stored model is read cold, as a process would read it after a crash there. A save of several partitions
 * is not atomic (docs/partitions.md, "What a save guarantees"; docs/research/proposal-save-journal.md), so today a
 * crash part way through one can leave a model that never was. These tests show the check finds that, and finds
 * nothing where a save writes one file.
 */
class CrashInsideSaveTest {

    private static final long OBJECTS = 66;

    @TempDir
    Path tmp;

    /** An edit to one partition saves one file: a crash before or after it leaves a model that was. */
    @Test
    void anEditToOnePartitionSavesWholeAtEveryCrashPoint() {
        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 64);
        try (EquivalenceRun run = EquivalenceRun.start(cell, tmp)) {
            run.checkCrashesInsideSaves(true); // a torn crash point would fail the run here
            ExhaustiveSequences.Focus focus = ExhaustiveSequences.Focus.of(run.monolith());
            run.apply(Op.parse("SET_ATTRIBUTE " + focus.book() + " title Edited"));
            run.apply(Op.parse("SAVE"));
            assertTrue(run.crashPoints() > 0, "the save wrote, and each write was a crash point");
            assertEquals(0, run.crashTorn());
            assertEquals(0, run.crashUnreadable());
            assertNull(run.firstTorn());
        }
    }

    /**
     * A book moved from one branch's partition to another's saves two partition files and the sidecars: a crash
     * between them leaves the book in both partitions, or in neither, a model that never was. This is today's gap,
     * which a crash-consistent save would close: then this test changes to expect no torn crash point.
     */
    @Test
    void aMoveAcrossPartitionsCanBeTornByACrashInsideItsSaveToday() {
        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 64);
        try (EquivalenceRun run = EquivalenceRun.start(cell, tmp)) {
            run.checkCrashesInsideSaves(false); // counted, not failed
            ExhaustiveSequences.Focus focus = ExhaustiveSequences.Focus.of(run.monolith());
            run.apply(Op.parse("MOVE_BOOK " + focus.book() + " " + focus.other()));
            run.apply(Op.parse("SAVE"));
            assertTrue(run.crashPoints() >= 2, "two partitions written, at least: " + run.crashPoints());
            assertTrue(run.crashTorn() + run.crashUnreadable() > 0, "no torn crash point among "
                    + run.crashPoints());
            assertNotNull(run.firstTorn());
            assertTrue(run.firstTorn().startsWith("a crash after write "), run.firstTorn());
        }
    }

    /** Random sequences, on files and on the object store: the check runs through all of them, counting. */
    @Test
    void randomSequencesAreCheckedAtEveryWrite() {
        long points = 0;
        long torn = 0;
        for (EquivalenceRun.Storage storage : EquivalenceRun.Storage.values()) {
            for (long seed = 1; seed <= 4; seed++) {
                EquivalenceRun.Cell cell = new EquivalenceRun.Cell(seed, OBJECTS, HubPolicy.SHARDED, 4, storage);
                try (EquivalenceRun run = EquivalenceRun.start(cell, tmp)) {
                    run.checkCrashesInsideSaves(false);
                    Random random = new Random(seed);
                    for (int i = 0; i < 30; i++) {
                        Op op = run.generate(random);
                        if (op.type() == Op.Type.FAULT || op.type() == Op.Type.FAULT_READ
                                || op.type() == Op.Type.OTHER) {
                            continue; // a crash point is judged only where nothing else interrupted the operation
                        }
                        run.apply(op);
                    }
                    run.finish();
                    points += run.crashPoints();
                    torn += run.crashTorn() + run.crashUnreadable();
                }
            }
        }
        assertTrue(points > 0, "crash points were judged");
        assertTrue(torn <= points);
    }
}
