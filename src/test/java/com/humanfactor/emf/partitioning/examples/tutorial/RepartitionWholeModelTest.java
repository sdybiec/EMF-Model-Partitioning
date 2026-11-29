// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.examples.tutorial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * Doc-test for the "re-cutting the whole model" procedure in configuration guide §2.2. Verifies the
 * offline rebuild: an existing per-branch model is re-cut to per-book granularity, yielding more
 * partitions while cross-partition references survive.
 */
class RepartitionWholeModelTest {

    @Test
    void recutsAnExistingModelToFinerGranularity(@TempDir Path tmp) {
        RepartitionWholeModel.Recut r = RepartitionWholeModel.recutToFinerGranularity(tmp);

        assertEquals(5, r.coarsePartitions(), "per-branch: root + 4 branches");
        assertTrue(r.finePartitions() > r.coarsePartitions(),
                "per-book fragmentation yields more partitions: " + r.finePartitions() + " vs " + r.coarsePartitions());
        assertEquals("Author B0", r.crossPartitionAuthor(),
                "the cross-partition author reference survived the re-cut");
    }

    @Test
    @Timeout(30) // guards against the maintenance-vs-load reconciliation hang this fix removed
    void streamingRecutStaysBoundedAndKeepsCrossPartitionReferences(@TempDir Path tmp) {
        RepartitionWholeModel.StreamingRecut r = RepartitionWholeModel.recutStreamingToFinerGranularity(tmp);

        assertEquals(9, r.coarsePartitions(), "per-branch: root + 8 branches");
        assertTrue(r.finePartitions() > 50, "per-book fragmentation yields many partitions: " + r.finePartitions());
        assertTrue(r.peakResident() <= r.budget() + 3,
                "peak resident stays near the budget, not the whole model: peak " + r.peakResident()
                        + " of " + r.finePartitions() + " (budget " + r.budget() + ")");
        assertEquals("Author B0", r.crossPartitionAuthor(),
                "cross-partition references survive a bounded, eviction-driven re-cut");
    }
}
