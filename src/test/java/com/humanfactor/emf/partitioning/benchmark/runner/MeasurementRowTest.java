// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** {@code measurements.csv}'s rows: the access mode is the last column, and a file written before it parses. */
class MeasurementRowTest {

    private static Configuration cell(String accessMode) {
        return new Configuration("cold-start", Configuration.TESSERA, 466, "branch", null, null, "root", 89,
                Configuration.DYNAMIC, null, null, 0, 1, Map.of()).withAccessMode(accessMode);
    }

    @Test
    void theAccessModeIsTheLastColumn() {
        MeasurementRow row = MeasurementRow.of(cell(Configuration.EMF_TRANSACTION), 1, 1, "open_first_access_time",
                42, "ns");
        assertEquals("access_mode", MeasurementRow.HEADER.get(MeasurementRow.HEADER.size() - 1));
        assertEquals(MeasurementRow.HEADER.size(), row.cells().size());
        assertEquals(row, MeasurementRow.parse(row.cells()));
    }

    @Test
    void aRowWrittenBeforeTheColumnParsesAsPlain() {
        List<String> old = new ArrayList<>(MeasurementRow.of(cell(Configuration.PLAIN), 1, 1, "open_first_access_time",
                42, "ns").cells());
        old.remove(old.size() - 1);
        assertEquals(Configuration.PLAIN, MeasurementRow.parse(old).accessMode());
    }
}
