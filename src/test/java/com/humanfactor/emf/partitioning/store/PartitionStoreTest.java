// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;

class PartitionStoreTest {

    @TempDir
    Path tmp;

    private final LocalFileSystemStore store = new LocalFileSystemStore();

    @Test
    void conditionalWriteEnforcesCompareAndSet() throws Exception {
        URI uri = URI.createFileURI(tmp.resolve("partition.xmi").toString());
        assertFalse(store.exists(uri));

        // create-only: expectedToken == null requires absence
        write(uri, null, "v1");
        assertTrue(store.exists(uri));
        String token1 = store.versionToken(uri);

        // a stale writer (still expecting absence) is rejected
        assertThrows(ConflictException.class, () -> store.openConditionalOutput(uri, null));

        // update with the correct token succeeds and changes the token
        write(uri, token1, "v2");
        String token2 = store.versionToken(uri);
        assertNotEquals(token1, token2, "content hash token changed after write (§13.2)");

        assertArrayEquals("v2".getBytes(StandardCharsets.UTF_8), store.openInput(uri).readAllBytes());
    }

    @Test
    void writeIsAtomicOnClose() throws Exception {
        URI uri = URI.createFileURI(tmp.resolve("atomic.xmi").toString());
        OutputStream out = store.openConditionalOutput(uri, null);
        out.write("partial".getBytes(StandardCharsets.UTF_8));
        // Not yet closed -> target must not exist (writes go to a temp file).
        assertFalse(store.exists(uri), "target appears only after close (atomic rename)");
        out.close();
        assertTrue(store.exists(uri));
    }

    private void write(URI uri, String expectedToken, String content) throws Exception {
        try (OutputStream out = store.openConditionalOutput(uri, expectedToken)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    void listsTheFilesDirectlyInADirectoryWithoutWritesInProgress() throws Exception {
        URI dir = URI.createFileURI(tmp.toString());
        write(dir.appendSegment("b.xmi"), null, "b");
        write(dir.appendSegment("a.xmi"), null, "a");
        java.nio.file.Files.createDirectories(tmp.resolve("sub"));
        write(URI.createFileURI(tmp.resolve("sub").resolve("c.xmi").toString()), null, "c");
        OutputStream unfinished = store.openOutput(dir.appendSegment("d.xmi")); // its temp file only, so far

        assertEquals(java.util.List.of(dir.appendSegment("a.xmi"), dir.appendSegment("b.xmi")), store.list(dir));
        unfinished.close();
        assertEquals(3, store.list(dir).size());
        assertEquals(java.util.List.of(), store.list(dir.appendSegment("absent")));
    }
}
