// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.demo;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TesseraDemoSmokeTest {

    @TempDir
    Path tmp;

    @Test
    void demoRunsEndToEndAndProducesPartitions() {
        assertDoesNotThrow(() -> TesseraDemo.run(tmp));

        File partitions = new File(tmp.toFile(), "partitions");
        File[] files = partitions.listFiles((dir, name) -> name.endsWith(".xmi"));
        assertTrue(files != null && files.length > 1, "demo partitioned into multiple files");
    }
}
