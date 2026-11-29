// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import org.eclipse.emf.common.util.URI;

/**
 * Content-addressed {@link ManifestCommit} with an atomic manifest flip (spec
 * §13.5). Staged partition bytes are written to content-addressed object files;
 * {@link #commit()} publishes them all at once by atomically replacing a single
 * manifest file that maps each partition name to its current content hash. The
 * manifest doubles as the enumeration index (§13.5-4).
 *
 * <p>Because publication is one atomic rename of the manifest, a multi-partition
 * commit is all-or-nothing: readers see either the old manifest or the new one,
 * never a partial state.
 */
public final class LocalManifestCommit implements ManifestCommit {

    private final Path objectsDir;
    private final Path stagingDir;
    private final Path manifestFile;
    private final Map<String, Path> staged = new LinkedHashMap<>();
    private int sequence;

    public LocalManifestCommit(Path baseDir) {
        this.objectsDir = baseDir.resolve("objects");
        this.stagingDir = baseDir.resolve("staging");
        this.manifestFile = baseDir.resolve("manifest.properties");
        try {
            Files.createDirectories(objectsDir);
            Files.createDirectories(stagingDir);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to initialize store at " + baseDir, e);
        }
    }

    @Override
    public void stage(URI resource, byte[] content) {
        String name = resource.lastSegment();
        Path stagingPath = stagingDir.resolve(name + "." + (sequence++) + ".staging");
        try {
            Files.write(stagingPath, content);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to stage " + resource, e);
        }
        staged.put(name, stagingPath);
    }

    @Override
    public void commit() {
        Map<String, String> manifest = readManifest();
        try {
            for (Map.Entry<String, Path> entry : staged.entrySet()) {
                byte[] content = Files.readAllBytes(entry.getValue());
                String hash = LocalFileSystemStore.sha256Hex(content);
                Path object = objectsDir.resolve(hash);
                if (Files.exists(object)) {
                    Files.deleteIfExists(entry.getValue());
                } else {
                    Files.move(entry.getValue(), object, StandardCopyOption.ATOMIC_MOVE);
                }
                manifest.put(entry.getKey(), hash);
            }
            writeManifestAtomically(manifest); // single atomic publish
        } catch (IOException e) {
            throw new UncheckedIOException("failed to commit", e);
        }
        staged.clear();
    }

    @Override
    public void abort() {
        for (Path stagingPath : staged.values()) {
            try {
                Files.deleteIfExists(stagingPath);
            } catch (IOException e) {
                throw new UncheckedIOException("failed to discard staged file", e);
            }
        }
        staged.clear();
    }

    /** The partition names currently published by the manifest (enumeration, §13.5-4). */
    public Set<String> enumeratePartitions() {
        return readManifest().keySet();
    }

    /** Read the currently published content of a partition by name. */
    public byte[] read(String partitionName) {
        String hash = readManifest().get(partitionName);
        if (hash == null) {
            throw new IllegalArgumentException("no committed partition named " + partitionName);
        }
        try {
            return Files.readAllBytes(objectsDir.resolve(hash));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + partitionName, e);
        }
    }

    private Map<String, String> readManifest() {
        Map<String, String> map = new LinkedHashMap<>();
        if (!Files.exists(manifestFile)) {
            return map;
        }
        Properties props = new Properties();
        try (var in = Files.newInputStream(manifestFile)) {
            props.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read manifest", e);
        }
        props.forEach((k, v) -> map.put((String) k, (String) v));
        return map;
    }

    private void writeManifestAtomically(Map<String, String> manifest) throws IOException {
        Properties props = new Properties();
        manifest.forEach(props::setProperty);
        Path temp = Files.createTempFile(manifestFile.toAbsolutePath().getParent(), ".manifest", ".tmp");
        try (var out = Files.newOutputStream(temp)) {
            props.store(out, "Tessera partition manifest");
        }
        Files.move(temp, manifestFile,
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
