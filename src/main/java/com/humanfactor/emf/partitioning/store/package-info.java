// SPDX-License-Identifier: EPL-2.0

/**
 * Pluggable persistence — local filesystem and remote/distributed backends
 * (spec §13).
 *
 * <p>Because proxy URIs are self-describing (§9.2), the store is backend-agnostic;
 * only the URI scheme/authority changes. A backend is realized as a custom EMF
 * {@code URIHandler} exposed here as {@link
 * com.humanfactor.emf.partitioning.store.PartitionStore}, plus a {@link
 * com.humanfactor.emf.partitioning.store.ManifestCommit} that gives atomic
 * multi-partition commits on stores without cross-object transactions (§13.5).
 * The store's native concurrency token (ETag / version) backs the optimistic
 * version stamp (§10.2), so no separate index is needed.
 */
package com.humanfactor.emf.partitioning.store;
