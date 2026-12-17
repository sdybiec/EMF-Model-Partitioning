// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.humanfactor.emf.partitioning.internal.IdList;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage;
import com.humanfactor.emf.partitioning.store.InMemoryS3Api;
import com.humanfactor.emf.partitioning.store.PartitionStoreUriHandler;
import com.humanfactor.emf.partitioning.store.S3PartitionStore;

/**
 * The sidecars' stored formats (ADR 0017, step 2): XMI, the default from 2.0, and {@code .properties} behind one seam;
 * the store's marker, which names its format; and the lazy migration of a {@code .properties} store, a shard at a
 * time, with a write failed at each step of it.
 */
class SidecarFormatTest {

    @TempDir
    Path tmp;

    /** Fails the writes and deletes of the files it is armed for, once each. */
    private final Failing failing = new Failing();

    private static final EClass REFERENCES = SidecarPackage.Literals.REFERENCE_ENTRY;

    private SidecarStore store(SidecarFormat setting) {
        ResourceSet rs = new ResourceSetImpl();
        rs.getURIConverter().getURIHandlers().add(0, failing);
        return new SidecarStore(rs.getURIConverter(), URI.createFileURI(tmp.toString()), setting);
    }

    private ShardedSidecar sidecar(SidecarStore store) {
        return new ShardedSidecar(store, "xref-index", REFERENCES);
    }

    private ShardedSidecar sidecar(SidecarFormat setting) {
        return sidecar(store(setting));
    }

    private static IdList ids(String... ids) {
        return IdList.of(List.of(ids));
    }

    /** Keys in {@code count} different shards. */
    private static List<String> keysInShards(int count) {
        List<String> keys = new ArrayList<>();
        java.util.Set<Integer> shards = new java.util.HashSet<>();
        for (int i = 0; keys.size() < count; i++) {
            String key = "p-" + i;
            if (shards.add(ShardedSidecar.shardOf(key))) {
                keys.add(key);
            }
        }
        return keys;
    }

    private List<String> files(String suffix) throws IOException {
        try (Stream<Path> files = Files.list(tmp)) {
            return files.map(f -> f.getFileName().toString()).filter(n -> n.endsWith(suffix)).sorted().toList();
        }
    }

    private Properties marker() throws IOException {
        Properties marker = new Properties();
        try (var in = Files.newInputStream(tmp.resolve(SidecarStore.MARKER))) {
            marker.load(in);
        }
        return marker;
    }

    @ParameterizedTest
    @EnumSource(SidecarFormat.class)
    void eachFormatReadsBackWhatItWroteAndWritesTheSameBytesForTheSameEntries(SidecarFormat format) throws IOException {
        for (EClass entryClass : List.of(SidecarPackage.Literals.CATALOG_ENTRY, REFERENCES,
                SidecarPackage.Literals.LOCATION_ENTRY)) {
            boolean ids = entryClass != SidecarPackage.Literals.CATALOG_ENTRY;
            SidecarResource one = shard(entryClass, format);
            SidecarResource other = shard(entryClass, format);
            for (int i = 0; i < 20; i++) {
                one.put("p-" + i, ids ? ids("o-" + i, "o-é" + i) : "model-é" + (i % 3));
                other.put("p-" + (19 - i), ids ? ids("o-" + (19 - i), "o-é" + (19 - i)) : "model-é" + ((19 - i) % 3));
            }
            byte[] written = bytesOf(one);
            assertArrayEquals(written, bytesOf(other), format + ": the order the entries were made in does not show");
            SidecarResource read = shard(entryClass, format);
            read.load(new ByteArrayInputStream(written), Map.of());
            assertEquals(values(one), values(read), format + " " + entryClass.getName() + " read back");
            assertArrayEquals(written, bytesOf(read), format + ": read and written again, the same bytes");
        }
    }

    private static SidecarResource shard(EClass entryClass, SidecarFormat format) {
        SidecarResource shard = new SidecarResource(URI.createURI("mem:/shard." + format.extension()), entryClass,
                "Tessera test shard");
        shard.setFormat(format);
        return shard;
    }

