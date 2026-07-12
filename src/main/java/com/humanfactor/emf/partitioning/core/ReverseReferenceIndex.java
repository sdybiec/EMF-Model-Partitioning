package com.humanfactor.emf.partitioning.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * A persisted reverse-reference index (spec §9.4): maps each cross-referenced
 * object id to the partitions that reference it. When an object is re-homed to a
 * new partition, this lets the manager find and fix referrers that are currently
 * <em>unloaded</em> — without loading the whole model — closing the gap left by
 * the loaded-only scan.
 *
 * <p>Persisted as {@code partitionId = comma-separated target ids} so it survives
 * reloads. A {@code null} file makes it in-memory only (e.g. non-file stores).
 */
final class ReverseReferenceIndex {

    private final Path file;
    private final Map<String, Set<String>> targetsByPartition = new HashMap<>();
    private final Map<String, Set<String>> referrersByTarget = new HashMap<>();

    ReverseReferenceIndex(Path file) {
        this.file = file;
        load();
    }

    /** Record the full set of inter-partition targets referenced by {@code partitionId}. */
    void setPartitionTargets(String partitionId, Set<String> targetIds) {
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
        Set<String> referrers = referrersByTarget.get(targetId);
        return referrers == null ? Set.of() : new HashSet<>(referrers);
    }

    void save() {
        if (file == null) {
            return;
        }
        Properties props = new Properties();
        targetsByPartition.forEach((partition, targets) -> props.setProperty(partition, String.join(",", targets)));
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            try (var out = Files.newOutputStream(file)) {
                props.store(out, "Tessera reverse-reference index");
            }
        } catch (IOException e) {
            throw new UncheckedIOException("failed to save reverse-reference index", e);
        }
    }

    private void load() {
        if (file == null || !Files.exists(file)) {
            return;
        }
        Properties props = new Properties();
        try (var in = Files.newInputStream(file)) {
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
