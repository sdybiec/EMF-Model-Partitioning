// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.uri;

import java.util.Objects;

import org.eclipse.emf.common.util.URI;

/**
 * Default {@link PartitionUriResolver} producing self-describing URIs of the form
 * {@code {base}/partitions/{fragmentRootId}.xmi#{objectId}} (spec §9.2).
 */
public final class DefaultPartitionUriResolver implements PartitionUriResolver {

    static final String PARTITIONS_SEGMENT = "partitions";
    static final String EXTENSION = "xmi";

    private final URI base;

    /**
     * @param base the base URI under which partition files live (e.g.
     *             {@code file:/models} or an {@code s3://bucket} authority, §13)
     */
    public DefaultPartitionUriResolver(URI base) {
        this.base = Objects.requireNonNull(base, "base");
    }

    @Override
    public URI proxyUri(String fragmentRootId, String objectId) {
        return partitionResourceUri(fragmentRootId).appendFragment(objectId);
    }

    @Override
    public URI partitionResourceUri(String fragmentRootId) {
        Objects.requireNonNull(fragmentRootId, "fragmentRootId");
        return base.appendSegment(PARTITIONS_SEGMENT)
                .appendSegment(fragmentRootId + "." + EXTENSION);
    }

    @Override
    public String fragmentRootIdOf(URI proxyUri) {
        String fileSegment = proxyUri.trimFragment().lastSegment();
        return stripExtension(fileSegment);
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

    private static String stripExtension(String segment) {
        int dot = segment.lastIndexOf('.');
        return dot >= 0 ? segment.substring(0, dot) : segment;
    }
}
