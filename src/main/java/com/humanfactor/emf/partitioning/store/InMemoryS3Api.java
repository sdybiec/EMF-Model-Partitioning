// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;

/**
 * In-memory {@link S3Api} with faithful S3 semantics (MD5-hex ETag, conditional PUT,
 * prefix LIST) — a dependency-free, embeddable object store for tests, local development, and
 * single-node use. No network, no external S3 server.
 */
public final class InMemoryS3Api implements S3Api {

    private final String bucket;
    private final ConcurrentMap<String, byte[]> objects = new ConcurrentHashMap<>();

    public InMemoryS3Api(String bucket) {
        this.bucket = bucket;
    }

    @Override
    public String bucket() {
        return bucket;
    }

    /**
     * A new store holding the same objects as this one does now, independent of it from here: what a test reads as
     * the store after a crash, without touching the store a session is still writing.
     *
     * @since 2.5.0
     */
    public InMemoryS3Api copy() {
        InMemoryS3Api copy = new InMemoryS3Api(bucket);
        objects.forEach((key, content) -> copy.objects.put(key, content.clone()));
        return copy;
    }

    @Override
    public Optional<String> head(String key) {
        byte[] content = objects.get(key);
        return content == null ? Optional.empty() : Optional.of(etag(content));
    }

    @Override
    public byte[] get(String key) {
        byte[] content = objects.get(key);
        if (content == null) {
            throw new NoSuchElementException("no such key: " + key);
        }
        return content.clone();
    }

    @Override
    public synchronized String put(String key, byte[] content, Precondition precondition) {
        byte[] existing = objects.get(key);
        if (precondition.requiresAbsent() && existing != null) {
            throw new ConflictException("object already exists: " + key);
        }
        String required = precondition.requiredEtag();
        if (required != null) {
            if (existing == null) {
                throw new ConflictException("object absent (If-Match): " + key);
            }
            if (!etag(existing).equals(required)) {
                throw new ConflictException("ETag mismatch for " + key);
            }
        }
        byte[] stored = content.clone();
        objects.put(key, stored);
        return etag(stored);
    }

    @Override
    public void delete(String key) {
        objects.remove(key);
    }

    @Override
    public List<String> list(String prefix) {
        return objects.keySet().stream().filter(k -> k.startsWith(prefix)).sorted().toList();
    }

    static String etag(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 unavailable", e);
        }
    }
}
