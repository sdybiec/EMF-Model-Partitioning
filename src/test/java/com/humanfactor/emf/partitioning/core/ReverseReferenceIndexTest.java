// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The reverse-reference index at the unit level (spec §9.4, ADR 0009).
 *
 * <p>Written because a mutation survived. Sharding the index (ADR 0009) leaves one row whose size is
 * the library — the root partition references every fragmented entity, so its entry is a single line
 * of every target id, measured at 586,271 characters on a 25,312-partition model. What keeps a save
 * from rewriting that row every time is the unchanged-check in {@link
 * ReverseReferenceIndex#setPartitionTargets}: a partition whose cross-references did not move does not
 * dirty its shard. Deleting that check left all 213 tests green, which means the claim was in the ADR
 * and the commit message and nowhere that would catch its removal.
 */
class ReverseReferenceIndexTest {

    @TempDir
    Path tmp;

    private ReverseReferenceIndex index() {
        ResourceSet rs = new ResourceSetImpl();
        return new ReverseReferenceIndex(rs.getURIConverter(), URI.createFileURI(tmp.toString()));
    }

    /**
     * The one that failed to exist. An edit that leaves a partition's cross-references alone must not
     * rewrite its row — which is the whole defence of the oversized root row.
     */
    @Test
    void recordingTheSameTargetsAgainWritesNothing() {
        ReverseReferenceIndex writing = index();
        writing.setPartitionTargets("p-root", Set.of("t-1", "t-2", "t-3"));
        assertEquals(1, writing.sidecarForTesting().save(), "the first write wrote its shard");

        // The same partition, the same targets: a save after this must write nothing at all.
        writing.setPartitionTargets("p-root", Set.of("t-3", "t-2", "t-1"));
        assertEquals(0, writing.sidecarForTesting().save(),
                "an unchanged target set did not dirty the shard");

        // And a genuinely changed set does write.
        writing.setPartitionTargets("p-root", Set.of("t-1", "t-2"));
        assertEquals(1, writing.sidecarForTesting().save(), "a changed target set wrote one shard");
    }

    /** Equally true across instances: a fresh index over the same store does not rewrite what it reads. */
    @Test
    void afterAReloadAnUnchangedPartitionStillWritesNothing() {
        ReverseReferenceIndex writing = index();
        writing.setPartitionTargets("p-a", Set.of("t-1"));
        writing.setPartitionTargets("p-b", Set.of("t-2"));
        writing.save();

        ReverseReferenceIndex reopened = index();
        reopened.setPartitionTargets("p-a", Set.of("t-1"));
        assertEquals(0, reopened.sidecarForTesting().save(), "read it back, found it the same, wrote nothing");
    }

    @Test
    void referrersAnswersFromEveryShardAndOnlyWhenAsked() {
        ReverseReferenceIndex writing = index();
        writing.setPartitionTargets("p-a", Set.of("shared", "only-a"));
        writing.setPartitionTargets("p-b", Set.of("shared"));
        writing.save();

        ReverseReferenceIndex reading = index();
        // Nothing is read until a reverse question is asked: a save-only session never pays for the
        // inverse map (ADR 0009).
        assertTrue(reading.sidecarForTesting().loadedShardsForTesting().isEmpty(),
                "no shard read before anything is asked");

        assertEquals(Set.of("p-a", "p-b"), reading.referrers("shared"));
        assertEquals(Set.of("p-a"), reading.referrers("only-a"));
        assertEquals(Set.of(), reading.referrers("never-referenced"));
        assertEquals(ShardedSidecar.SHARD_COUNT,
                reading.sidecarForTesting().loadedShardsForTesting().size(),
                "a reverse lookup reads every shard, which is what its javadoc says it costs");
    }

    /** Once the inverse map exists, a write keeps it in step rather than leaving it stale. */
    @Test
    void aWriteAfterTheInverseMapExistsKeepsItCurrent() {
        ReverseReferenceIndex idx = index();
        idx.setPartitionTargets("p-a", Set.of("t-1"));
        assertEquals(Set.of("p-a"), idx.referrers("t-1")); // builds the inverse

        idx.setPartitionTargets("p-a", Set.of("t-2"));
        assertEquals(Set.of(), idx.referrers("t-1"), "the old target lost its referrer");
        assertEquals(Set.of("p-a"), idx.referrers("t-2"), "the new target gained it");

        idx.removePartition("p-a");
        assertEquals(Set.of(), idx.referrers("t-2"), "removing the partition removed both");
    }
}
