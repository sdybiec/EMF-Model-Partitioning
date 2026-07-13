package com.humanfactor.emf.partitioning.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * A persisted {@code partitionId → modelId} catalog (spec §10.5). Records which
 * model each partition belongs to so a partition can be re-registered with the
 * correct model when it loads — without walking the containment tree — enabling a
 * released (or freshly reloaded) model to be re-attached under full management.
 *
 * <p>Persisted as a {@code partition-catalog.properties} sidecar next to the
 * partition files, so it survives across manager instances and processes. A
 * {@code null} file makes it in-memory only (non-file stores).
 */
final class PartitionCatalog {

    private final Path file;
    private final ConcurrentMap<String, String> modelByPartition = new ConcurrentHashMap<>();

    PartitionCatalog(Path file) {
        this.file = file;
        load();
    }

    /** Record that {@code partitionId} belongs to model {@code modelId}. */
    void put(String partitionId, String modelId) {
        modelByPartition.put(partitionId, modelId);
    }

    void remove(String partitionId) {
        modelByPartition.remove(partitionId);
    }

    /** The model owning {@code partitionId}, or {@code null} if unknown. */
    String modelIdOf(String partitionId) {
        return modelByPartition.get(partitionId);
    }

    /** A snapshot of the partition ids belonging to {@code modelId}. */
    java.util.Set<String> partitionsOf(String modelId) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        modelByPartition.forEach((partitionId, owner) -> {
            if (owner.equals(modelId)) {
                ids.add(partitionId);
            }
        });
        return ids;
    }

    void save() {
        if (file == null) {
            return;
        }
        Properties props = new Properties();
        modelByPartition.forEach(props::setProperty);
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            try (var out = Files.newOutputStream(file)) {
                props.store(out, "Tessera partition catalog (partitionId=modelId)");
            }
        } catch (IOException e) {
            throw new UncheckedIOException("failed to save partition catalog", e);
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
            throw new UncheckedIOException("failed to load partition catalog", e);
        }
        for (String partitionId : props.stringPropertyNames()) {
            modelByPartition.put(partitionId, props.getProperty(partitionId));
        }
    }
}
