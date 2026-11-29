// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import org.eclipse.emf.common.util.URI;

/**
 * Atomic multi-partition commit for stores without cross-object transactions
 * (spec §13.5, the "Layer-2" persistence atomicity).
 *
 * <p>A commit spanning several partitions must be all-or-nothing so no reader ever
 * observes a half-written model. The protocol stages new partition versions to
 * side keys, then atomically flips a single manifest object (one CAS) naming the
 * committed versions; the manifest doubles as the enumeration index (§13.5-4).
 *
 * <p>Pseudo-code:
 * <pre>
 *   for (resource, bytes) in changeSet: stage(resource, bytes)   // side keys
 *   commit():
 *     manifest' = manifest with changeSet versions
 *     casReplaceManifest(manifest, manifest')                    // single-object CAS
 *     on failure: abort()
 *   abort(): drop staged side keys
 * </pre>
 */
public interface ManifestCommit {

    /** Stage a partition's new bytes to a staging key (not yet visible). */
    void stage(URI resource, byte[] content);

    /** Atomically publish all staged writes by flipping the manifest (single CAS). */
    void commit();

    /** Discard all staged writes (on failure or cancellation). */
    void abort();
}
