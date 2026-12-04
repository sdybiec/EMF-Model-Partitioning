// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.benchmark.WorkloadAccess;

/** The runner refuses, before writing anything, a run that measures EMF Transaction without it on the class path. */
class AccessModeRefusalTest {

    private static Configuration cell(String accessMode) {
        return new Configuration("cold-start", Configuration.TESSERA, 466, "branch", null, null, "root", 89,
                Configuration.DYNAMIC, null, null, 0, 1, Map.of()).withAccessMode(accessMode);
    }

    @Test
    void aRunWithEmfTransactionCellsNeedsItOnTheClassPath() {
        assertDoesNotThrow(() -> ExperimentRunner.requireAccessModes(List.of(cell(Configuration.PLAIN))));
        assumeFalse(WorkloadAccess.transactionAvailable(), "with -Pemf-transaction every run may measure both");
        IllegalStateException refusal = assertThrows(IllegalStateException.class, () -> ExperimentRunner
                .requireAccessModes(List.of(cell(Configuration.PLAIN), cell(Configuration.EMF_TRANSACTION))));
        assertTrue(refusal.getMessage().contains("-Pexperiments,emf-transaction")
                && refusal.getMessage().contains(WorkloadAccess.ACCESS_ENV + "=PLAIN"), refusal.getMessage());
    }
}
