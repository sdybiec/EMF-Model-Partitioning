// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.eclipse.emf.common.util.URI;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;

/**
 * Object-store {@link PartitionStore} (spec §13.4, §13.6): one S3 object per partition,
 * addressed by an {@code s3://bucket/key} URI, with the store's <b>ETag</b> as the version
 * token (§13.2) and a conditional PUT for the compare-and-set (§13.5). This is the seam a
 * custom EMF {@code URIHandler} would delegate to (§13.3) — the save/load pipeline is
 * unchanged; only byte provisioning moves to S3.
 */
public final class S3PartitionStore implements PartitionStore {

    private final S3Api s3;

    public S3PartitionStore(S3Api s3) {
        this.s3 = Objects.requireNonNull(s3, "s3");
    }

    @Override
    public boolean exists(URI resource) {
        return s3.head(keyOf(resource)).isPresent();
    }

    @Override
    public InputStream openInput(URI resource) {
        return new ByteArrayInputStream(s3.get(keyOf(resource)));
    }

    @Override
    public OutputStream openOutput(URI resource) {
        return new S3Output(keyOf(resource), S3Api.Precondition.none()); // plain overwrite (§13.3)
    }

    @Override
    public OutputStream openConditionalOutput(URI resource, String expectedToken) {
        String key = keyOf(resource);
        // Fail fast (like the local store) if the token is already stale, then enforce the
        // compare-and-set atomically at PUT via the precondition (§13.5).
        String current = s3.head(key).orElse(null);
        if (!Objects.equals(current, expectedToken)) {
            throw new ConflictException("stale token for " + resource
                    + ": expected " + expectedToken + " but was " + current);
        }
        return new S3Output(key, S3Api.Precondition.ofExpectedToken(expectedToken));
    }

    @Override
    public void delete(URI resource) {
        s3.delete(keyOf(resource));
    }

    @Override
    public String versionToken(URI resource) {
        return s3.head(keyOf(resource)).orElse(null); // ETag, or null if absent (§13.2)
    }

    /**
     * The objects whose keys are {@code directory}'s key, a {@code /}, and a name without one, as
     * {@code s3://bucket/key} URIs. An upload in progress is not an object yet, so it is not listed.
     */
    @Override
    public List<URI> list(URI directory) {
        String key = keyOf(directory);
        String prefix = key.isEmpty() || key.endsWith("/") ? key : key + "/";
        List<URI> objects = new ArrayList<>();
        for (String child : s3.list(prefix)) {
            String name = child.substring(prefix.length());
            if (!name.isEmpty() && name.indexOf('/') < 0) {
                objects.add(URI.createURI("s3://" + s3.bucket() + "/" + child));
            }
        }
        objects.sort(java.util.Comparator.comparing(URI::toString));
        return objects;
    }

    /** {@code s3://bucket/partitions/id.xmi} → key {@code partitions/id.xmi} (§13.3). */
    private String keyOf(URI resource) {
        if (!"s3".equals(resource.scheme())) {
            throw new IllegalArgumentException("not an s3 URI: " + resource);
        }
        String bucket = resource.authority();
        if (bucket != null && !bucket.equals(s3.bucket())) {
            throw new IllegalArgumentException("URI bucket '" + bucket
                    + "' does not match store bucket '" + s3.bucket() + "'");
        }
        String path = resource.path();
        return path.startsWith("/") ? path.substring(1) : path;
    }

    /** Buffers the partition bytes and PUTs them (with the CAS precondition) on close. */
    private final class S3Output extends ByteArrayOutputStream {

        private final String key;
        private final S3Api.Precondition precondition;
        private boolean closed;

        S3Output(String key, S3Api.Precondition precondition) {
            this.key = key;
            this.precondition = precondition;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            s3.put(key, toByteArray(), precondition); // whole-object write with CAS (§13.4)
        }
    }
}
