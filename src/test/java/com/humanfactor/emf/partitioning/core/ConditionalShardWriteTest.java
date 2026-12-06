// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage;
import com.humanfactor.emf.partitioning.store.InMemoryS3Api;
import com.humanfactor.emf.partitioning.store.PartitionStore;
import com.humanfactor.emf.partitioning.store.PartitionStoreUriHandler;
import com.humanfactor.emf.partitioning.store.S3PartitionStore;

/**
 * A sidecar shard in a store is written on condition of the token it was read with (ADR 0017, step 1). Merged on
 * write, two sessions saving one shard keep each other's entries ({@link ShardedSidecarTest}); but between a session's
 * read of the shard and its write, another could write it, and the overwrite lost that one's entries. Conditional, the
 * second write conflicts, and its session reads the shard again and merges again.
 *
 * <p>Each test races a second session into that moment: a store that, at the step named, lets another session save
 * the shard first.
 */
class ConditionalShardWriteTest {

    private static final URI DIRECTORY = URI.createURI("s3://bucket/meta");

    private final PartitionStore shared = new S3PartitionStore(new InMemoryS3Api("bucket"));

    /** Another session writes the shard while this one reads it: the read is retried, both entries stay. */
    @Test
    void aShardWrittenWhileItWasReadIsReadAgain() {
        String[] keys = keysInOneShard(3);
        saveAs(shared, keys[0], "model-a"); // the shard exists
        Racing racing = new Racing(shared, Step.READ, 1, () -> saveAs(shared, keys[1], "model-b"));
        ShardedSidecar mine = sidecar(racing);
        mine.put(keys[2], "model-c");

        assertEquals(1, mine.save());
        assertEntries(keys, "model-a", "model-b", "model-c");
        assertEquals(1, racing.conditionalWrites, "the conflict was seen at the read, so one write");
    }

    /** Another session writes the shard between this one's read and its write: the write conflicts, and is retried. */
    @Test
    void aShardWrittenBeforeTheWriteConflictsAndIsMergedAgain() {
        String[] keys = keysInOneShard(3);
        saveAs(shared, keys[0], "model-a");
        Racing racing = new Racing(shared, Step.WRITE, 1, () -> saveAs(shared, keys[1], "model-b"));
        ShardedSidecar mine = sidecar(racing);
        mine.put(keys[2], "model-c");

        assertEquals(1, mine.save());
        assertEntries(keys, "model-a", "model-b", "model-c");
        assertEquals(2, racing.conditionalWrites, "one that conflicted, one that was written");
    }

    /** The shard did not exist when this session read it, and another created it first: still both entries. */
    @Test
    void aShardAnotherSessionCreatedFirstIsMergedInto() {
        String[] keys = keysInOneShard(2);
        Racing racing = new Racing(shared, Step.WRITE, 1, () -> saveAs(shared, keys[0], "model-a"));
        ShardedSidecar mine = sidecar(racing);
        mine.put(keys[1], "model-b");

        assertEquals(1, mine.save());
        ShardedSidecar reader = sidecar(shared);
        assertEquals("model-a", reader.get(keys[0]));
        assertEquals("model-b", reader.get(keys[1]));
    }

    /**
     * A shard other sessions keep writing: after {@value ShardedSidecar#ATTEMPTS} attempts the save fails with a
     * conflict, having written nothing over theirs, and the next save writes this session's entry.
     */
    @Test
    void aShardThatKeepsChangingFailsTheSaveAndIsWrittenByTheNext() {
        String[] keys = keysInOneShard(ShardedSidecar.ATTEMPTS + 2);
        saveAs(shared, keys[0], "model-0");
        int[] next = {1};
        Racing racing = new Racing(shared, Step.WRITE, ShardedSidecar.ATTEMPTS,
                () -> saveAs(shared, keys[next[0]], "model-" + next[0]++));
        ShardedSidecar mine = sidecar(racing);
        String own = keys[keys.length - 1];
        mine.put(own, "mine");

        ConflictException failed = assertThrows(ConflictException.class, mine::save);
        assertTrue(failed.getMessage().contains(ShardedSidecar.ATTEMPTS + " attempts"), failed.getMessage());
        assertNull(sidecar(shared).get(own), "nothing of this session's was written");

        assertEquals(1, mine.save(), "the shard is still to save, and now nobody races it");
        ShardedSidecar reader = sidecar(shared);
        assertEquals("mine", reader.get(own));
        for (int i = 0; i <= ShardedSidecar.ATTEMPTS; i++) {
            assertEquals("model-" + i, reader.get(keys[i]), "every other session's entry stays: " + i);
        }
    }

