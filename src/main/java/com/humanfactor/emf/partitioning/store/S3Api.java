// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.util.List;
import java.util.Optional;

/**
 * Minimal object-store SPI for an S3-style backend (spec §13.4, §13.6): whole-object
 * GET/PUT/HEAD/DELETE/LIST within one bucket, with an <b>ETag</b> concurrency token and
 * a <b>conditional PUT</b> that backs the compare-and-set of the §10.2 version stamp
 * and the §13.5 manifest commit.
 *
 * <p>Kept dependency-free so the core builds without an S3 client. {@link S3PartitionStore}
 * and {@link S3ManifestCommit} are written against this SPI; {@code HttpS3Api} implements it
 * over the JDK HTTP client for any S3-compatible endpoint, and an in-memory implementation
 * backs the tests.
 */
public interface S3Api {

    /** The bucket this client is bound to. */
    String bucket();

    /** The current ETag of {@code key}, or empty if the object does not exist (HEAD). */
    Optional<String> head(String key);

    /** Read the object bytes (GET); throws if {@code key} does not exist. */
    byte[] get(String key);

    /**
     * Write {@code content} at {@code key} (PUT) subject to {@code precondition}, returning
     * the new ETag.
     *
     * @throws com.humanfactor.emf.partitioning.concurrency.ConflictException if the precondition fails
     */
    String put(String key, byte[] content, Precondition precondition);

    /** Delete the object (DELETE); a no-op if absent. */
    void delete(String key);

    /** All keys beginning with {@code prefix} (paginated LIST, §13.5-4). */
    List<String> list(String prefix);

    /**
     * A conditional-write guard for compare-and-set (§13.5, §10.2). Maps to S3
     * {@code If-Match} / {@code If-None-Match} headers.
     */
    final class Precondition {

        private enum Kind { NONE, ABSENT, MATCH }

        private static final Precondition NONE = new Precondition(Kind.NONE, null);
        private static final Precondition ABSENT = new Precondition(Kind.ABSENT, null);

        private final Kind kind;
        private final String etag;

        private Precondition(Kind kind, String etag) {
            this.kind = kind;
            this.etag = etag;
        }

        /** No condition — overwrite unconditionally. */
        public static Precondition none() {
            return NONE;
        }

        /** Require the object to be absent (create-only; {@code If-None-Match: *}). */
        public static Precondition absent() {
            return ABSENT;
        }

        /** Require the object's current ETag to equal {@code etag} ({@code If-Match: etag}). */
        public static Precondition ifMatch(String etag) {
            return new Precondition(Kind.MATCH, etag);
        }

        /**
         * Map a partition-store expected token to a precondition: {@code null} means the
         * object must be absent, otherwise its ETag must match (spec §13.5).
         */
        public static Precondition ofExpectedToken(String expectedToken) {
            return expectedToken == null ? absent() : ifMatch(expectedToken);
        }

        public boolean isNone() {
            return kind == Kind.NONE;
        }

        public boolean requiresAbsent() {
            return kind == Kind.ABSENT;
        }

        /** The required ETag, or {@code null} if this is not an {@code If-Match} condition. */
        public String requiredEtag() {
            return kind == Kind.MATCH ? etag : null;
        }
    }
}
