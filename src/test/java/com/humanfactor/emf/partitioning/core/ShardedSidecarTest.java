// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.internal.IdList;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage;

/**
 * What sharding the sidecars is for (spec §6.3, §9.4, §10.5, §13.6).
 *
 * <p>Two costs, both measured on Sonoteca's model in its S-08 spike and neither visible in a test
 * before this one. A cold open answered a single {@code modelIdOf} for the root partition by reading
 * the whole 1.2 MB catalog — 129 bytes an object, 40% of cold residency, into a map a cold start never
 * reads again. And every {@code save()} rewrote both sidecars in full, a 3.7 MB write for a
 * one-partition edit, <b>including a save with nothing dirty</b>, because {@code save} loaded before it
 * stored. The second contradicts §6.3's persist-only-dirty and the blast-radius containment §13.6
 * claims from it, so these tests are as much regression tests for a stated property as they are for a
 * new one.
 *
 * <p>Asserted structurally rather than by timing or heap: how many shard files a lookup reads, and how
 * many a save writes. Those are exact, and they are what the costs above are made of.
 */
class ShardedSidecarTest {

    @TempDir
    Path tmp;

    private ShardedSidecar references() {
        ResourceSet rs = new ResourceSetImpl();
        return new ShardedSidecar(rs.getURIConverter(), URI.createFileURI(tmp.toString()), "catalog",
                SidecarPackage.Literals.REFERENCE_ENTRY);
    }

    private ShardedSidecar sidecar() {
        ResourceSet rs = new ResourceSetImpl();
        return new ShardedSidecar(rs.getURIConverter(), URI.createFileURI(tmp.toString()), "catalog",
                SidecarPackage.Literals.CATALOG_ENTRY);
    }

    @Test
    void aLookupReadsOneShardOfTwoHundredAndFiftySix() {
        ShardedSidecar writing = sidecar();
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            String key = "p-" + UUID.randomUUID();
            keys.add(key);
            writing.put(key, "model-" + (i % 7));
        }
        writing.save();

        // The spread is the point: 2,000 random ids over 256 shards should touch most of them, and a
        // sidecar that lands everything in one file has gained nothing.
        assertTrue(shardsOnDisk() > 200, "ids spread across shards: " + shardsOnDisk());

