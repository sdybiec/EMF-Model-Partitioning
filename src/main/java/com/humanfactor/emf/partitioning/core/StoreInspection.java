// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.impl.ExtensibleURIConverterImpl;

import com.humanfactor.emf.partitioning.internal.IdList;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * What a store holds, read without opening it for editing: its partitions and their sizes, its models, its sidecars
 * and their shards, and where they disagree. The inspection API of the workbench
 * (docs/research/proposal-workbench.md, section 5.1), for tools that show a store to its users.
 *
 * <p><b>It never writes.</b> It opens no manager, takes no lock, writes no marker and migrates no shard, so it is safe
 * on a store a running application is using. It loads no partition: what it knows of one comes from the file's size
 * and the sidecars' entries. What it reports is the files as they were while it read them, which a save running at
 * the same time may change part way; reading again is the remedy.
 *
 * <p>The store is a directory on the local file system, laid out as {@link DefaultPartitionUriResolver} lays it out:
 * the partitions in {@code partitions/}, the sidecars' shards and their marker beside it.
 *
 * @since 2.3.0
 */
public final class StoreInspection {

    /**
     * One stored partition.
     *
     * @param id                 the partition's ID, from its file's name
     * @param fileName           its file's name
     * @param bytes              its file's size
     * @param modelId            the model the catalog records it in, or {@code null} if the catalog has no entry
     * @param objects            the objects the location index records it as holding, or {@code -1} if it has no
     *                           entry
     * @param referencedTargets  the objects in other partitions the reverse-reference index records it as referring
     *                           to, or {@code 0} if it has no entry
     */
    public record PartitionInfo(String id, String fileName, long bytes, String modelId, int objects,
                                int referencedTargets) {
    }

    /**
     * One model: the partitions the catalog records in it that are stored.
     *
     * @param id         the model's ID, the ID of its root partition
     * @param partitions how many of its partitions are stored
     * @param bytes      their files' total size
     * @param objects    the objects the location index records them as holding
     */
    public record ModelInfo(String id, int partitions, long bytes, long objects) {
    }

    /**
     * One sidecar.
     *
     * @param name       its prefix: {@code partition-catalog}, {@code location-index} or {@code xref-index}
     * @param shardFiles how many shard files it has, in either format
     * @param bytes      their total size
     * @param entries    how many partitions it has an entry for
     */
    public record SidecarInfo(String name, int shardFiles, long bytes, int entries) {
    }

    /**
     * A store's inspection.
     *
     * @param directory  the store's directory
     * @param format     the sidecars' format, as the store's marker names it ({@code xmi}), or {@code properties} for a
     *                   store with no marker (one written before 2.0, or not yet saved)
     * @param partitions every stored partition, by ID
     * @param models     every model the catalog records a stored partition in, largest first
     * @param sidecars   the three sidecars
     * @param findings   where the files and the sidecars disagree, one line each; empty if they agree
     */
    public record Report(Path directory, String format, List<PartitionInfo> partitions, List<ModelInfo> models,
                         List<SidecarInfo> sidecars, List<String> findings) {

        /** The partitions' files' total size. */
        public long partitionBytes() {
            return partitions.stream().mapToLong(PartitionInfo::bytes).sum();
        }

        /** The objects the location index records, over every stored partition with an entry. */
        public long objects() {
            return partitions.stream().filter(p -> p.objects() >= 0).mapToLong(PartitionInfo::objects).sum();
        }

        /** The sidecars' shard files' total size. */
        public long sidecarBytes() {
            return sidecars.stream().mapToLong(SidecarInfo::bytes).sum();
        }
    }

    private static final String PARTITIONS = "partitions";
    private static final String EXTENSION = ".xmi";
    private static final List<String> SIDECARS = List.of(PartitionCatalog.SIDECAR_PREFIX,
            LocationIndex.SIDECAR_PREFIX, ReverseReferenceIndex.SIDECAR_PREFIX);

    private StoreInspection() {
    }

