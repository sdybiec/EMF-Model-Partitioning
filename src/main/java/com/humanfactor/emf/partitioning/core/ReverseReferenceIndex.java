// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.URIConverter;

import com.humanfactor.emf.partitioning.internal.IdList;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage;

/**
 * A persisted reverse-reference index (spec §9.4): maps each cross-referenced
 * object id to the partitions that reference it. When an object is re-homed to a
 * new partition, this lets the manager find and fix referrers that are currently
 * <em>unloaded</em> — without loading the whole model — closing the gap left by
 * the loaded-only scan.
 *
 * <p>Persisted as one {@code ReferenceEntry} a partition, its targets an {@link IdList}, stored as
 * {@code partitionId = comma-separated target ids} through the
 * {@code ResourceSet}'s {@link URIConverter}, so it lives on whatever store backs the
 * model — the local filesystem for {@code file:} URIs, or an object store when one is
 * installed (§13.3). A {@code null} converter/URI makes it in-memory only.
 *
 * <p><b>Two directions, stored once.</b> The forward map — what a partition references — is what
 * every save writes, one partition at a time, so it is spread over 256 shards
 * ({@link ShardedSidecar}) and a save touches the one shard it changed. The reverse map — who
 * references a target — is what {@link #referrers} answers, and it cannot be read from one shard
 * because it asks by target while the file is keyed by partition. So it is <b>derived, once, on first
 * use, and kept</b>: a session that never re-homes an object never builds it, and a session that does
 * pays the same whole-index read the previous implementation paid unconditionally. Persisting the
 * inverse as well would shard both lookups, at the cost of a second write on every save to make a
 * per-model-lifecycle operation faster — the wrong way round.
 *
 * <p>What that replaces: one 2.5 MB file on a 25,312-partition model, read in full by the first save
 * or load that touched it, and <b>rewritten in full by every {@code save()} including one with
 * nothing dirty</b>, since saving loaded first. §6.3 is persist-only-dirty and §13.6 calls the result
 * blast-radius containment; this sidecar was the part that did not have it.
 */
final class ReverseReferenceIndex {

    /** The sidecar's name; shards are {@code xref-index-<hh>.properties} beside the partitions. */
    static final String SIDECAR_PREFIX = "xref-index";

    private final ShardedSidecar sidecar;

    /** Target id to referring partition ids. Null until something asks a reverse question. */
    private Map<String, Set<String>> referrersByTarget;

    ReverseReferenceIndex(URIConverter converter, URI directory) {
        this(SidecarStore.fromSwitch(converter, directory));
    }

    /** Stored in {@code store}, in its format (ADR 0017). */
    ReverseReferenceIndex(SidecarStore store) {
        this.sidecar = new ShardedSidecar(store, SIDECAR_PREFIX, SidecarPackage.Literals.REFERENCE_ENTRY);
    }

    /** Record the full set of inter-partition targets referenced by {@code partitionId}. */
    void setPartitionTargets(String partitionId, Set<String> targetIds) {
        Set<String> previous = targetsOf(partitionId);
        if (previous.equals(targetIds)) {
            return; // nothing changed: do not dirty the shard, so a clean save writes nothing
        }
        if (targetIds.isEmpty()) {
            sidecar.remove(partitionId);
        } else {
            sidecar.put(partitionId, IdList.of(targetIds));
        }
        if (referrersByTarget == null) {
            return; // no reverse map built, so nothing to keep in step
        }
        for (String target : previous) {
            Set<String> referrers = referrersByTarget.get(target);
            if (referrers != null) {
                referrers.remove(partitionId);
                if (referrers.isEmpty()) {
                    referrersByTarget.remove(target);
                }
            }
        }
        for (String target : targetIds) {
            referrersByTarget.computeIfAbsent(target, k -> new HashSet<>()).add(partitionId);
        }
    }

    void removePartition(String partitionId) {
        setPartitionTargets(partitionId, Set.of());
    }

    /**
     * Fold {@code from}'s targets into {@code into}'s, for a merge that moves {@code from}'s objects, and
     * their references, into {@code into}. Until {@code into} is next saved, which records its targets from
     * its content, the index then still names a referrer for every target {@code from} referenced.
     */
    void mergeInto(String from, String into) {
        Set<String> merged = new java.util.HashSet<>(targetsOf(into));
        merged.addAll(targetsOf(from));
        setPartitionTargets(into, merged);
    }

    /**
     * Partitions that reference {@code targetId} (a copy).
     *
     * <p>Builds the reverse map from every shard the first time it is asked, and keeps it after. The
     * one caller is a re-home ({@code CrossReferenceScanner.markInboundReferencesDirty}), so a
     * session that only reads and saves never reaches this.
     */
    Set<String> referrers(String targetId) {
        if (referrersByTarget == null) {
            Map<String, Set<String>> built = new HashMap<>(); // kept only once whole: a shard read can fail
            sidecar.entries().forEach((partitionId, targets) -> {
                for (String target : ((IdList) targets).ids()) {
                    built.computeIfAbsent(target, k -> new HashSet<>()).add(partitionId);
                }
            });
            referrersByTarget = built;
        }
        Set<String> referrers = referrersByTarget.get(targetId);
        return referrers == null ? Set.of() : new HashSet<>(referrers);
    }

    /** Read every shard not read yet: what a plan that re-homes may look up, read before it changes anything. */
    void readAll() {
        sidecar.readAll();
    }

    /**
     * The heap a target holds in the map from targets to their referrers: its string, its map entry, and a set of
     * referrers, most of one or two.
     */
    static final long TARGET_BYTES = 200;

    ShardedSidecar sidecar() {
        return sidecar;
    }

    /** An estimate of the heap the map from targets to their referrers holds, once a re-home has built it. */
    long derivedBytes() {
        return referrersByTarget == null ? 0 : TARGET_BYTES * referrersByTarget.size();
    }

    /** Drop the map from targets to their referrers: the next re-home builds it again from the shards. */
    void dropDerived() {
        referrersByTarget = null;
    }

    /** Writes the shards that changed, and nothing at all when none did. */
    void save() {
        sidecar.save();
    }

    /** The targets recorded for {@code partitionId}; empty if none. */
    Set<String> targetsOf(String partitionId) {
        IdList targets = (IdList) sidecar.get(partitionId);
        return targets == null ? Set.of() : new HashSet<>(targets.ids());
    }

    ShardedSidecar sidecarForTesting() {
        return sidecar;
    }
}
