// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;

/**
 * The crash check inside saves ({@link EquivalenceRun#checkCrashesInsideSaves}): after each of Tessera's storage
 * writes, a copy of the storage is opened cold, as a process would open it after a crash there, recovering what the
 * save's journal left (docs/research/proposal-save-journal.md). With the journal, every crash point leaves the model
 * as it was before the save or as after it; without it, a move across partitions left one that never was.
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
     * A book moved from one branch's partition to another's saves two partition files and the sidecars. Before the
     * save's journal, a crash between them left a writer naming a book the stored model did not have
     * (docs/research/results/raw/2026-12-17-crash-inside-saves); with it, every crash point leaves the model whole.
     */
    @Test
    void aMoveAcrossPartitionsSavesWholeAtEveryCrashPoint() {
        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 64);
        try (EquivalenceRun run = EquivalenceRun.start(cell, tmp)) {
            run.checkCrashesInsideSaves(true);
            ExhaustiveSequences.Focus focus = ExhaustiveSequences.Focus.of(run.monolith());
            run.apply(Op.parse("MOVE_BOOK " + focus.book() + " " + focus.other()));
            run.apply(Op.parse("SAVE"));
            assertTrue(run.crashPoints() >= 2, "two partitions written, at least: " + run.crashPoints());
            assertEquals(0, run.crashTorn());
            assertEquals(0, run.crashUnreadable());
            assertNull(run.firstTorn());
        }
    }

    /** Random sequences, on files and on the object store: no crash point at any write leaves a torn model. */
    @Test
    void randomSequencesAreCheckedAtEveryWrite() {
        long points = 0;
        long torn = 0;
        for (EquivalenceRun.Storage storage : EquivalenceRun.Storage.values()) {
            for (long seed = 1; seed <= 4; seed++) {
                EquivalenceRun.Cell cell = new EquivalenceRun.Cell(seed, OBJECTS, HubPolicy.SHARDED, 4, storage);
                try (EquivalenceRun run = EquivalenceRun.start(cell, tmp)) {
                    run.checkCrashesInsideSaves(true);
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
        assertEquals(0, torn);
    }
}
