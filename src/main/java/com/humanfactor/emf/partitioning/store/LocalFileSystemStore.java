// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;

/**
 * Local-filesystem {@link PartitionStore} (spec §13.3–13.4). The version token is
 * a content hash (an ETag analogue, §13.2); a conditional write performs the
 * compare-and-set (§13.5) and publishes atomically via a temp-file rename.
 */
public final class LocalFileSystemStore implements PartitionStore {

    /** How the temporary file of a write in progress is named, before its rename publishes it. */
    private static final String TEMP_PREFIX = ".tessera";
    private static final String TEMP_SUFFIX = ".tmp";

    @Override
    public boolean exists(URI resource) {
        return Files.exists(toPath(resource));
    }

    @Override
    public InputStream openInput(URI resource) {
        try {
            return Files.newInputStream(toPath(resource));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to open " + resource, e);
        }
    }

    @Override
    public OutputStream openOutput(URI resource) {
        try {
            return new AtomicRenameOutputStream(toPath(resource));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to open output for " + resource, e);
        }
    }

    @Override
    public OutputStream openConditionalOutput(URI resource, String expectedToken) {
        String current = versionToken(resource);
        if (!Objects.equals(current, expectedToken)) {
            throw new ConflictException("stale token for " + resource
                    + ": expected " + expectedToken + " but was " + current);
        }
        try {
            return new AtomicRenameOutputStream(toPath(resource));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to open output for " + resource, e);
        }
    }

    @Override
    public void delete(URI resource) {
        try {
            Files.deleteIfExists(toPath(resource));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to delete " + resource, e);
        }
    }

    /** The regular files in {@code directory}, without the temporary files of writes in progress. */
    @Override
    public List<URI> list(URI directory) {
        Path path = toPath(directory);
        if (!Files.isDirectory(path)) {
            return List.of();
        }
        List<URI> files = new ArrayList<>();
        try (Stream<Path> children = Files.list(path)) {
            children.filter(Files::isRegularFile)
                    .map(child -> child.getFileName().toString())
                    .filter(name -> !(name.startsWith(TEMP_PREFIX) && name.endsWith(TEMP_SUFFIX)))
                    .sorted()
                    .forEach(name -> files.add(directory.appendSegment(name)));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to list " + directory, e);
        }
        return files;
    }

    @Override
    public String versionToken(URI resource) {
        Path path = toPath(resource);
        if (!Files.exists(path)) {
            return null; // absent — a conditional write with expectedToken == null creates it
        }
        try {
            return sha256Hex(Files.readAllBytes(path));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to hash " + resource, e);
        }
    }

    private static Path toPath(URI resource) {
        String fileString = resource.toFileString();
        if (fileString == null) {
            throw new IllegalArgumentException("not a file URI: " + resource);
        }
        return Path.of(fileString);
    }

    static String sha256Hex(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Writes to a temp file and atomically renames to the target on close. */
    private static final class AtomicRenameOutputStream extends OutputStream {

        private final Path target;
        private final Path temp;
        private final OutputStream delegate;

        AtomicRenameOutputStream(Path target) throws IOException {
            this.target = target;
            Path parent = target.toAbsolutePath().getParent();
            Files.createDirectories(parent);
            this.temp = Files.createTempFile(parent, TEMP_PREFIX, TEMP_SUFFIX);
            this.delegate = Files.newOutputStream(temp);
        }

        @Override
        public void write(int b) throws IOException {
            delegate.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            delegate.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            delegate.flush();
        }

        @Override
        public void close() throws IOException {
            delegate.close();
            Files.move(temp, target,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
