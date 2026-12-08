// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import org.eclipse.emf.common.util.URI;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;

/**
 * The object-store {@link PartitionStore} (spec §13) behaves like the local one: one
 * object per partition, ETag as the version token, and a conditional PUT for the
 * compare-and-set — exercised against an in-memory S3.
 */
class S3PartitionStoreTest {

    private final InMemoryS3Api s3 = new InMemoryS3Api("tessera");
    private final S3PartitionStore store = new S3PartitionStore(s3);

    private static URI uri(String key) {
        return URI.createURI("s3://tessera/" + key);
    }

    @Test
    void conditionalWriteEnforcesCompareAndSet() throws Exception {
        URI uri = uri("partitions/p1.xmi");
        assertFalse(store.exists(uri));

        write(uri, null, "v1"); // create-only: expectedToken == null requires absence
        assertTrue(store.exists(uri));
        String token1 = store.versionToken(uri);

        // A stale writer still expecting absence is rejected (both at open and at PUT).
        assertThrows(ConflictException.class, () -> store.openConditionalOutput(uri, null));

        write(uri, token1, "v2"); // update with the correct ETag succeeds
        String token2 = store.versionToken(uri);
        assertNotEquals(token1, token2, "ETag changed after write (§13.2)");
        assertArrayEquals("v2".getBytes(StandardCharsets.UTF_8), store.openInput(uri).readAllBytes());
    }

    @Test
    void putEnforcesCasAtCommitEvenIfTokenGoesStaleAfterOpen() throws Exception {
        URI uri = uri("partitions/p2.xmi");
        write(uri, null, "v1");
        String token1 = store.versionToken(uri);

        // Open a writer with the (currently valid) token, then another writer commits first.
        OutputStream out = store.openConditionalOutput(uri, token1);
        write(uri, token1, "raced"); // concurrent commit changes the ETag

        out.write("late".getBytes(StandardCharsets.UTF_8));
        // The atomic If-Match PUT at close now fails — no lost update (§13.5).
        assertThrows(ConflictException.class, out::close);
        assertArrayEquals("raced".getBytes(StandardCharsets.UTF_8), store.openInput(uri).readAllBytes());
    }

    @Test
    void deleteRemovesTheObject() throws Exception {
        URI uri = uri("partitions/p3.xmi");
        write(uri, null, "x");
        assertTrue(store.exists(uri));
        store.delete(uri);
        assertFalse(store.exists(uri));
    }

    private void write(URI uri, String expectedToken, String content) throws Exception {
        try (OutputStream out = store.openConditionalOutput(uri, expectedToken)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    void listsTheObjectsDirectlyUnderAKey() throws Exception {
        write(uri("models/lib/partitions/b.xmi"), null, "b");
        write(uri("models/lib/partitions/a.xmi"), null, "a");
        write(uri("models/lib/partitions/nested/c.xmi"), null, "c");
        write(uri("models/lib/partitions-other/d.xmi"), null, "d");

        assertEquals(java.util.List.of(uri("models/lib/partitions/a.xmi"), uri("models/lib/partitions/b.xmi")),
                store.list(uri("models/lib/partitions")));
        assertEquals(java.util.List.of(), store.list(uri("models/absent")));
    }
}
