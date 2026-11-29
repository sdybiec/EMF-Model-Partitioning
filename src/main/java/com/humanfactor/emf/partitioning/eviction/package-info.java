// SPDX-License-Identifier: EPL-2.0

/**
 * Memory-bounding via LRU eviction (spec §7.3).
 *
 * <p>The {@link com.humanfactor.emf.partitioning.eviction.EvictionManager} caps
 * resident memory by unloading least-recently-used partitions, replacing their
 * contents with proxies that re-resolve on next access. Dirty partitions are
 * handled per a configurable {@link
 * com.humanfactor.emf.partitioning.eviction.DirtyPolicy}, and partitions pinned
 * by an active transaction are never evicted (§7.3, §11).
 */
package com.humanfactor.emf.partitioning.eviction;