    private static byte[] bytesOf(SidecarResource shard) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        shard.save(out, Map.of());
        return out.toByteArray();
    }

    private static Map<String, Object> values(SidecarResource shard) {
        Map<String, Object> values = new TreeMap<>();
        shard.entries().forEach((key, entry) -> values.put(key, shard.valueOf(entry)));
        return values;
    }

    @Test
    void theDefaultIsXmi() {
        String before = System.clearProperty(SidecarFormat.SWITCH);
        try {
            assertEquals(SidecarFormat.XMI, SidecarFormat.fromSwitch());
        } finally {
            if (before != null) {
                System.setProperty(SidecarFormat.SWITCH, before);
            }
        }
        assertThrows(IllegalStateException.class, () -> SidecarFormat.parse("binary", SidecarStore.MARKER),
                "binary was measured, and never released");
    }

    @Test
    void thePropertiesSettingWritesNoMarkerAndTheStoreAsBefore() throws IOException {
        ShardedSidecar writing = sidecar(SidecarFormat.PROPERTIES);
        writing.put("p-1", ids("o-1"));
        writing.save();
        assertFalse(Files.exists(tmp.resolve(SidecarStore.MARKER)), "no marker");
        assertEquals(List.of(writing.shardName("p-1")), files(""));
        assertTrue(writing.shardName("p-1").endsWith(".properties"));
    }

    @Test
    void aNewStoreIsMarkedAndWrittenInXmi() throws IOException {
        SidecarFormat format = SidecarFormat.XMI;
        ShardedSidecar writing = sidecar(format);
        writing.put("p-1", ids("o-1", "o-2"));
        writing.save();
        assertEquals(SidecarStore.JOURNALED_XMI, marker().getProperty("format"), "marked for 2.5 and later");
        assertEquals(SidecarPackage.eNS_URI, marker().getProperty("model"));
        assertEquals(List.of(writing.shardName("p-1")), files("." + format.extension()));
        assertEquals(List.of(), files(".properties").stream().filter(n -> !n.equals(SidecarStore.MARKER)).toList());

        ShardedSidecar reading = sidecar(SidecarFormat.PROPERTIES); // its setting gives way to the marker
        assertEquals(ids("o-1", "o-2"), reading.get("p-1"));
        reading.put("p-1", ids("o-3"));
        reading.save();
        assertEquals(List.of(writing.shardName("p-1")), files("." + format.extension()), "written in the marker's");
        assertEquals(ids("o-3"), sidecar(SidecarFormat.PROPERTIES).get("p-1"));
    }

    /** A {@code .properties} store opened as XMI: a shard migrates when it is read, at the next save, not before. */
    @Test
    void aPropertiesStoreMigratesAShardAtATimeAsItIsRead() throws IOException {
        List<String> keys = keysInShards(3);
        ShardedSidecar before = sidecar(SidecarFormat.PROPERTIES);
        keys.forEach(key -> before.put(key, ids("o-" + key)));
        before.save();
        assertEquals(3, files(".properties").size());

        ShardedSidecar migrating = sidecar(SidecarFormat.XMI);
        assertEquals(ids("o-" + keys.get(0)), migrating.get(keys.get(0)), "read from its .properties file");
        assertEquals(1, migrating.save(), "the shard read is written again, in XMI");
        assertEquals(SidecarStore.JOURNALED_XMI, marker().getProperty("format"));
        assertEquals(List.of(migrating.shardName(keys.get(0))), files(".sxmi"));
        assertEquals(2, files(".properties").stream().filter(n -> !n.equals(SidecarStore.MARKER)).count(),
                "its .properties file is deleted; the others are not read, and stay");
        assertEquals(0, migrating.save(), "nothing more to migrate until it is read");

        ShardedSidecar later = sidecar(SidecarFormat.PROPERTIES); // follows the marker
        for (String key : keys) {
            assertEquals(ids("o-" + key), later.get(key), "every entry, migrated or not: " + key);
        }
        later.readAll();
        later.save();
        assertEquals(3, files(".sxmi").size(), "every shard read is migrated");
        assertEquals(List.of(SidecarStore.MARKER), files(".properties"));
    }

    @Test
    void aShardWithBothFilesIsReadFromTheStoresFormat() throws IOException {
        ShardedSidecar xmi = sidecar(SidecarFormat.XMI);
        xmi.put("p-1", ids("new"));
        xmi.save();
        writeProperties(xmi.shardName("p-1").replace(".sxmi", ".properties"), Map.of("p-1", "stale"));
        assertEquals(ids("new"), sidecar(SidecarFormat.XMI).get("p-1"), "the store's format wins");
    }

    @Test
    void aFailedMarkerWriteChangesNothingAndTheNextSaveDoesIt() throws IOException {
        ShardedSidecar before = sidecar(SidecarFormat.PROPERTIES);
        before.put("p-1", ids("o-1"));
        before.save();
        ShardedSidecar migrating = sidecar(SidecarFormat.XMI);
        migrating.put("p-1", ids("o-2"));
        failing.fail(name -> name.equals(SidecarStore.MARKER));

        assertThrows(UncheckedIOException.class, migrating::save);
        assertFalse(Files.exists(tmp.resolve(SidecarStore.MARKER)));
        assertEquals(List.of(), files(".sxmi"));
        assertEquals(ids("o-1"), sidecar(SidecarFormat.PROPERTIES).get("p-1"), "the store as it was");

        assertEquals(1, migrating.save(), "saved again");
        assertEquals(ids("o-2"), sidecar(SidecarFormat.PROPERTIES).get("p-1"));
        assertEquals(1, files(".sxmi").size());
    }

    @Test
    void aFailedShardWriteLeavesTheOldFileToReadAndTheNextSaveMigratesIt() throws IOException {
        ShardedSidecar before = sidecar(SidecarFormat.PROPERTIES);
        before.put("p-1", ids("o-1"));
        before.save();
        ShardedSidecar migrating = sidecar(SidecarFormat.XMI);
        migrating.put("p-1", ids("o-2"));
        failing.fail(name -> name.endsWith(".sxmi"));

        assertThrows(UncheckedIOException.class, migrating::save);
        assertEquals(SidecarStore.JOURNALED_XMI, marker().getProperty("format"), "the marker was written first");
        assertEquals(ids("o-1"), sidecar(SidecarFormat.PROPERTIES).get("p-1"), "read from its .properties file still");

        migrating.save();
        assertEquals(ids("o-2"), sidecar(SidecarFormat.PROPERTIES).get("p-1"));
        assertEquals(List.of(SidecarStore.MARKER), files(".properties"), "and its old file deleted");
    }

    @Test
    void aFailedDeleteOfTheOldFileLeavesTheShardDirtyAndTheNewFileRead() throws IOException {
        ShardedSidecar before = sidecar(SidecarFormat.PROPERTIES);
        before.put("p-1", ids("o-1"));
        before.save();
        ShardedSidecar migrating = sidecar(SidecarFormat.XMI);
        migrating.put("p-1", ids("o-2"));
        failing.fail(name -> name.endsWith(".properties") && !name.equals(SidecarStore.MARKER));

        assertThrows(UncheckedIOException.class, migrating::save);
        assertEquals(1, files(".sxmi").size(), "the new file is written");
        assertEquals(ids("o-2"), sidecar(SidecarFormat.PROPERTIES).get("p-1"), "and read, over the old one");

        assertEquals(1, migrating.save(), "the shard is saved again");
        assertEquals(List.of(SidecarStore.MARKER), files(".properties"), "and its old file deleted then");
    }

    @Test
    void anEmptiedShardLeavesNeitherFile() throws IOException {
        ShardedSidecar before = sidecar(SidecarFormat.PROPERTIES);
        before.put("p-1", ids("o-1"));
        before.save();
        ShardedSidecar migrating = sidecar(SidecarFormat.XMI);
        migrating.remove("p-1");
        migrating.save();
        assertEquals(List.of(), files(".sxmi"));
        assertEquals(List.of(SidecarStore.MARKER), files(".properties"));
    }

    /** A store 2.0 to 2.3 marked is read as XMI, and marked again for 2.5 and later when it is first written. */
    @Test
    void aMarkerAnEarlierVersionWroteIsReadAndReplacedByTheFirstWrite() throws IOException {
        writeProperties(SidecarStore.MARKER, Map.of("format", "xmi", "model", SidecarPackage.eNS_URI));
        ShardedSidecar writing = sidecar(SidecarFormat.PROPERTIES); // its setting gives way to the marker
        writing.put("p-1", ids("o-1"));
        assertEquals("xmi", marker().getProperty("format"), "reading changes nothing");

        writing.save();
        assertEquals(SidecarStore.JOURNALED_XMI, marker().getProperty("format"));
        assertEquals(List.of(writing.shardName("p-1")), files(".sxmi"));
        assertEquals(ids("o-1"), sidecar(SidecarFormat.PROPERTIES).get("p-1"));
    }

    @Test
    void aMarkerOfAnotherStoredModelIsRefused() throws IOException {
        writeProperties(SidecarStore.MARKER,
                Map.of("format", "xmi", "model", "http://humanfactor.com/emf/partitioning/sidecar/9.0"));
        UncheckedIOException failed = assertThrows(UncheckedIOException.class,
                () -> sidecar(SidecarFormat.PROPERTIES).get("p-1"));
        assertTrue(failed.getCause().getMessage().contains("sidecar/9.0"), failed.getCause().getMessage());
    }

    @Test
    void aShardOfAnotherClassOfEntryFailsItsRead() throws IOException {
        ShardedSidecar catalog = new ShardedSidecar(store(SidecarFormat.XMI), "xref-index",
                SidecarPackage.Literals.CATALOG_ENTRY);
        catalog.put("p-1", "model-a");
        catalog.save();
        UncheckedIOException failed = assertThrows(UncheckedIOException.class,
                () -> sidecar(SidecarFormat.XMI).get("p-1"));
        assertTrue(failed.getCause().getMessage().contains("CatalogEntry"), failed.getCause().getMessage());
    }

    /**
     * Two sessions mark a new store at once, through a store with conditional writes: the second's marker write
     * conflicts, and it goes on, as the first's marker names the one format a marker names.
     */
    @Test
    void theSecondOfTwoSessionsToMarkAStoreGoesOn() {
        InMemoryS3Api bucket = new InMemoryS3Api("bucket");
        URI directory = URI.createURI("s3://bucket/model");
        ShardedSidecar first = overStore(bucket, directory, SidecarFormat.XMI);
        ShardedSidecar second = overStore(bucket, directory, SidecarFormat.XMI);
        first.put("p-1", ids("o-1"));
        second.put("p-2", ids("o-2"));
        second.get("p-1");
        first.save();
        assertEquals(1, second.save(), "no conflict over a marker that says the same");
        ShardedSidecar reading = overStore(bucket, directory, SidecarFormat.PROPERTIES);
        assertEquals(ids("o-1"), reading.get("p-1"));
        assertEquals(ids("o-2"), reading.get("p-2"));
    }

    private static ShardedSidecar overStore(InMemoryS3Api bucket, URI directory, SidecarFormat setting) {
        ResourceSet rs = new ResourceSetImpl();
        rs.getURIConverter().getURIHandlers().add(0, new PartitionStoreUriHandler("s3", new S3PartitionStore(bucket)));
        return new ShardedSidecar(new SidecarStore(rs.getURIConverter(), directory, setting), "xref-index",
                REFERENCES);
    }

    private void writeProperties(String file, Map<String, String> entries) throws IOException {
        Properties properties = new Properties();
        properties.putAll(entries);
        try (OutputStream out = Files.newOutputStream(tmp.resolve(file))) {
            properties.store(out, null);
        }
    }

    /** Local files, whose writes and deletes fail for the names it is armed with, once. */
    private static final class Failing extends FileURIHandlerImpl {
        private Predicate<String> armed = name -> false;

        void fail(Predicate<String> names) {
            armed = names;
        }

        private void check(URI uri) throws IOException {
            if (armed.test(uri.lastSegment())) {
                armed = name -> false;
                throw new IOException("injected failure: " + uri.lastSegment());
            }
        }

        @Override
        public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
            check(uri);
            return super.createOutputStream(uri, options);
        }

        @Override
        public void delete(URI uri, Map<?, ?> options) throws IOException {
            check(uri);
            super.delete(uri, options);
        }
    }
}
