// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Another session's commits ({@code OTHER}): this session refreshes what the other wrote and sees its edit, or, where
 * it has unsaved changes in the same partition, its save reports the conflict and the sequence ends.
 */
class OtherSessionTest {

    @TempDir
    Path tmp;

    @Test
    void anotherSessionsCommitIsSeenOnceRefreshed() {
        EquivalenceRun.Cell cell = EquivalenceRun.Cell.parse("seed 7, 500 objects, SHARDED, B = 4, S3");
        try (EquivalenceRun run = EquivalenceRun.start(cell, tmp)) {
            List<String> books = booksOfFirstBranch(run);
            long commits = EquivalenceRun.Totals.OTHER_COMMITS.get();

            run.apply(Op.parse("OTHER SET_ATTRIBUTE " + books.get(0) + " title Committed-elsewhere"));

            assertEquals(commits + 1, EquivalenceRun.Totals.OTHER_COMMITS.get(), "the other session committed");
            assertEquals(1, run.applied());
            run.apply(Op.parse("SAVE")); // compared, and saved over nothing of the other's
            run.finish();               // saved, reopened cold, compared: the edit is there
        }
    }

    @Test
    void anUnsavedChangeInThePartitionAnotherSessionCommitsConflictsAndEndsTheSequence() {
        EquivalenceRun.Cell cell = EquivalenceRun.Cell.parse("seed 7, 500 objects, SHARDED, B = 4, S3");
        try (EquivalenceRun run = EquivalenceRun.start(cell, tmp)) {
            List<String> books = booksOfFirstBranch(run);
            long conflicts = EquivalenceRun.Totals.CONFLICTS.get();

            run.apply(Op.parse("SET_ATTRIBUTE " + books.get(0) + " title Unsaved-here"));
            run.apply(Op.parse("OTHER SET_ATTRIBUTE " + books.get(1) + " title Committed-elsewhere"));
            run.apply(Op.parse("SAVE"));

            assertEquals(conflicts + 1, EquivalenceRun.Totals.CONFLICTS.get(),
                    "this session's save conflicted, without overwriting the other's commit");
            assertEquals(2, run.applied(), "the conflict ended the sequence: the save after it was not applied");
            run.finish();
        }
    }

    /** The IDs of the first branch's first two books, in the monolith. */
    private static List<String> booksOfFirstBranch(EquivalenceRun run) {
        Arm.Monolith monolith = run.monolith();
        for (EObject branch : monolith.mm.many(monolith.root(), monolith.mm.branches)) {
            List<EObject> books = monolith.mm.many(branch, monolith.mm.books);
            if (books.size() >= 2) {
                return List.of(Arm.idOf(books.get(0)), Arm.idOf(books.get(1)));
            }
        }
        throw new IllegalStateException("no branch with two books");
    }
}
