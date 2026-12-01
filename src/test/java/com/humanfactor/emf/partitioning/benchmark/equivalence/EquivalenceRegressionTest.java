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
        // Eviction saved and unloaded a partition before save() reconciled it. A moved book was a proxy by
        // then, so its referrers were never rewritten ...
        "move, then evict|1000116|SHARDED|4|MOVE_BOOK olfp0-v4 olfp0-1en;EVICT_NOW",
        "move, evict, move again|1000101|ROOT|64|MOVE_BOOK olfol-i olfol-ma;EVICT_NOW;MOVE_BOOK olfol-i olfol-9x",
        // ... and a new branch was saved inside its parent's partition, never becoming a partition, while
        // references to its books named a location that no longer held them.
        "new branch, then evict|1000152|SHARDED|4|ADD_BRANCH nlfq0-8 Branch-nlfq0-8;SET_AUTHOR nlfq0-8b olfq0-4;"
                + "EVICT_NOW",
        "new branch, loan of its book, evict|1000181|ROOT|64|ADD_BRANCH nlfqt-69 Branch-nlfqt-69;"
                + "ADD_LOAN olfqt-9x nlfqt-76 nlfqt-69b olfqt-bn;EVICT_NOW",
        // A first fix kept every partition with an added object resident until the save; three of them and
        // the root filled B = 4, and the next partition loaded was evicted inside its own load.
        "added objects, then a lookup|1000020|SHARDED|4|ADD_LOAN olfmc-ai nlfmc-28 olfmc-1f4 olfmc-c1;"
                + "ADD_LOAN olfmc-cz nlfmc-31 olfmc-ks olfmc-ef;ADD_LOAN olfmc-81 nlfmc-33 olfmc-up olfmc-9e",
        "move, then an author change|1000040|SHARDED|4|MOVE_BOOK olfmw-60 olfmw-1c6;SET_AUTHOR olfmw-nh olfmw-14c",
    })
    void staysEquivalent(String name, long seed, HubPolicy hub, int budget, String ops) {
        List<Op> sequence = Arrays.stream(ops.split(";")).map(Op::parse).toList();
        Sequence.Cell cell = new Sequence.Cell(seed, 2_000, hub, budget, false, false, sequence.size());
        Sequence.Result result = Sequence.replay(cell, work.resolve("s"), sequence);
        assertTrue(result.applied() == sequence.size(), name + ": every operation applies (" + result.skipped() + " skipped)");
        assertNull(result.divergence(), () -> name + ": " + result.divergence());
    }
}
