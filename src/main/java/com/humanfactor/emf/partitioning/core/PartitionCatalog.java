package com.humanfactor.emf.partitioning.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.URIConverter;

/**
 * A persisted {@code partitionId → modelId} catalog (spec §10.5). Records which
 * model each partition belongs to so a partition can be re-registered with the
 * correct model when it loads — without walking the containment tree — enabling a
 * released (or freshly reloaded) model to be re-attached under full management.
 *
 * <p>Persisted as a {@code partition-catalog.properties} sidecar next to the partition
 * files, through the {@code ResourceSet}'s {@link URIConverter}, so it lives on whatever
 * store backs the model — the local filesystem, or an object store when one is installed
 * (§13.3) — and survives across manager instances and processes. A {@code null}
 * converter/URI makes it in-memory only. Loading is lazy (first access) so it works even
 * when the store handler is registered after construction.
 */
final class PartitionCatalog {

    /** The sidecar's filename, appended to the model base to locate its on-store properties file. */
    static final String SIDECAR_FILENAME = "partition-catalog.properties";

    private final URIConverter converter;
    private final URI file;
    private final ConcurrentMap<String, String> modelByPartition = new ConcurrentHashMap<>();
    private volatile boolean loaded;

    PartitionCatalog(URIConverter converter, URI file) {
        this.converter = converter;
        this.file = file;
    }

    /** Record that {@code partitionId} belongs to model {@code modelId}. */
    void put(String partitionId, String modelId) {
        ensureLoaded();
        modelByPartition.put(partitionId, modelId);
    }

    void remove(String partitionId) {
        ensureLoaded();
        modelByPartition.remove(partitionId);
    }

    /** The model owning {@code partitionId}, or {@code null} if unknown. */
    String modelIdOf(String partitionId) {
        ensureLoaded();
        return modelByPartition.get(partitionId);
    }

    /** A snapshot of the partition ids belonging to {@code modelId}. */
    Set<String> partitionsOf(String modelId) {
        ensureLoaded();
        Set<String> ids = new HashSet<>();
        modelByPartition.forEach((partitionId, owner) -> {
            if (owner.equals(modelId)) {
                ids.add(partitionId);
            }
        });
        return ids;
    }

    void save() {
        if (converter == null || file == null) {
            return;
        }
        ensureLoaded();
        Properties props = new Properties();
        modelByPartition.forEach(props::setProperty);
        try (OutputStream out = converter.createOutputStream(file, Map.of())) {
            props.store(out, "Tessera partition catalog (partitionId=modelId)");
        } catch (IOException e) {
            throw new UncheckedIOException("failed to save partition catalog", e);
        }
    }

    private synchronized void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        if (converter == null || file == null || !converter.exists(file, Map.of())) {
            return;
        }
        Properties props = new Properties();
        try (InputStream in = converter.createInputStream(file, Map.of())) {
            props.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to load partition catalog", e);
        }
        for (String partitionId : props.stringPropertyNames()) {
            modelByPartition.put(partitionId, props.getProperty(partitionId));
        }
    }
}
