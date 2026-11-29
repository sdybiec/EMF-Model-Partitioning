// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.ToLongFunction;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Unit tests for the byte-budget size estimators (spec §7.3, {@link EvictionEstimators}). They read a
 * partition's persisted file size and scale it to an estimated resident-heap size — the values a
 * byte-budget eviction manager compares against its budget, so getting them wrong makes a byte-budget
 * silently overshoot or over-evict.
 */
class EvictionEstimatorsTest {

    @Test
    void fileBytesReturnsThePersistedFileLength(@TempDir Path tmp) throws IOException {
        Path file = tmp.resolve("p-1.xmi");
        Files.write(file, new byte[123]);

        assertEquals(123L, EvictionEstimators.fileBytes().applyAsLong(partitionAt(URI.createFileURI(file.toString()))),
                "on-disk size is the file length");
    }

    @Test
    void fileBytesIsZeroForANotYetPersistedPartition(@TempDir Path tmp) {
        Path missing = tmp.resolve("never-written.xmi");
        assertEquals(0L, EvictionEstimators.fileBytes().applyAsLong(partitionAt(URI.createFileURI(missing.toString()))),
                "a partition with no file on disk contributes zero bytes");
    }

    @Test
    void fileBytesIsZeroForANonFileUri() {
        assertEquals(0L, EvictionEstimators.fileBytes().applyAsLong(partitionAt(URI.createURI("mem://in-memory.xmi"))),
                "a non-file (e.g. in-memory) URI has no on-disk size");
    }

    @Test
    void heapBytesScalesFileSizeByTheDefaultExpansionFactor(@TempDir Path tmp) throws IOException {
        Path file = tmp.resolve("p-2.xmi");
        Files.write(file, new byte[100]);
        Partition p = partitionAt(URI.createFileURI(file.toString()));

        long expected = (long) (100 * EvictionEstimators.DEFAULT_EXPANSION_FACTOR);
        assertEquals(expected, EvictionEstimators.heapBytes().applyAsLong(p),
                "resident heap ≈ on-disk bytes × default expansion factor");
    }

    @Test
    void heapBytesUsesTheSuppliedExpansionFactor(@TempDir Path tmp) throws IOException {
        Path file = tmp.resolve("p-3.xmi");
        Files.write(file, new byte[100]);
        Partition p = partitionAt(URI.createFileURI(file.toString()));

        assertEquals(250L, EvictionEstimators.heapBytes(2.5).applyAsLong(p),
                "the multiplier is applied to the on-disk size");
        // A distinct factor proves it is multiplication, not division or a fixed value.
        assertEquals(300L, EvictionEstimators.heapBytes(3.0).applyAsLong(p));
    }

    @Test
    void heapBytesRejectsANonPositiveExpansionFactor() {
        assertThrows(IllegalArgumentException.class, () -> EvictionEstimators.heapBytes(0.0),
                "a zero factor is invalid — it would make every partition cost nothing");
        assertThrows(IllegalArgumentException.class, () -> EvictionEstimators.heapBytes(-1.0),
                "a negative factor is invalid");
    }

    // --- a minimal Partition backed only by a resource with a chosen URI --------------------------

    private static Partition partitionAt(URI uri) {
        Resource resource = new ResourceImpl(uri);
        return new StubPartition(resource);
    }

    private record StubPartition(Resource resource) implements Partition {
        @Override
        public String id() {
            return "stub";
        }

        @Override
        public String modelId() {
            return "stub";
        }

        @Override
        public EObject root() {
            return null;
        }

        @Override
        public boolean isLoaded() {
            return false;
        }

        @Override
        public boolean isDirty() {
            return false;
        }

        @Override
        public long version() {
            return 0L;
        }
    }
}
