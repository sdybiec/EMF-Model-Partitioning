// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.examples.tutorial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.examples.extlib.Library;

/**
 * Doc-test for the developer tutorial ({@code docs/tutorial.md}). Runs every step of
 * {@link LibraryTutorial} and asserts the behavior the prose claims — partitioning into files,
 * lazy cold loading, transparent cross-partition navigation, bounded memory, and incremental
 * re-partitioning — so the tutorial cannot drift from what the framework actually does.
 */
class LibraryTutorialTest {

    @Test
    void tutorialCoreLoopBehavesAsDocumented(@TempDir Path tmp) {
        LibraryTutorial tutorial = new LibraryTutorial(tmp);

        // Step 1: 6 branches → root + 6 branch partitions.
        Partition root = tutorial.step1Partition(6, 5);
        assertEquals(7, tutorial.manager().partitions().size(), "root + one partition per branch");

        // Step 2: cold start is 1 resident (root); a touch loads one branch; following a
        // cross-partition reference loads a second — lazy, not whole-model.
        LibraryTutorial.ColdQuery cold = tutorial.step2QueryCold(root);
        assertEquals(1, cold.residentAtStart(), "cold start: only the pinned root is resident");
        assertEquals(2, cold.residentAfterTouch(), "touching a branch loads exactly one partition");
        assertEquals(3, cold.residentAfterCrossRef(), "following the cross-partition author loads branch 0");
        assertEquals("Author B0", cold.crossRefAuthorName(), "cross-partition reference resolved to the live author");

        // Step 3: with a budget of 2, visiting all 6 branches keeps the resident set bounded.
        long resident = tutorial.step3BoundMemory(root, 2);
        assertTrue(resident <= 3, "resident stays bounded near the budget, not 7: was " + resident);

        // Step 4: adding a branch and saving materializes exactly one new partition.
        LibraryTutorial.Maintenance maint = tutorial.step4EditAndSave(root);
        assertTrue(maint.pendingBeforeSave(), "the edit registered pending maintenance");
        assertEquals(maint.partitionsBefore() + 1, maint.partitionsAfter(), "one new partition materialized on save");

        // The model is still fully navigable through typed getters after all of the above.
        Library system = (Library) root.root();
        assertFalse(system.getBranches().isEmpty(), "the system library still has branches");
        assertEquals("Metropolitan Library System", system.getName());
    }
}
