// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;

/**
 * Minimal sequences the equivalence suite found and shrunk, replayed on the cells they came from. Each
 * diverged before the Tessera fix named; each must stay equivalent.
 */
class EquivalenceRegressionTest {

    @TempDir
    Path work;

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        // CrossReferenceScanner.referencesAny resolved proxies while scanning, so under an eviction budget a
        // save threw ConcurrentModificationException.
        "save under eviction|1004|ROOT|4|ADD_LOAN orw-162 nrw-15 orw-rq orw-17f;MOVE_BOOK orw-14w orw-hc;"
                + "SET_ATTRIBUTE orw-f category Reference;SAVE",
        // Moving a book to another branch left referrers' proxies pointing at its old partition: a stale href
        // was saved, and after a reopen the writer's books no longer resolved.
        "move, then reopen|1000202|SHARDED|64|MOVE_BOOK olfre-uz olfre-fg;SAVE",
        // ... and before a save, removing the moved book could not clear it from its author's list.
        "move, then remove the branch|1000004|SHARDED|4|MOVE_BOOK olflw-18 olflw-1en;REMOVE_BRANCH olflw-1en",
        "move, then remove the book|1000164|SHARDED|4|MOVE_BOOK olfqc-ld olfqc-cz;REMOVE_BOOK olfqc-ld",
    })
    void staysEquivalent(String name, long seed, HubPolicy hub, int budget, String ops) {
        List<Op> sequence = Arrays.stream(ops.split(";")).map(Op::parse).toList();
        Sequence.Cell cell = new Sequence.Cell(seed, 2_000, hub, budget, false, false, sequence.size());
        Sequence.Result result = Sequence.replay(cell, work.resolve("s"), sequence);
        assertTrue(result.applied() == sequence.size(), name + ": every operation applies (" + result.skipped() + " skipped)");
        assertNull(result.divergence(), () -> name + ": " + result.divergence());
    }
}
