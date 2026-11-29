// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;

/**
 * The object-store {@link ManifestCommit} (spec §13.5): a multi-partition commit is
 * all-or-nothing via a single {@code If-Match} CAS on the manifest object, and a losing
 * concurrent commit is rejected rather than corrupting the published state.
 */
class S3ManifestCommitTest {

    private final InMemoryS3Api s3 = new InMemoryS3Api("tessera");

    private S3ManifestCommit commit() {
        return new S3ManifestCommit(s3, "models/lib");
    }

    @Test
    void multiPartitionCommitIsAllOrNothing() {
        S3ManifestCommit mc = commit();
        mc.stage(uri("a.xmi"), bytes("AAA"));
        mc.stage(uri("b.xmi"), bytes("BBB"));

        assertTrue(mc.enumeratePartitions().isEmpty(), "nothing visible before the manifest flip");

        mc.commit();

        assertEquals(Set.of("a.xmi", "b.xmi"), mc.enumeratePartitions(), "both published atomically");
        assertArrayEquals(bytes("AAA"), mc.read("a.xmi"));
        assertArrayEquals(bytes("BBB"), mc.read("b.xmi"));
    }

    @Test
    void abortDiscardsStagedWithoutPublishing() {
        S3ManifestCommit mc = commit();
        mc.stage(uri("a.xmi"), bytes("AAA"));
        mc.commit();

        mc.stage(uri("c.xmi"), bytes("CCC"));
        mc.abort();

        assertFalse(mc.enumeratePartitions().contains("c.xmi"), "aborted stage not published");
        assertEquals(Set.of("a.xmi"), mc.enumeratePartitions(), "earlier commit intact");
    }

    @Test
    void commitUpdatesExistingPartitionInPlace() {
        S3ManifestCommit mc = commit();
        mc.stage(uri("a.xmi"), bytes("v1"));
        mc.commit();

        mc.stage(uri("a.xmi"), bytes("v2"));
        mc.commit();

        assertEquals(Set.of("a.xmi"), mc.enumeratePartitions());
        assertArrayEquals(bytes("v2"), mc.read("a.xmi"), "new version published atomically");
    }

    @Test
    void concurrentCommitsSerializeViaCasWithoutLostUpdates() throws Exception {
        int committers = 6;
        java.util.concurrent.CyclicBarrier start = new java.util.concurrent.CyclicBarrier(committers);
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(committers);
        java.util.List<Throwable> failures = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.atomic.AtomicInteger conflicts = new java.util.concurrent.atomic.AtomicInteger();

        for (int i = 0; i < committers; i++) {
            String name = "p" + i + ".xmi";
            new Thread(() -> {
                S3ManifestCommit mc = commit();
                mc.stage(uri(name), bytes(name));
                try {
                    start.await();
                    while (true) {
                        try {
                            mc.commit(); // single-CAS flip; losers retry against the fresh manifest
                            break;
                        } catch (ConflictException retry) {
                            conflicts.incrementAndGet();
                        }
                    }
                } catch (Throwable t) {
                    failures.add(t);
                } finally {
                    done.countDown();
                }
            }).start();
        }
        assertTrue(done.await(30, java.util.concurrent.TimeUnit.SECONDS), "committers finished");
        assertTrue(failures.isEmpty(), "no committer failed: " + failures);

        // The CAS serialized the concurrent commits: every committer's write survived, none lost.
        java.util.Set<String> expected = new java.util.HashSet<>();
        for (int i = 0; i < committers; i++) {
            expected.add("p" + i + ".xmi");
        }
        assertEquals(expected, commit().enumeratePartitions(), "all writes published, none clobbered");
        // conflicts is typically > 0 under real contention, but perfect serialization is also valid.
    }

    private static URI uri(String name) {
        return URI.createURI("s3://tessera/partitions/" + name);
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