    /**
     * Inspect the store in {@code directory}.
     *
     * @throws IOException if the directory cannot be listed, or a file's size read
     * @throws UncheckedIOException if a sidecar shard cannot be read, or the marker names a sidecar model this version
     *         cannot read
     */
    public static Report inspect(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            throw new IOException(directory + " is not a directory");
        }
        URI base = URI.createFileURI(directory.toAbsolutePath().toString());
        // A store with no marker is read in both formats: XMI first, then .properties, as a session reads it.
        SidecarStore store = new SidecarStore(new ExtensibleURIConverterImpl(), base, SidecarFormat.XMI);
        SidecarFormat marked = store.marked();
        Map<String, Object> catalog = new PartitionCatalog(store).sidecar().entries();
        Map<String, Object> locations = new LocationIndex(store).sidecar().entries();
        Map<String, Object> references = new ReverseReferenceIndex(store).sidecar().entries();

        Map<String, PartitionInfo> partitions = new TreeMap<>();
        Path partitionDirectory = directory.resolve(PARTITIONS);
        if (Files.isDirectory(partitionDirectory)) {
            try (Stream<Path> files = Files.list(partitionDirectory)) {
                for (Path file : (Iterable<Path>) files.sorted()::iterator) {
                    String name = file.getFileName().toString();
                    if (!Files.isRegularFile(file) || !name.endsWith(EXTENSION)) {
                        continue; // a temporary file of a write in progress, or not a partition
                    }
                    String id = DefaultPartitionUriResolver.idOf(name.substring(0, name.length() - EXTENSION.length()));
                    Object model = catalog.get(id);
                    partitions.put(id, new PartitionInfo(id, name, Files.size(file),
                            model == null ? null : model.toString(), count(locations.get(id), -1),
                            count(references.get(id), 0)));
                }
            }
        }

        List<String> findings = new ArrayList<>();
        for (PartitionInfo partition : partitions.values()) {
            if (partition.modelId() == null) {
                findings.add("partition " + partition.id() + " is stored, but the catalog has no entry for it");
            }
        }
        for (String id : new TreeSet<>(catalog.keySet())) {
            if (!partitions.containsKey(id)) {
                findings.add("the catalog records partition " + id + " in model " + catalog.get(id)
                        + ", but it has no file");
            }
        }
        for (String id : new TreeSet<>(locations.keySet())) {
            if (!partitions.containsKey(id)) {
                findings.add("the location index has an entry for partition " + id + ", which has no file");
            }
        }

        Map<String, long[]> byModel = new LinkedHashMap<>(); // partitions, bytes, objects
        for (PartitionInfo partition : partitions.values()) {
            if (partition.modelId() != null) {
                long[] model = byModel.computeIfAbsent(partition.modelId(), m -> new long[3]);
                model[0]++;
                model[1] += partition.bytes();
                model[2] += Math.max(0, partition.objects());
            }
        }
        List<ModelInfo> models = new ArrayList<>();
        byModel.forEach((id, m) -> models.add(new ModelInfo(id, (int) m[0], m[1], m[2])));
        models.sort(Comparator.comparingLong(ModelInfo::bytes).reversed().thenComparing(ModelInfo::id));

        List<SidecarInfo> sidecars = new ArrayList<>();
        Map<String, Integer> entries = Map.of(PartitionCatalog.SIDECAR_PREFIX, catalog.size(),
                LocationIndex.SIDECAR_PREFIX, locations.size(), ReverseReferenceIndex.SIDECAR_PREFIX, references.size());
        Set<String> legacy = new TreeSet<>();
        for (String prefix : SIDECARS) {
            int files = 0;
            long bytes = 0;
            try (Stream<Path> all = Files.list(directory)) {
                for (Path file : (Iterable<Path>) all::iterator) {
                    String name = file.getFileName().toString();
                    if (name.startsWith(prefix + "-") && Files.isRegularFile(file)) {
                        files++;
                        bytes += Files.size(file);
                        if (marked == SidecarFormat.XMI && name.endsWith(".properties")) {
                            legacy.add(name);
                        }
                    }
                }
            }
            sidecars.add(new SidecarInfo(prefix, files, bytes, entries.get(prefix)));
        }
        if (!legacy.isEmpty()) {
            findings.add(legacy.size() + " shard file(s) are still in the .properties format of a store before 2.0;"
                    + " a save migrates each the first time it writes it");
        }
        return new Report(directory, marked == null ? SidecarFormat.PROPERTIES.id() : marked.id(),
                List.copyOf(partitions.values()), List.copyOf(models), List.copyOf(sidecars), List.copyOf(findings));
    }

    /** The IDs in an index's entry, or {@code absent} if there is none. */
    private static int count(Object entry, int absent) {
        return entry instanceof IdList ids ? ids.ids().size() : absent;
    }
}