    /**
     * Through a store every shard write is conditional; on a plain file URI, with no store, it is the overwrite it was
     * ({@link ShardedSidecarTest}).
     */
    @Test
    void throughAStoreEveryShardWriteIsConditional() {
        Racing racing = new Racing(shared, Step.WRITE, 0, () -> { });
        ShardedSidecar mine = sidecar(racing);
        mine.put("p-0", "model-a");
        mine.save();
        assertEquals(1, racing.conditionalWrites);
        assertEquals(0, racing.plainWrites, "through the store, every shard write is conditional");
    }

    private ShardedSidecar sidecar(PartitionStore store) {
        ResourceSet rs = new ResourceSetImpl();
        rs.getURIConverter().getURIHandlers().add(0, new PartitionStoreUriHandler("s3", store));
        return new ShardedSidecar(rs.getURIConverter(), DIRECTORY, "catalog", SidecarPackage.Literals.CATALOG_ENTRY);
    }

    /** Another session, which puts {@code key} and saves. */
    private void saveAs(PartitionStore store, String key, String value) {
        ShardedSidecar other = sidecar(store);
        other.put(key, value);
        other.save();
    }

    private void assertEntries(String[] keys, String... values) {
        ShardedSidecar reader = sidecar(shared);
        for (int i = 0; i < values.length; i++) {
            assertEquals(values[i], reader.get(keys[i]), "entry " + i);
        }
    }

    private static String[] keysInOneShard(int count) {
        List<String> keys = new ArrayList<>(List.of("p-0"));
        for (int i = 1; keys.size() < count; i++) {
            if (ShardedSidecar.shardOf("p-" + i) == ShardedSidecar.shardOf("p-0")) {
                keys.add("p-" + i);
            }
        }
        return keys.toArray(String[]::new);
    }

    private enum Step { READ, WRITE }

    /** The shared store, which at {@code step} runs {@code race} first, the first {@code times} times. */
    private static final class Racing implements PartitionStore {
        private final PartitionStore store;
        private final Step step;
        private final Runnable race;
        private int times;
        int conditionalWrites;
        int plainWrites;

        Racing(PartitionStore store, Step step, int times, Runnable race) {
            this.store = store;
            this.step = step;
            this.times = times;
            this.race = race;
        }

        private void at(Step here) {
            if (here == step && times > 0) {
                times--;
                race.run();
            }
        }

        @Override
        public boolean exists(URI resource) {
            return store.exists(resource);
        }

        @Override
        public InputStream openInput(URI resource) {
            at(Step.READ);
            return store.openInput(resource);
        }

        @Override
        public OutputStream openOutput(URI resource) {
            plainWrites++;
            return store.openOutput(resource);
        }

        @Override
        public OutputStream openConditionalOutput(URI resource, String expectedToken) {
            conditionalWrites++;
            at(Step.WRITE);
            return store.openConditionalOutput(resource, expectedToken);
        }

        @Override
        public void delete(URI resource) {
            store.delete(resource);
        }

        @Override
        public String versionToken(URI resource) {
            return store.versionToken(resource);
        }
    }

    /** The handler's option: a stale token is a conflict, a current one writes, {@code ABSENT} requires absence. */
    @Test
    void theHandlersExpectedTokenIsTheStoresCompareAndSet() throws Exception {
        URI file = DIRECTORY.appendSegment("x");
        PartitionStoreUriHandler handler = new PartitionStoreUriHandler("s3", shared);
        try (OutputStream out = handler.createOutputStream(file,
                Map.of(PartitionStoreUriHandler.OPTION_EXPECTED_TOKEN, PartitionStoreUriHandler.ABSENT))) {
            out.write(1);
        }
        String token = shared.versionToken(file);
        assertThrows(ConflictException.class, () -> handler.createOutputStream(file,
                Map.of(PartitionStoreUriHandler.OPTION_EXPECTED_TOKEN, PartitionStoreUriHandler.ABSENT)).close());
        assertThrows(ConflictException.class, () -> handler.createOutputStream(file,
                Map.of(PartitionStoreUriHandler.OPTION_EXPECTED_TOKEN, "stale")).close());
        try (OutputStream out = handler.createOutputStream(file,
                Map.of(PartitionStoreUriHandler.OPTION_EXPECTED_TOKEN, token))) {
            out.write(2);
        }
        try (OutputStream out = handler.createOutputStream(file, Map.of())) {
            out.write(3); // no option: the plain overwrite it always was
        }
    }
}
