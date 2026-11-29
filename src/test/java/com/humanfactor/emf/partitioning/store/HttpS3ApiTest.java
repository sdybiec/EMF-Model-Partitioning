// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;

/**
 * End-to-end test of the real {@link HttpS3Api} client over a socket against an embedded
 * S3-compatible server (spec §13): request construction, headers, ETag parsing, conditional
 * PUT, LIST, and the {@link S3PartitionStore}/{@link S3ManifestCommit} running on top.
 */
class HttpS3ApiTest {

    private EmbeddedS3 s3server;
    private HttpS3Api s3;

    @BeforeEach
    void setUp() {
        s3server = new EmbeddedS3("tessera");
        s3 = new HttpS3Api(s3server.endpoint(), "tessera", "us-east-1", "AKIDEXAMPLE", "secret");
    }

    @AfterEach
    void tearDown() {
        s3server.close();
    }

    @Test
    void putHeadGetDeleteRoundTrip() {
        assertTrue(s3.head("partitions/p.xmi").isEmpty(), "absent before write");

        String etag = s3.put("partitions/p.xmi", bytes("hello"), S3Api.Precondition.absent());
        assertEquals(EmbeddedS3.etag(bytes("hello")), etag, "ETag returned and unquoted");
        assertEquals(etag, s3.head("partitions/p.xmi").orElseThrow(), "HEAD returns the same ETag");
        assertArrayEquals(bytes("hello"), s3.get("partitions/p.xmi"));

        s3.delete("partitions/p.xmi");
        assertTrue(s3.head("partitions/p.xmi").isEmpty(), "absent after delete");
    }

    @Test
    void conditionalPutIsCompareAndSet() {
        String etag1 = s3.put("k", bytes("v1"), S3Api.Precondition.absent());

        // create-only when it already exists → conflict
        assertThrows(ConflictException.class, () -> s3.put("k", bytes("x"), S3Api.Precondition.absent()));
        // If-Match with the wrong ETag → conflict
        assertThrows(ConflictException.class, () -> s3.put("k", bytes("x"), S3Api.Precondition.ifMatch("deadbeef")));
        // If-Match with the right ETag → succeeds
        String etag2 = s3.put("k", bytes("v2"), S3Api.Precondition.ifMatch(etag1));
        assertEquals(EmbeddedS3.etag(bytes("v2")), etag2);
        assertArrayEquals(bytes("v2"), s3.get("k"));
    }

    @Test
    void listReturnsKeysByPrefix() {
        s3.put("a/1", bytes("1"), S3Api.Precondition.none());
        s3.put("a/2", bytes("2"), S3Api.Precondition.none());
        s3.put("b/1", bytes("3"), S3Api.Precondition.none());

        assertEquals(List.of("a/1", "a/2"), s3.list("a/"));
        assertEquals(List.of("a/1", "a/2", "b/1"), s3.list(""));
    }

    @Test
    void partitionStoreWorksOverTheRealClient() throws Exception {
        S3PartitionStore store = new S3PartitionStore(s3);
        URI uri = URI.createURI("s3://tessera/partitions/branch.xmi");

        try (var out = store.openConditionalOutput(uri, null)) {
            out.write(bytes("<xmi/>"));
        }
        assertTrue(store.exists(uri));
        assertArrayEquals(bytes("<xmi/>"), store.openInput(uri).readAllBytes());
        assertThrows(ConflictException.class, () -> store.openConditionalOutput(uri, null)); // stale token
    }

    @Test
    void manifestCommitWorksOverTheRealClient() {
        S3ManifestCommit mc = new S3ManifestCommit(s3, "models/lib");
        mc.stage(URI.createURI("s3://tessera/partitions/a.xmi"), bytes("AAA"));
        mc.stage(URI.createURI("s3://tessera/partitions/b.xmi"), bytes("BBB"));
        mc.commit();

        assertEquals(Set.of("a.xmi", "b.xmi"), mc.enumeratePartitions(), "published atomically over HTTP");
        assertArrayEquals(bytes("AAA"), mc.read("a.xmi"));
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
