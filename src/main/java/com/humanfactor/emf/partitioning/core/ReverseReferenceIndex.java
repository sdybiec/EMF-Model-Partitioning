package com.humanfactor.emf.partitioning.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.URIConverter;

/**
 * A persisted reverse-reference index (spec §9.4): maps each cross-referenced
 * object id to the partitions that reference it. When an object is re-homed to a
 * new partition, this lets the manager find and fix referrers that are currently
 * <em>unloaded</em> — without loading the whole model — closing the gap left by
 * the loaded-only scan.
 *
 * <p>Persisted as {@code partitionId = comma-separated target ids} through the
 * {@code ResourceSet}'s {@link URIConverter}, so it lives on whatever store backs the
 * model — the local filesystem for {@code file:} URIs, or an object store when one is
 * installed (§13.3). A {@code null} converter/URI makes it in-memory only. Loading is
 * lazy (first access) so it works even when the store handler is registered after
 * construction.
 */
final class ReverseReferenceIndex {

    /** The sidecar's filename, appended to the model base to locate its on-store properties file. */
    static final String SIDECAR_FILENAME = "xref-index.properties";

    private final URIConverter converter;
    private final URI file;
    private final Map<String, Set<String>> targetsByPartition = new HashMap<>();
    private final Map<String, Set<String>> referrersByTarget = new HashMap<>();
    private boolean loaded;

    ReverseReferenceIndex(URIConverter converter, URI file) {
        this.converter = converter;
        this.file = file;
    }

    /** Record the full set of inter-partition targets referenced by {@code partitionId}. */
    void setPartitionTargets(String partitionId, Set<String> targetIds) {
        ensureLoaded();
        Set<String> previous = targetsByPartition.remove(partitionId);
        if (previous != null) {
            for (String target : previous) {
                Set<String> referrers = referrersByTarget.get(target);
                if (referrers != null) {
                    referrers.remove(partitionId);
                    if (referrers.isEmpty()) {
                        referrersByTarget.remove(target);
                    }
                }
            }
        }
        if (!targetIds.isEmpty()) {
            targetsByPartition.put(partitionId, new HashSet<>(targetIds));
            for (String target : targetIds) {
                referrersByTarget.computeIfAbsent(target, k -> new HashSet<>()).add(partitionId);
            }
        }
    }

    void removePartition(String partitionId) {
        setPartitionTargets(partitionId, Set.of());
    }

    /** Partitions that reference {@code targetId} (a copy). */
    Set<String> referrers(String targetId) {
        ensureLoaded();
        Set<String> referrers = referrersByTarget.get(targetId);
        return referrers == null ? Set.of() : new HashSet<>(referrers);
    }

    void save() {
        if (converter == null || file == null) {
            return;
        }
        ensureLoaded();
        Properties props = new Properties();
        targetsByPartition.forEach((partition, targets) -> props.setProperty(partition, String.join(",", targets)));
        try (OutputStream out = converter.createOutputStream(file, Map.of())) {
            props.store(out, "Tessera reverse-reference index");
        } catch (IOException e) {
            throw new UncheckedIOException("failed to save reverse-reference index", e);
        }
    }

    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true; // set first so re-entrant setPartitionTargets during load does not recurse
        if (converter == null || file == null || !converter.exists(file, Map.of())) {
            return;
        }
        Properties props = new Properties();
        try (InputStream in = converter.createInputStream(file, Map.of())) {
            props.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to load reverse-reference index", e);
        }
        for (String partition : props.stringPropertyNames()) {
            String csv = props.getProperty(partition);
            Set<String> targets = csv.isEmpty() ? Set.of() : new HashSet<>(Arrays.asList(csv.split(",")));
            setPartitionTargets(partition, targets);
        }
    }
}
