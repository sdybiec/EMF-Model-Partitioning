// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.internal.IdList;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage;

/**
 * A sidecar shard as an EMF resource (ADR 0017, step 1): it reads and writes the {@code .properties} bytes of the
 * format before it, so a store written by either reads in the other; the same entries write the same bytes; and a
 * shard that holds what it cannot fails its read, which a later read tries again.
 */
class SidecarResourceTest {

    @TempDir
    Path tmp;

    private static SidecarResource shard(org.eclipse.emf.ecore.EClass entryClass) {
        return new SidecarResource(URI.createURI("mem:/shard"), entryClass, "Tessera test shard");
    }

    private static byte[] bytesOf(SidecarResource shard) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        shard.save(out, Map.of());
        return out.toByteArray();
    }

    private static SidecarResource read(byte[] bytes, org.eclipse.emf.ecore.EClass entryClass) throws IOException {
        SidecarResource shard = shard(entryClass);
        shard.load(new ByteArrayInputStream(bytes), Map.of());
        return shard;
    }

    @Test
    void theSameEntriesWriteTheSameBytesInTheOrderOfTheirKeysAndWithNoDate() throws IOException {
        SidecarResource one = shard(SidecarPackage.Literals.CATALOG_ENTRY);
        one.put("p-b", "model-1");
        one.put("p-a", "model-2");
        one.put("p-c", "model-1");
        SidecarResource other = shard(SidecarPackage.Literals.CATALOG_ENTRY);
        other.put("p-c", "model-1");
        other.put("p-a", "model-2");
        other.put("p-b", "model-1");

        byte[] written = bytesOf(one);
        assertArrayEquals(written, bytesOf(other), "the order the entries were made in does not show");
        assertArrayEquals(written, bytesOf(read(written, SidecarPackage.Literals.CATALOG_ENTRY)), "read and written");
        List<String> lines = new String(written, StandardCharsets.ISO_8859_1).lines().toList();
        assertEquals(List.of("#Tessera test shard", "p-a=model-2", "p-b=model-1", "p-c=model-1"), lines);
    }

    /** What an earlier Tessera wrote with {@code Properties.store} reads here, and what is written here reads there. */
    @Test
    void theStoredFormIsTheOneBeforeIt() throws IOException {
        Properties before = new Properties();
        before.setProperty("p-1", "a,b,c");
        before.setProperty("p-été", "x世");
        ByteArrayOutputStream old = new ByteArrayOutputStream();
        before.store(old, "Tessera xref-index shard xref-index-00.properties");

        SidecarResource shard = read(old.toByteArray(), SidecarPackage.Literals.REFERENCE_ENTRY);
        assertEquals(IdList.of(List.of("a", "b", "c")), shard.get("p-1"));
        assertEquals(List.of("x世"), ((IdList) shard.get("p-été")).ids(), "escaped as before");

        Properties after = new Properties();
        after.load(new ByteArrayInputStream(bytesOf(shard)));
        assertEquals(before, after, "an earlier Tessera reads what this one writes");
    }

    @Test
    void aStoredValueIsChangedOnlyWhenItDiffers() {
        SidecarResource shard = shard(SidecarPackage.Literals.LOCATION_ENTRY);
        assertTrue(shard.put("p-1", IdList.of(List.of("o-1", "o-2"))), "a new entry");
        assertFalse(shard.put("p-1", IdList.of(List.of("o-1", "o-2"))), "the same value again");
        assertTrue(shard.put("p-1", IdList.of(List.of("o-1"))), "another value");
        assertTrue(shard.remove("p-1"));
        assertFalse(shard.remove("p-1"), "nothing left to remove");
        assertNull(shard.get("p-1"));
        assertTrue(shard.isEmpty());
        assertTrue(shard.getContents().isEmpty(), "the entries are the resource's contents");
    }

    @Test
    void anEntryIsFoundByItsPartitionsIdAsEmfFindsAnObjectById() {
        SidecarResource shard = shard(SidecarPackage.Literals.CATALOG_ENTRY);
        shard.put("p-1", "model-a");
        assertEquals("p-1", EcoreUtil.getID(shard.getEObject("p-1")));
        assertNull(shard.getEObject("p-2"));
    }

    /** Step 2's XMI and binary formats convert an ID list through EMF's factory: its string form is the stored one. */
    @Test
    void anIdListConvertsThroughEmfAsItIsStored() {
        IdList ids = IdList.of(List.of("o-1", "o-2"));
        String stored = EcoreUtil.convertToString(SidecarPackage.Literals.ID_LIST, ids);
        assertEquals("o-1,o-2", stored);
        assertEquals(ids, EcoreUtil.createFromString(SidecarPackage.Literals.ID_LIST, stored));
        assertThrows(IllegalArgumentException.class, () -> IdList.of(List.of("o,1")), "no comma in an ID");
        assertThrows(IllegalArgumentException.class, () -> IdList.of(List.of("")), "no empty ID");
    }

    @Test
    void aShardThatHoldsWhatItCannotFailsItsReadAndIsReadAgainNextTime() throws IOException {
        ShardedSidecar sidecar = new ShardedSidecar(new ResourceSetImpl().getURIConverter(),
                URI.createFileURI(tmp.toString()), "xref-index", SidecarPackage.Literals.REFERENCE_ENTRY);
        String key = "p-1";
        Path file = tmp.resolve(sidecar.shardName(key));
        String wrongShard = otherShardKey(key);
        write(file, Map.of(key, "a,,b", wrongShard, "c"));

        UncheckedIOException failed = assertThrows(UncheckedIOException.class, () -> sidecar.get(key));
        String message = failed.getCause().getMessage();
        assertTrue(message.contains("empty ID in its list: 'a,,b'"), message);
        assertTrue(message.contains("partition " + wrongShard + "'s entry is in shard"), message);
        assertTrue(sidecar.loadedShardsForTesting().isEmpty(), "a shard that failed its read is not kept");

        write(file, Map.of(key, "a,b"));
        assertEquals(IdList.of(List.of("a", "b")), sidecar.get(key), "read again, and whole");
    }

    @Test
    void aMalformedModelIdFailsTheCatalogsRead() throws IOException {
        ShardedSidecar catalog = new ShardedSidecar(new ResourceSetImpl().getURIConverter(),
                URI.createFileURI(tmp.toString()), "partition-catalog", SidecarPackage.Literals.CATALOG_ENTRY);
        write(tmp.resolve(catalog.shardName("p-1")), Map.of("p-1", ""));
        UncheckedIOException failed = assertThrows(UncheckedIOException.class, () -> catalog.get("p-1"));
        assertTrue(failed.getCause().getMessage().contains("malformed model ID"), failed.getCause().getMessage());
    }

    @Test
    void onlyASidecarEntryWithOneValueCanBeStored() {
        assertThrows(IllegalArgumentException.class, () -> new ShardedSidecar(null, null, "x",
                SidecarPackage.Literals.SIDECAR_ENTRY));
    }

    private static String otherShardKey(String key) {
        for (int i = 0; ; i++) {
            String other = "q-" + i;
            if (ShardedSidecar.shardOf(other) != ShardedSidecar.shardOf(key)) {
                return other;
            }
        }
    }

    private static void write(Path file, Map<String, String> entries) throws IOException {
        Properties properties = new Properties();
        properties.putAll(entries);
        try (OutputStream out = Files.newOutputStream(file)) {
            properties.store(out, null);
        }
    }
}
