// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Properties;

/**
 * The file an editor opens for a model Tessera stores: a store is a directory of partitions, sidecars and a journal,
 * with no one file to open, so this small file names it. As properties:
 *
 * <pre>
 * store=model-store   # the store's directory, relative to this file
 * root=_aBc123        # the ID of the model's root partition
 * budget=8            # partitions kept loaded; 0 or absent: no eviction
 * undo=16             # partitions the undo history may hold (HoldingCommandStack)
 * </pre>
 *
 * @param store the store's directory, as written: relative to the descriptor's directory, or absolute
 * @param rootId the ID of the model's root partition
 * @param budget the eviction budget in partitions; 0 for no eviction
 * @param undoPartitions the partitions the undo history may hold
 * @since 2.5.0
 */
public record StoreDescriptor(String store, String rootId, int budget, int undoPartitions) {

    /** The file extension editors register for descriptors. */
    public static final String EXTENSION = "tessera";

    /** The undo history's limit when a descriptor gives none. */
    public static final int DEFAULT_UNDO_PARTITIONS = 16;

    public StoreDescriptor {
        Objects.requireNonNull(store, "store");
        Objects.requireNonNull(rootId, "rootId");
        if (budget < 0 || undoPartitions < 1) {
            throw new IllegalArgumentException("budget " + budget + ", undo " + undoPartitions);
        }
    }

    /** Reads the descriptor in {@code file}. */
    public static StoreDescriptor read(Path file) {
        Properties properties = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String store = properties.getProperty("store");
        String root = properties.getProperty("root");
        if (store == null || root == null) {
            throw new IllegalArgumentException(file + " is not a Tessera store descriptor: it needs store= and root=");
        }
        return new StoreDescriptor(store.trim(), root.trim(), number(properties, "budget", 0),
                number(properties, "undo", DEFAULT_UNDO_PARTITIONS));
    }

    /** Writes this descriptor to {@code file}. */
    public void write(Path file) {
        Properties properties = new Properties();
        properties.setProperty("store", store);
        properties.setProperty("root", rootId);
        properties.setProperty("budget", Integer.toString(budget));
        properties.setProperty("undo", Integer.toString(undoPartitions));
        try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            properties.store(out, "Tessera store descriptor");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The store's directory, for a descriptor in {@code file}. */
    public Path storeDirectory(Path file) {
        Path dir = file.toAbsolutePath().getParent();
        return dir.resolve(store).normalize();
    }

    private static int number(Properties properties, String key, int otherwise) {
        String value = properties.getProperty(key);
        return value == null || value.isBlank() ? otherwise : Integer.parseInt(value.trim());
    }
}
