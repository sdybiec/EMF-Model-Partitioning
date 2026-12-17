// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;

/**
 * Every short sequence of the equivalence property's operations, with every failure point and every crash point
 * between operations ({@link ExhaustiveSequences}), at its CI size: every sequence of one or two operations, on a
 * tiny model, in a cell of each storage and access strategy, with XMI sidecars, the format Tessera writes from 2.0
 * (ADR 0017).
 *
 * <p>Deeper runs set {@code exhaustive.depth} (sequences), {@code exhaustive.faultDepth} (the sequences whose
 * every storage write is failed in turn), {@code exhaustive.cells} (cells as a regression case names them,
 * separated by {@code ;}) and {@code exhaustive.shard} ({@code k/n}: one of n disjoint parts of each cell's
 * sequences, to split a deep run over several processes). A sequence that diverges is written to {@code target/equivalence-failures} as a
 * regression case.
 */
class ExhaustiveSequencesTest {

    private static final int DEPTH = Integer.getInteger("exhaustive.depth", 2);
    private static final int FAULT_DEPTH = Integer.getInteger("exhaustive.faultDepth", 2);
    /** How long a sequence may be for each of its reads to be failed in turn too ({@code FAULT_READ}); none by default. */
    private static final int READ_FAULT_DEPTH = Integer.getInteger("exhaustive.readFaultDepth", 0);
    /** {@code k/n}: only shard k of n of each cell's sequences ({@link ExhaustiveSequences#explore}); all by default. */
    private static final String SHARD = System.getProperty("exhaustive.shard", "0/1");
    /** Tiny: 5 branches of 9 objects, the 20 shared writers and the root. */
    static final long OBJECTS = 66;

    @TempDir
    Path tmp;

    @AfterEach
    void unplant() {
        EquivalenceRun.faultForTesting = null;
    }

    @TestFactory
    Stream<DynamicTest> everyShortSequenceKeepsTheLogicalModel() {
        return cells().stream().map(cell -> DynamicTest.dynamicTest(cell.toString(), () -> {
            long started = System.nanoTime();
            int shard = Integer.parseInt(SHARD.split("/")[0].strip());
            int shards = Integer.parseInt(SHARD.split("/")[1].strip());
            ExhaustiveSequences.Result result =
                    ExhaustiveSequences.explore(cell, DEPTH, FAULT_DEPTH, READ_FAULT_DEPTH, tmp, 10, shard, shards);
            System.out.println("exhaustive: " + cell + (shards == 1 ? "" : ", shard " + SHARD) + ": depth " + DEPTH
                    + ", " + result.alphabet()
                    + " operations at the first step, " + result.sequences() + " sequences, " + result.faultRuns()
                    + " with a failed write (depth " + FAULT_DEPTH + ")"
                    + (READ_FAULT_DEPTH > 0 ? " or read (depth " + READ_FAULT_DEPTH + ")" : "") + ", "
                    + result.failures().size() + " diverged, "
                    + (System.nanoTime() - started) / 1_000_000 + " ms");
            if (DEPTH >= 2 && FAULT_DEPTH >= 2 && shards == 1) {
                assertTrue(result.faultRuns() > 0, "an edit and a save write: there are writes to fail");
            }
            if (!result.failures().isEmpty()) {
                Path failures = Path.of(System.getProperty("equivalence.failures", "target/equivalence-failures"));
                Files.createDirectories(failures);
                StringBuilder report = new StringBuilder();
                for (ExhaustiveSequences.Failure failure : result.failures()) {
                    Files.writeString(failures.resolve("exhaustive-" + System.nanoTime() + ".seq"), failure.regressionCase());
                    report.append('\n').append(failure.regressionCase()).append(failure.message()).append('\n');
                }
                throw new AssertionError(result.failures().size() + " of the sequences diverged (regression cases in "
                        + failures + "):" + report);
            }
        }));
    }

