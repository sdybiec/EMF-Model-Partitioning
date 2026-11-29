// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.examples.tutorial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Doc-test for Part 2 of the tutorial ({@code docs/tutorial.md}). Runs every advanced chapter of
 * {@link AdvancedLibraryTutorial} and asserts the behavior the prose claims — S3 backend, optimistic
 * concurrency, bounded traversal, observability, live split/merge, and the granularity trade-off.
 */
class AdvancedLibraryTutorialTest {

    @Test
    void s3BackendRunsTheSameCodeOverAnObjectStore() {
        AdvancedLibraryTutorial.S3Result r = AdvancedLibraryTutorial.chapterS3ObjectStore();
        assertEquals(6, r.partitionFiles(), "root + 5 branch partitions, over S3");
        assertTrue(r.storeRequests() > 0, "the workload actually hit the object store");
        assertEquals("Book 2.0", r.bookTitleReadBack(), "read the right object back from S3");
    }

    @Test
    void optimisticConcurrencyDetectsConflictAndRetries() {
        AdvancedLibraryTutorial.ConcurrencyResult r = AdvancedLibraryTutorial.chapterOptimisticConcurrency();
        assertTrue(r.conflictDetected(), "the stale second save lost the compare-and-set");
        assertTrue(r.retrySucceeded(), "re-reading fresh state and re-applying succeeded");
        assertEquals("B-edit", r.finalTitle(), "no lost update: the retried write is durable");
    }

    @Test
    void wholeModelTraversalStaysWithinTheBudget() {
        AdvancedLibraryTutorial.TraversalResult r = AdvancedLibraryTutorial.chapterBoundedTraversal(tmpDir());
        assertEquals(8 * 5, r.booksVisited(), "every book was visited");
        assertEquals(r.booksVisited(), r.authorsResolved(), "every cross-partition author resolved");
        assertTrue(r.peakResident() <= r.budget() + 1,
                "resident set stayed near the budget: peak " + r.peakResident() + " vs budget " + r.budget());
    }

    @Test
    void statisticsAndReportExposeTuningSignal() {
        AdvancedLibraryTutorial.ObservabilityResult r = AdvancedLibraryTutorial.chapterObservability(tmpDir());
        assertEquals(7, r.partitionCount(), "root + 6 branches");
        assertTrue(r.cacheHitRatio() >= 0.0 && r.cacheHitRatio() <= 1.0, "hit ratio is a fraction");
        assertTrue(r.totalFileBytes() > 0, "on-disk bytes reported");
        assertTrue(r.reportText().length() > 0, "a report rendered");
    }

    @Test
    void partitionsSplitAndMergeLiveWithoutCorruption() {
        AdvancedLibraryTutorial.SplitMergeResult r = AdvancedLibraryTutorial.chapterLiveSplitMerge(tmpDir());
        assertEquals(r.before() + 1, r.afterSplit(), "promoting a book added one partition");
        assertEquals(r.before(), r.afterMerge(), "inlining it removed that partition again");
        assertTrue(r.stillConsistent(), "cross-partition author survived split and merge");
    }

    @Test
    void finerGranularityCostsMorePartitionsAndLoads() {
        AdvancedLibraryTutorial.GranularityBenchmark r = AdvancedLibraryTutorial.chapterRepartitionAndBenchmark(tmpDir());
        assertTrue(r.finePartitions() > r.coarsePartitions(),
                "per-book fragmentation yields far more partitions: " + r.finePartitions() + " vs " + r.coarsePartitions());
        assertTrue(r.fineAvgBytes() < r.coarseAvgBytes(), "finer partitions are smaller on average");
        assertTrue(r.fineColdLoads() >= r.coarseColdLoads(),
                "reaching one object costs at least as many loads when finer");
    }

    @TempDir
    Path tmp;

    private Path tmpDir() {
        return tmp;
    }
}
