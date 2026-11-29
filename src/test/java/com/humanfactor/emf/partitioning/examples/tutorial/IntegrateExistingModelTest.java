// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.examples.tutorial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Doc-test for the "Integrating an existing model" section of the configuration guide. Verifies the
 * three integration paths on {@link IntegrateExistingModel}: loading an on-disk model preserves ids,
 * adopting an in-memory model keeps cross-partition references, and re-attaching stays lazy.
 */
class IntegrateExistingModelTest {

    @TempDir
    Path tmp;

    @Test
    void loadingAnOnDiskModelPartitionsAndPreservesIds() {
        IntegrateExistingModel.FromFile r = IntegrateExistingModel.byLoadingFromFile(tmp);
        assertEquals(5, r.partitions(), "root + 4 branch partitions");
        assertTrue(r.idsPreserved(), "each branch partition keeps the source model's xmi:id");
    }

    @Test
    void adoptingAnInMemoryModelPartitionsAndKeepsCrossReferences() {
        IntegrateExistingModel.Adopted r = IntegrateExistingModel.byAdoptingInMemoryModel(tmp);
        assertEquals(5, r.partitions(), "root + 4 branch partitions");
        assertEquals("Author B0", r.crossPartitionAuthor(),
                "the cross-partition author reference resolved after adoption");
    }

    @Test
    void reattachingAnAlreadyPartitionedModelStaysLazy() {
        IntegrateExistingModel.Reopened r = IntegrateExistingModel.byReattaching(tmp);
        assertEquals(1, r.residentAfterAttach(), "attach loads only the root");
        assertEquals("Author B0", r.crossPartitionAuthor(),
                "navigating the re-attached model resolves across partitions");
    }
}
