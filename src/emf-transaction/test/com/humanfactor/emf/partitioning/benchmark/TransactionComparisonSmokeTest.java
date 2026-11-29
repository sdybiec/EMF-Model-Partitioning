// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Exercises the plain-vs-transaction comparison harness on a small model so it
 * stays runnable in CI (under the {@code emf-transaction} profile).
 */
class TransactionComparisonSmokeTest {

    @TempDir
    Path tmp;

    @Test
    void bothStrategiesRunTheSameWorkload() throws IOException {
        Path plainDir = Files.createDirectories(tmp.resolve("plain"));
        Path txDir = Files.createDirectories(tmp.resolve("tx"));

        TransactionComparisonHarness.Result plain =
                TransactionComparisonHarness.runPlain(plainDir, 4, 2, 3, 3);
        TransactionComparisonHarness.Result tx =
                TransactionComparisonHarness.runTransaction(txDir, 4, 2, 3, 3);

        assertEquals(plain.objects(), tx.objects(), "same model in both modes");
        assertTrue(plain.migrateMillis() >= 0 && tx.migrateMillis() >= 0, "migration timed");
        assertTrue(plain.editSaveMillis() >= 0 && tx.editSaveMillis() >= 0, "edit+save timed");
    }
}
