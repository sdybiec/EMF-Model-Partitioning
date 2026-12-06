// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;
import java.util.Objects;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.URIConverter;
import org.eclipse.emf.ecore.resource.impl.URIHandlerImpl;

/**
 * Adapts a {@link PartitionStore} into an EMF {@code URIHandler} (spec §13.3) — the seam that
 * lets the unchanged XMI save/load pipeline provision bytes from a remote store. Registered on
 * a {@code ResourceSet}'s {@code URIConverter}, it handles every URI in {@code scheme}
 * (e.g. {@code s3}), delegating GET/PUT/HEAD/DELETE to the store; all other schemes fall
 * through to EMF's default handlers.
 *
 * <p>The store's native token is exposed via {@link #getAttributes} as the
 * {@code TIME_STAMP}-adjacent {@code ETag} attribute so it can back the §10.2 version stamp.
 * A write here is unconditional (plain save) unless its options carry {@link #OPTION_EXPECTED_TOKEN}:
 * then it is the store's compare-and-set (§13.5), as a sidecar shard's write is (ADR 0017).
 */
public final class PartitionStoreUriHandler extends URIHandlerImpl {

    /** Attribute key carrying the store's native concurrency token (ETag / content hash). */
    public static final String ATTRIBUTE_ETAG = "tessera:etag";

    /**
     * Option of {@link #createOutputStream}: write only if the store still holds this token, the one read with the
     * bytes being replaced ({@link PartitionStore#openConditionalOutput}), or, for {@link #ABSENT}, only if nothing
     * is there. A write whose token is stale throws {@link com.humanfactor.emf.partitioning.concurrency.ConflictException}.
     *
     * @since 2.1
     */
    public static final String OPTION_EXPECTED_TOKEN = "tessera:expectedToken";

    /**
     * The value of {@link #OPTION_EXPECTED_TOKEN} for a write that requires nothing to be there yet.
     *
     * @since 2.1
     */
    public static final Object ABSENT = new Object() {
        @Override
        public String toString() {
            return "ABSENT";
        }
    };

    private final String scheme;
    private final PartitionStore store;

    public PartitionStoreUriHandler(String scheme, PartitionStore store) {
        this.scheme = Objects.requireNonNull(scheme, "scheme");
        this.store = Objects.requireNonNull(store, "store");
    }

    @Override
    public boolean canHandle(URI uri) {
        return scheme.equals(uri.scheme());
    }

    @Override
    public InputStream createInputStream(URI uri, Map<?, ?> options) {
        return store.openInput(uri);
    }

    @Override
    public OutputStream createOutputStream(URI uri, Map<?, ?> options) {
        if (options != null && options.containsKey(OPTION_EXPECTED_TOKEN)) {
            Object expected = options.get(OPTION_EXPECTED_TOKEN);
            return store.openConditionalOutput(uri, expected == ABSENT ? null : (String) expected);
        }
        return store.openOutput(uri); // plain overwrite; XMI save expects overwrite semantics
    }

    @Override
    public boolean exists(URI uri, Map<?, ?> options) {
        return store.exists(uri);
    }

    @Override
    public void delete(URI uri, Map<?, ?> options) {
        store.delete(uri);
    }

    @Override
    public Map<String, ?> getAttributes(URI uri, Map<?, ?> options) {
        Map<String, Object> attributes = new java.util.HashMap<>();
        if (requested(options, URIConverter.ATTRIBUTE_TIME_STAMP)) {
            attributes.put(URIConverter.ATTRIBUTE_TIME_STAMP, URIConverter.NULL_TIME_STAMP);
        }
        String token = store.versionToken(uri);
        if (token != null) {
            attributes.put(ATTRIBUTE_ETAG, token); // native CAS token → §10.2 version stamp
        }
        return attributes;
    }

    private static boolean requested(Map<?, ?> options, String attribute) {
        if (options == null) {
            return true;
        }
        Object requested = options.get(URIConverter.OPTION_REQUESTED_ATTRIBUTES);
        return requested == null || ((java.util.Set<?>) requested).contains(attribute);
    }
}
