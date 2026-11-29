// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;

/**
 * Integration test against a <b>real, running</b> S3-compatible endpoint (spec §13) — e.g.
 * <a href="https://github.com/mindmill/ladon-s3-server">ladon-s3-server</a>, MinIO, or AWS S3.
 * It <b>self-skips</b> unless configured, so it never breaks the default build.
 *
 * <p>To run it, start a server and set environment variables, e.g. for ladon-s3-server on
 * localhost:
 * <pre>
 *   TESSERA_S3_ENDPOINT=http://localhost:8000
 *   TESSERA_S3_BUCKET=tessera
 *   TESSERA_S3_REGION=us-east-1          # optional (default us-east-1)
 *   TESSERA_S3_ACCESS_KEY=...            # optional (omit for an anonymous server)
 *   TESSERA_S3_SECRET_KEY=...
 * </pre>
 * then {@code mvn test -Dtest=S3EndpointIntegrationTest}. The bucket must already exist and be
 * writable; keys under {@code tessera-it/} are created and deleted.
 */
class S3EndpointIntegrationTest {

    private static final String KEY_PREFIX = "tessera-it/";

    @Test
    void roundTripsPartitionsAndManifestAgainstARealEndpoint() throws Exception {
        String endpoint = System.getenv("TESSERA_S3_ENDPOINT");
        assumeTrue(endpoint != null && !endpoint.isBlank(),
                "set TESSERA_S3_ENDPOINT (and TESSERA_S3_BUCKET) to run the S3 integration test");
        String bucket = System.getenv().getOrDefault("TESSERA_S3_BUCKET", "tessera");

        HttpS3Api s3 = new HttpS3Api(endpoint, bucket,
                System.getenv("TESSERA_S3_REGION"),
                System.getenv("TESSERA_S3_ACCESS_KEY"),
                System.getenv("TESSERA_S3_SECRET_KEY"));

        // Partition store: conditional create, read-after-write, and CAS conflict.
        S3PartitionStore store = new S3PartitionStore(s3);
        URI part = URI.createURI("s3://" + bucket + "/" + KEY_PREFIX + "p.xmi");
        try {
            writeThrough(store, part, null, "<xmi/>");
            assertTrue(store.exists(part), "read-after-write");
            assertArrayEquals("<xmi/>".getBytes(StandardCharsets.UTF_8), store.openInput(part).readAllBytes());
            assertThrows(ConflictException.class, () -> store.openConditionalOutput(part, null),
                    "create-only rejected once it exists (ETag CAS)");

            // Manifest commit: atomic multi-partition publish + enumeration.
            S3ManifestCommit mc = new S3ManifestCommit(s3, KEY_PREFIX + "model");
            mc.stage(URI.createURI("s3://" + bucket + "/a.xmi"), "AAA".getBytes(StandardCharsets.UTF_8));
            mc.stage(URI.createURI("s3://" + bucket + "/b.xmi"), "BBB".getBytes(StandardCharsets.UTF_8));
            mc.commit();
            assertEquals(Set.of("a.xmi", "b.xmi"), mc.enumeratePartitions());
            assertArrayEquals("AAA".getBytes(StandardCharsets.UTF_8), mc.read("a.xmi"));

            // Enumeration via LIST.
            assertTrue(s3.list(KEY_PREFIX).size() >= 3, "objects enumerable via ListObjectsV2");
        } finally {
            for (String key : s3.list(KEY_PREFIX)) {
                s3.delete(key);
            }
        }
    }

    private static void writeThrough(S3PartitionStore store, URI uri, String token, String content) {
        try (var out = store.openConditionalOutput(uri, token)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
