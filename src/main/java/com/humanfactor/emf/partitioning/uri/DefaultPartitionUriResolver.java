// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.uri;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import org.eclipse.emf.common.util.URI;

/**
 * Default {@link PartitionUriResolver} producing self-describing URIs of the form
 * {@code {base}/partitions/{fileName(fragmentRootId)}.xmi#{objectId}} (spec §9.2).
 *
 * <p><b>File names are case-safe.</b> A partition's file is named after its fragment root's id, and ids are
 * case-sensitive while the file systems Tessera runs on often are not (Windows; macOS by default). EMF's
 * time-based UUIDs make that a real collision, not a theoretical one: consecutive UUIDs share all but a digit or
 * two, and base64 spells digits 26 apart {@code A} and {@code a}, so ids that differ only in case are common. Two
 * such partitions would be one file, the second overwriting the first. So {@link #fileName} writes each ASCII
 * upper-case letter as {@code ~} and the letter in lower case, and {@code ~} itself as {@code ~~}: a name with no
 * upper case, which no other id shares, and which {@link #fragmentRootIdOf} reads back. An id with no upper case
 * and no {@code ~} is its own file name, as before.
 *
 * <p><b>Models written before (Tessera 1.1.1 and earlier)</b> name files after the raw id. A resolver made with
 * {@link #withLegacyFileNames} keeps such a partition where it is: the first time it maps an id whose two names
 * differ, it looks for the case-safe file, then the raw one, and stays with whichever exists (the case-safe name
 * if neither does, as for a new partition). The partition manager makes its default resolver this way. Raw names
 * contain no {@code ~} in EMF's UUIDs, so both kinds read back to the right id.
 */
public final class DefaultPartitionUriResolver implements PartitionUriResolver {

    static final String PARTITIONS_SEGMENT = "partitions";
    static final String EXTENSION = "xmi";
    private static final char ESCAPE = '~';

    private final URI base;
    /** Whether a file exists; null for a resolver that only ever uses case-safe names. */
    private final Predicate<URI> exists;
    /** Where each id lives, once decided, for a legacy-aware resolver. */
    private final Map<String, URI> decided = new ConcurrentHashMap<>();

    /**
     * @param base the base URI under which partition files live (e.g.
     *             {@code file:/models} or an {@code s3://bucket} authority, §13)
     */
    public DefaultPartitionUriResolver(URI base) {
        this(base, null);
    }

    private DefaultPartitionUriResolver(URI base, Predicate<URI> exists) {
        this.base = Objects.requireNonNull(base, "base");
        this.exists = exists;
    }

    /**
     * This layout, also finding partitions that a model written by Tessera 1.1.1 or earlier stores under their raw
     * id (see the class comment). {@code exists} answers whether a file is there: the partition manager passes its
     * {@code URIConverter}, so it works on any store. It is asked at most twice per id, and only for ids whose
     * case-safe name differs from the raw one.
     */
    public DefaultPartitionUriResolver withLegacyFileNames(Predicate<URI> exists) {
        return new DefaultPartitionUriResolver(base, Objects.requireNonNull(exists, "exists"));
    }

    @Override
    public URI proxyUri(String fragmentRootId, String objectId) {
        return partitionResourceUri(fragmentRootId).appendFragment(objectId);
    }

    @Override
    public URI partitionResourceUri(String fragmentRootId) {
        Objects.requireNonNull(fragmentRootId, "fragmentRootId");
        String safe = fileName(fragmentRootId);
        if (exists == null || safe.equals(fragmentRootId)) {
            return uriOf(safe);
        }
        return decided.computeIfAbsent(fragmentRootId, id -> {
            URI caseSafe = uriOf(safe);
            if (exists.test(caseSafe)) {
                return caseSafe;
            }
            URI legacy = uriOf(id);
            return exists.test(legacy) ? legacy : caseSafe;
        });
    }

    @Override
    public String fragmentRootIdOf(URI proxyUri) {
        String fileSegment = proxyUri.trimFragment().lastSegment();
        return idOf(stripExtension(fileSegment));
    }

    @Override
    public String fragmentRootIdIfPartition(URI uri) {
        int segments = uri == null ? 0 : uri.segmentCount();
        if (segments < 2
                || !PARTITIONS_SEGMENT.equals(uri.segment(segments - 2))
                || !EXTENSION.equalsIgnoreCase(uri.fileExtension())) {
            return null;
        }
        return fragmentRootIdOf(uri);
    }

    @Override
    public String objectIdOf(URI proxyUri) {
        return proxyUri.fragment();
    }

    /**
     * The case-safe file name (without extension) for a fragment-root id: each ASCII upper-case letter becomes
     * {@code ~} and the letter in lower case, and {@code ~} becomes {@code ~~}. No two ids share a name, even
     * ignoring case.
     */
    public static String fileName(String fragmentRootId) {
        StringBuilder name = null;
        for (int i = 0; i < fragmentRootId.length(); i++) {
            char c = fragmentRootId.charAt(i);
            boolean upper = c >= 'A' && c <= 'Z';
            if (upper || c == ESCAPE) {
                if (name == null) {
                    name = new StringBuilder(fragmentRootId.length() + 8).append(fragmentRootId, 0, i);
                }
                name.append(ESCAPE).append(upper ? (char) (c + ('a' - 'A')) : ESCAPE);
            } else if (name != null) {
                name.append(c);
            }
        }
        return name == null ? fragmentRootId : name.toString();
    }

    /**
     * The id a file name stands for: the inverse of {@link #fileName}, and a raw (legacy) name read as itself.
     *
     * @param fileName a partition file's name, without its extension
     * @since 2.3.0
     */
    public static String idOf(String fileName) {
        if (fileName.indexOf(ESCAPE) < 0) {
            return fileName;
        }
        StringBuilder id = new StringBuilder(fileName.length());
        for (int i = 0; i < fileName.length(); i++) {
            char c = fileName.charAt(i);
            if (c == ESCAPE && i + 1 < fileName.length()) {
                char next = fileName.charAt(++i);
                id.append(next == ESCAPE ? ESCAPE : Character.toUpperCase(next));
            } else {
                id.append(c);
            }
        }
        return id.toString();
    }

    private URI uriOf(String fileName) {
        return base.appendSegment(PARTITIONS_SEGMENT).appendSegment(fileName + "." + EXTENSION);
    }

    private static String stripExtension(String segment) {
        int dot = segment.lastIndexOf('.');
        return dot >= 0 ? segment.substring(0, dot) : segment;
    }
}