    private static List<EquivalenceRun.Cell> cells() {
        String named = System.getProperty("exhaustive.cells");
        List<EquivalenceRun.Cell> cells = new ArrayList<>();
        if (named != null && !named.isBlank()) {
            for (String cell : named.split(";")) {
                cells.add(EquivalenceRun.Cell.parse(cell.strip()));
            }
            return cells;
        }
        cells.add(new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.SHARDED, 4, EquivalenceRun.Storage.FILE));
        cells.add(new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 4, EquivalenceRun.Storage.S3));
        // ADR 0015's prototype on the same cell: the property draws it in every other combination.
        cells.add(new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 4, EquivalenceRun.Storage.S3,
                EquivalenceRun.Access.PLAIN, EquivalenceRun.Eviction.DEFAULT, EquivalenceRun.Bookkeeping.EMF_BOOKKEEPING));
        if (EquivalenceRun.Access.EMF_TRANSACTION.available()) {
            cells.add(new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.SHARDED, 4, EquivalenceRun.Storage.FILE,
                    EquivalenceRun.Access.EMF_TRANSACTION, EquivalenceRun.Eviction.DEFAULT));
        }
        return cells.stream().map(cell -> cell.withSidecars(EquivalenceRun.Sidecars.XMI_SIDECARS)).toList();
    }

    @Test
    void aTinyCellHasMoreBranchPartitionsThanTheSmallestBudgetKeeps() {
        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 4);
        assertEquals(5, cell.model().branches());
        assertEquals(9, cell.model().objectsPerBranch());
        assertEquals(89, new EquivalenceRun.Cell(1, 500, HubPolicy.ROOT, 4).model().objectsPerBranch(),
                "a cell of the property's size keeps the generator's default branches");
    }

    @Test
    void theFirstStepOffersEveryKindOfOperationOnce() {
        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 4, EquivalenceRun.Storage.S3);
        try (EquivalenceRun run = EquivalenceRun.start(cell, tmp)) {
            List<Op> candidates = ExhaustiveSequences.candidates(run, ExhaustiveSequences.Focus.of(run.monolith()));
            List<Op.Type> types = candidates.stream().map(Op::type).distinct().toList();
            for (Op.Type type : Op.Type.values()) {
                boolean offered = switch (type) {
                    case UNDO, REDO -> false; // not a transactional cell
                    case FAULT, FAULT_READ -> false; // every failure point is enumerated instead
                    case SELECT, SET_SELECTED -> false; // drawn only by runs made withEditor()
                    default -> true;
                };
                assertEquals(offered, types.contains(type), type + " in " + candidates);
            }
            assertEquals(candidates.size(), candidates.stream().distinct().count(), "no operation twice");
            assertEquals(candidates, ExhaustiveSequences.candidates(run, ExhaustiveSequences.Focus.of(run.monolith())),
                    "the same list from the same state");
        }
    }

    /** Depth 1 runs each candidate once; depth 2 each candidate after each. */
    @Test
    void everySequenceUpToTheDepthIsRunOnce() {
        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 64);
        ExhaustiveSequences.Result one = ExhaustiveSequences.explore(cell, 1, 0, tmp, 10);
        assertEquals(one.alphabet(), one.sequences());
        assertEquals(0, one.faultRuns());
        assertTrue(one.failures().isEmpty(), one.failures().toString());
    }

    /** The shards of a cell are disjoint, and together all its sequences. */
    @Test
    void theShardsOfACellTogetherAreItsSequences() {
        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 64);
        ExhaustiveSequences.Result whole = ExhaustiveSequences.explore(cell, 1, 0, tmp, 10);
        long inShards = 0;
        for (int shard = 0; shard < 3; shard++) {
            ExhaustiveSequences.Result part = ExhaustiveSequences.explore(cell, 1, 0, tmp, 10, shard, 3);
            assertTrue(part.sequences() >= whole.sequences() / 3 && part.sequences() <= whole.sequences() / 3 + 1,
                    "about a third: " + part);
            inShards += part.sequences();
        }
        assertEquals(whole.sequences(), inShards);
        assertEquals(0, ExhaustiveSequences.explore(cell, 2, 0, tmp, 10, 40, 41).sequences(),
                "a shard beyond the first operations has no sequence");
    }

    /**
     * Tessera "forgets" every attribute edit: the shortest sequence that shows it, one edit, is found, and nothing
     * that extends it is run.
     */
    @Test
    void aPlantedFaultIsFoundAtItsShortestSequence() {
        EquivalenceRun.faultForTesting = (arm, op) -> op.type() == Op.Type.SET_ATTRIBUTE;
        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 64);
        ExhaustiveSequences.Result result = ExhaustiveSequences.explore(cell, 2, 0, tmp, 100);
        assertFalse(result.failures().isEmpty());
        for (ExhaustiveSequences.Failure failure : result.failures()) {
            assertEquals(Op.Type.SET_ATTRIBUTE, failure.ops().get(failure.ops().size() - 1).type(), failure.toString());
        }
        assertEquals(2, result.failures().stream().filter(failure -> failure.ops().size() == 1).count(),
                "the two attribute edits of the first step, each once: " + result.failures());
        assertTrue(result.failures().get(0).regressionCase().contains("cell: " + cell));
    }

    /** A stored model that is not the saved one is what the crash check reports: here a partition file is gone. */
    @Test
    void theCrashCheckReadsTheStoredModelAfterEveryOperation() throws IOException {
        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(1, OBJECTS, HubPolicy.ROOT, 64);
        try (EquivalenceRun run = EquivalenceRun.start(cell, tmp)) {
            run.checkCrashes();
            run.apply(Op.parse("EVICT_NOW"));
            ExhaustiveSequences.Focus focus = ExhaustiveSequences.Focus.of(run.monolith());
            Path stored;
            try (Stream<Path> files = Files.walk(tmp)) {
                stored = files.filter(file -> file.getFileName().toString().startsWith(focus.other() + "."))
                        .findFirst().orElseThrow();
            }
            Files.delete(stored); // as if something had deleted a branch's partition behind the session
            AssertionError crash = assertThrows(AssertionError.class,
                    () -> run.apply(Op.parse("SET_ATTRIBUTE " + focus.book() + " title Edited")));
            assertTrue(crash.getMessage().contains("a crash after"), crash.getMessage());
        }
    }
}
