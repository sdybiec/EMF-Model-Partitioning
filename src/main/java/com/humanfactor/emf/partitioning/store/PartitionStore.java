// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

import org.eclipse.emf.common.util.URI;

/**
 * Byte-provisioning backend for partition resources (spec §13.3), realized behind
 * a custom EMF {@code URIHandler}. Local filesystem and remote stores (object
 * store, KV/document, distributed FS) implement this uniformly (§13.4).
 *
 * <p>The {@code versionToken} maps to the store's native concurrency token
 * (ETag / version), which backs the optimistic version stamp (§10.2). A
 * conditional write ({@link #openConditionalOutput}) performs the compare-and-set (§13.5).
 */
public interface PartitionStore {

    /** Whether a partition resource exists at {@code resource}. */
    boolean exists(URI resource);

    /** Open a stream to read the partition bytes. */
    InputStream openInput(URI resource);

    /**
     * Open a stream to overwrite the partition bytes <em>unconditionally</em> (no CAS) —
     * the plain overwrite semantics the EMF save pipeline expects when this store backs a
     * {@code URIHandler} (§13.3). Use {@link #openConditionalOutput} for a compare-and-set.
     */
    OutputStream openOutput(URI resource);

    /**
     * Open a stream to write the partition bytes, succeeding only if the store's
     * current token equals {@code expectedToken} (CAS, §13.5).
     *
     * @param expectedToken the token last read, or {@code null} to require absence
     * @throws com.humanfactor.emf.partitioning.concurrency.ConflictException on token mismatch
     */
    OutputStream openConditionalOutput(URI resource, String expectedToken);

    /** Delete a partition resource. */
    void delete(URI resource);

    /** The store's native concurrency token (ETag / version) for {@code resource}. */
    String versionToken(URI resource);

    /**
     * The resources directly in {@code directory}, not in its subdirectories, as URIs that
     * {@link #openInput} reads, in no particular order; empty if there are none. A store lists what it
     * holds, so a tool can find a model's partitions without a catalog, as a directory listing would.
     * Resources a write has not finished (a temporary file, an upload in progress) are not listed.
     *
     * <p>The default refuses, for a store written before this method existed: implement it to list.
     *
     * @throws UnsupportedOperationException if this store cannot list its resources
     * @since 2.1.0
     */
    default List<URI> list(URI directory) {
        throw new UnsupportedOperationException(getClass().getName() + " cannot list its resources");
    }
}
