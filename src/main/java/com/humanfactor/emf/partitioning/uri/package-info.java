// SPDX-License-Identifier: EPL-2.0

/**
 * Self-describing partition proxy URIs (spec §9.2).
 *
 * <p>A proxy URI encodes everything needed to locate its target without a
 * separate catalog (§8.3): the fragment-root id selects the partition file, and
 * the object id selects the object within it —
 * {@code {base}/partitions/{fragmentRootId}.xmi#{objectId}}. Because both derive
 * from stable ids (§9.3), the URI is reconstructable and survives moves/reloads.
 *
 * <p>{@link com.humanfactor.emf.partitioning.uri.PartitionUriProvider} makes the
 * physical naming pluggable (§9.1) — including remote store backends (§13). It is installed
 * together with the {@link com.humanfactor.emf.partitioning.uri.PartitionUriResolver} that parses
 * the same layout back, because a load has only an id to go on; see the provider's own javadoc for
 * what that constrains.
 */
package com.humanfactor.emf.partitioning.uri;