        ShardedSidecar reading = sidecar();
        String one = keys.iterator().next();
        assertEquals(0, reading.loadedShardsForTesting().size(),
                "nothing is read before anything is asked");
        String value = (String) reading.get(one);
        assertTrue(value != null && value.startsWith("model-"), "the value came back: " + value);
        assertEquals(1, reading.loadedShardsForTesting().size(),
                "one lookup read one shard, not the whole sidecar");
    }

    @Test
    void aSaveWritesOnlyTheShardsThatChanged() {
        ShardedSidecar writing = sidecar();
        for (int i = 0; i < 500; i++) {
            writing.put("p-" + UUID.randomUUID(), "model-a");
        }
        writing.save();
        int all = shardsOnDisk();
        assertTrue(all > 100, "spread: " + all);

        // Touch one key in a fresh instance and save: exactly one shard file may be written.
        //
        // Asserted on the count save() reports, not on file lengths or timestamps. The first version
        // of this test compared lengths, and a mutant that made save() write every shard it knew
        // about SURVIVED it -- rewriting a shard with the same bytes leaves its length alone, so the
        // witness could not see the write the whole class exists to avoid.
        ShardedSidecar editing = sidecar();
        editing.put("p-" + UUID.randomUUID(), "model-b");
        assertEquals(1, editing.save(), "one changed key wrote one shard, not " + all);
    }

    /**
     * Putting a value a key already has changes nothing, so it writes nothing. Every save puts each saved
     * partition's catalog entry and targets, mostly unchanged, and each such put used to mark its shard dirty: the
     * save rewrote it, and with two hosts on one store, overwrote what the other had written to it since.
     */
    @Test
    void puttingTheValueAKeyAlreadyHasWritesNothing() {
        ShardedSidecar writing = sidecar();
        writing.put("p-1", "model-a");
        writing.save();

        ShardedSidecar again = sidecar();
        again.put("p-1", "model-a");
        assertEquals(0, again.save(), "an unchanged value wrote no shard");
        again.put("p-1", "model-b");
        assertEquals(1, again.save(), "a changed one wrote its shard");
    }

    /**
     * The one that is a bug rather than a cost: saving when nothing changed used to rewrite
     * everything, because {@code save} called {@code ensureLoaded} and then stored the lot.
     */
    @Test
    void aSaveWithNothingDirtyWritesNothingAtAll() {
        ShardedSidecar writing = sidecar();
        for (int i = 0; i < 200; i++) {
            writing.put("p-" + UUID.randomUUID(), "model-a");
        }
        writing.save();

        ShardedSidecar quiet = sidecar();
        assertEquals(0, quiet.save(), "a clean save wrote no file");
        assertEquals(0, quiet.save(), "and still none on a second attempt");
        assertTrue(quiet.loadedShardsForTesting().isEmpty(), "a clean save read no file either");
    }

    /** A shard emptied of its last key leaves no file, so the layout does not accrete husks. */
    @Test
    void anEmptiedShardLeavesNoFile() {
        ShardedSidecar writing = sidecar();
        writing.put("only-key", "model-a");
        writing.save();
        assertEquals(1, shardsOnDisk());

        ShardedSidecar deleting = sidecar();
        deleting.remove("only-key");
        deleting.save();
        assertEquals(0, shardsOnDisk(), "the last key's removal removed the shard");
    }

    /**
     * A store written before sharding still opens, and migrates on its next save.
     *
     * <p>Without this every existing store silently loses its catalog — a model that cannot be
     * re-attached and a reverse-reference index that cannot fix an unloaded referrer. The old file is
     * deleted only after the shards are written, so an interrupted migration re-reads it.
     */
    @Test
    void aPreShardStoreIsReadAndMigratedOnTheNextSave() throws IOException {
        Properties legacy = new Properties();
        legacy.setProperty("p-one", "model-a");
        legacy.setProperty("p-two", "model-b");
        Path legacyFile = tmp.resolve("catalog.properties");
        try (OutputStream out = Files.newOutputStream(legacyFile)) {
            legacy.store(out, "written by a version before sharding");
        }

        ShardedSidecar reading = sidecar();
        assertEquals("model-a", reading.get("p-one"), "the old layout is still readable");
        assertEquals("model-b", reading.get("p-two"));
        assertNull(reading.get("p-three"));
        assertTrue(Files.exists(legacyFile), "not deleted before the shards are safely written");

        reading.save();
        assertFalse(Files.exists(legacyFile), "superseded once the shards are on the store");
        assertEquals(2, shardsOnDisk(), "one shard per key, both keys migrated");

        ShardedSidecar afterwards = sidecar();
        assertEquals("model-a", afterwards.get("p-one"), "and readable from the new layout");
    }

    @Test
    void everyEntryIsStillReachableWhenSomethingAsksForAllOfThem() {
        ShardedSidecar writing = sidecar();
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < 300; i++) {
            String key = "p-" + UUID.randomUUID();
            keys.add(key);
            writing.put(key, "model-" + (i % 3));
        }
        writing.save();

        ShardedSidecar reading = sidecar();
        Map<String, Object> all = reading.entries();
        assertEquals(keys, all.keySet(), "entries() is the whole sidecar and says so in its javadoc");
        assertEquals(ShardedSidecar.SHARD_COUNT, reading.loadedShardsForTesting().size(),
                "and it reads every shard to be that");
    }

    /**
     * The shard of a key is {@code String.hashCode()}, which the Java Language Specification fixes.
     * A persisted layout keyed on an unspecified hash — {@code Object}'s, or a JDK-internal one — would
     * be unreadable by a different JVM or a later release, which for a store on disk is data loss.
     *
     * <p>The expected names below are <b>literals derived from the JLS formula independently of this
     * implementation</b>, not values copied from a run: {@code h = 31·h + c} over the characters gives
     * {@code "p-one"} 104885129, whose low byte is 0x89, and {@code "p-two"} 104890223 → 0x6f. Pinning
     * what the code happens to produce would assert nothing; pinning the specified function is the
     * point, because the day it changes is the day existing stores stop opening.
     */
    @Test
    void theShardOfAKeyIsTheSpecifiedStringHash() {
        assertEquals("catalog-89.properties", sidecar().shardName("p-one"));
        assertEquals("catalog-6f.properties", sidecar().shardName("p-two"));
        assertEquals(0x89, ShardedSidecar.shardOf("p-one"));
        assertTrue(ShardedSidecar.shardOf("p-one") >= 0
                && ShardedSidecar.shardOf("p-one") < ShardedSidecar.SHARD_COUNT);
        assertEquals(0, ShardedSidecar.shardOf(null), "a null key does not blow up the hash");
    }

    /**
     * The limit, pinned so it is read rather than discovered.
     *
     * <p>Sharding bounds how many <em>rows</em> a file holds. It cannot split one row, and the
     * reverse-reference index has a row whose size is the library: the root partition references
     * every fragmented entity, so its entry is one line of every target id. Measured on Sonoteca's
     * 25,312-partition model the index sharded to 7-10 KB a file — and one file of <b>593 KB, which
     * was 87 rows of which one was 586,271 characters</b>. The catalog has no such row and came out
     * uniform at 4.8-6 KB.
     *
     * <p>So the win here is real and partial, and the partial half is worth stating: a save that
     * dirties the root partition still writes that row. What keeps it from being the old behaviour is
     * {@code ReverseReferenceIndex.setPartitionTargets} returning early when a partition's target set
     * has not changed — an edit to a leaf no longer rewrites the root's row, or anything else.
     * Splitting the row would mean numbering its chunks across shards and reading until a gap, which
     * is a real format change for one row in one layout, and not obviously worth it.
     */
    @Test
    void shardingBoundsRowsPerFileAndNotTheSizeOfARow() {
        ShardedSidecar writing = references();
        List<String> huge = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            huge.add("target-" + UUID.randomUUID());
        }
        writing.put("the-root-partition", IdList.of(huge));
        for (int i = 0; i < 50; i++) {
            writing.put("p-" + UUID.randomUUID(), IdList.of(List.of("small")));
        }
        writing.save();

        String oversized = sidecar().shardName("the-root-partition");
        long thatShard = tmp.resolve(oversized).toFile().length();
        assertTrue(thatShard > 100_000, "the whole row is in one shard: " + thatShard);
        long others = 0;
        String[] names = tmp.toFile().list(
                (dir, name) -> name.startsWith("catalog-") && name.endsWith(".properties"));
        for (String name : names == null ? new String[0] : names) {
            if (!name.equals(oversized)) {
                others = Math.max(others, tmp.resolve(name).toFile().length());
            }
        }
        assertTrue(others < 1_000, "every other shard stayed small: " + others);
    }

    private int shardsOnDisk() {
        String[] names = tmp.toFile().list(
                (dir, name) -> name.startsWith("catalog-") && name.endsWith(".properties"));
        return names == null ? 0 : names.length;
    }

    /** Two keys that fall in one shard, so two sessions each writing one of them write the same file. */
    private static String[] keysInOneShard() {
        String first = "p-0";
        for (int i = 1; ; i++) {
            String other = "p-" + i;
            if (ShardedSidecar.shardOf(other) == ShardedSidecar.shardOf(first)) {
                return new String[] {first, other};
            }
        }
    }

    /**
     * A shard is written whole. Two sessions that each read it, and each put a key of their own, used to save it as
     * each held it: the second save dropped the first session's key. Merged on write, both stay.
     */
    @Test
    void twoSessionsWritingOneShardKeepEachOthersEntries() {
        String[] keys = keysInOneShard();
        ShardedSidecar one = sidecar();
        ShardedSidecar two = sidecar();
        assertNull(one.get(keys[0])); // both read the shard, empty, before either writes
        assertNull(two.get(keys[1]));

        one.put(keys[0], "model-a");
        one.save();
        two.put(keys[1], "model-b");
        two.save(); // written over the shard as the store holds it now, session one's key included

        ShardedSidecar reader = sidecar();
        assertEquals("model-a", reader.get(keys[0]), "session one's entry survives session two's save");
        assertEquals("model-b", reader.get(keys[1]));
        assertEquals("model-a", two.get(keys[0]), "and session two sees it after its save");
    }

    @Test
    void aRemoveTakesOutOnlyTheKeyThisSessionRemoved() {
        String[] keys = keysInOneShard();
        ShardedSidecar setup = sidecar();
        setup.put(keys[0], "model-a");
        setup.save();
        ShardedSidecar one = sidecar();
        assertEquals("model-a", one.get(keys[0])); // session one reads the shard
        ShardedSidecar two = sidecar();
        two.put(keys[1], "model-b");
        two.save();

        one.remove(keys[0]);
        one.save();

        ShardedSidecar reader = sidecar();
        assertNull(reader.get(keys[0]), "session one's remove is written");
        assertEquals("model-b", reader.get(keys[1]), "session two's entry, which one never read, stays");
    }

    @Test
    void forOneKeyTheSessionThatSavesLastWins() {
        String[] keys = keysInOneShard();
        ShardedSidecar one = sidecar();
        ShardedSidecar two = sidecar();
        one.put(keys[0], "model-a");
        two.put(keys[0], "model-b");
        one.save();
        two.save();
        assertEquals("model-b", sidecar().get(keys[0]));
    }

    @Test
    void aShardAnotherSessionEmptiedIsNotWrittenBackByOneThatDidNotTouchIt() {
        String[] keys = keysInOneShard();
        ShardedSidecar setup = sidecar();
        setup.put(keys[0], "model-a");
        setup.save();
        ShardedSidecar one = sidecar();
        assertEquals("model-a", one.get(keys[0]));
        ShardedSidecar two = sidecar();
        two.remove(keys[0]);
        two.save(); // the shard is empty now, and its file gone

        one.put(keys[1], "model-b"); // session one still holds keys[0] in its copy, and did not change it
        one.save();
        ShardedSidecar reader = sidecar();
        assertNull(reader.get(keys[0]), "session two's remove stands: session one wrote only its own key");
        assertEquals("model-b", reader.get(keys[1]));
    }
}
