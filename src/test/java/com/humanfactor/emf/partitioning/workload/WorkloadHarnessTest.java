// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.workload.WorkloadDriver.OpType;

/**
 * The end-to-end harness generates, partitions, drives a concurrent workload, and verifies —
 * on both the local filesystem (single host) and an S3 store (multi-host). It stays reliable
 * (no lost/dangling references) and every operation type actually runs.
 */
class WorkloadHarnessTest {

    @Test
    void localSingleHostRunStaysConsistent(@TempDir Path tmp) {
        WorkloadHarness.Result result = WorkloadHarness.runLocal(tmp, 5, 4, 300, 1);

        assertTrue(result.data().totalObjects() > 400, "a non-trivial model was generated");
        assertEquals(6, result.partitions(), "root + 5 branch partitions");
        assertTrue(result.workload().totalOps() >= 4 * 300, "all operations ran");
        assertTrue(result.verification().ok(),
                "no dangling references after a concurrent workload: " + result.verification().issues());
        assertEquals(0, result.workload().errors(), "no operation errored");
        for (OpType op : OpType.values()) {
            assertTrue(result.workload().byOp().get(op).count() > 0, op + " was exercised");
        }
    }

    @Test
    void multiHostRunOverS3StaysConsistent() {
        WorkloadHarness.Result result = WorkloadHarness.runOverS3(4, 6, 200, 2, 3);

        assertTrue(result.workload().totalOps() >= 6 * 200, "all operations ran across hosts");
        assertTrue(result.storeRequests() > 0, "the workload actually hit the object store");
        assertTrue(result.verification().ok(),
                "consistent across 3 hosts sharing one store: " + result.verification().issues());
        // Cross-host write conflicts may occur but must not corrupt: verification above is the guarantee.
        assertEquals(0, result.workload().errors(), "no operation errored (conflicts are retried, not errors)");
    }
}
