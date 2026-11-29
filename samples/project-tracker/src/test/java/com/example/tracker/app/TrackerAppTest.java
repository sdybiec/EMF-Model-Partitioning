// SPDX-License-Identifier: EPL-2.0

package com.example.tracker.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the standalone sample end to end — proving a consumer can depend on Tessera as an
 * artifact and get partitioning, cold lazy loading, transparent cross-partition navigation, and
 * incremental persistence from ordinary EMF code.
 */
class TrackerAppTest {

    @Test
    void partitionsQueriesColdAndGrows(@TempDir Path tmp) {
        TrackerApp.Result result = TrackerApp.run(tmp);

        assertEquals(5, result.partitionFiles(), "root + one partition per project (4 projects)");
        assertEquals("P0-T0", result.crossPartitionDependencyTitle(),
                "a cross-project dependency resolved to the live task in another partition");
        assertTrue(result.residentAfterColdNavigation() < result.partitionFiles(),
                "cold navigation loaded only the touched partitions, not the whole model: "
                        + result.residentAfterColdNavigation() + " of " + result.partitionFiles());
        assertEquals(6, result.partitionsAfterEdit(), "adding a project materialized a new partition");
    }
}
