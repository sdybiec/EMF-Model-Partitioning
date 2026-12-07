// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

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
    void theAccessModeThenTheUpdatesChangesAndSessionAreTheLastColumns() {
        MeasurementRow row = MeasurementRow.of(cell(Configuration.EMF_TRANSACTION), 1, 1, "open_first_access_time",
                42, "ns");
        assertEquals(List.of("access_mode", "changes", "session"),
                MeasurementRow.HEADER.subList(MeasurementRow.HEADER.size() - 3, MeasurementRow.HEADER.size()));
        assertEquals(MeasurementRow.HEADER.size(), row.cells().size());
        assertEquals(row, MeasurementRow.parse(row.cells()));
        assertNull(row.changes(), "only update-save fills them");
        assertNull(row.session());

        Configuration update = cell(Configuration.PLAIN).withParam(Configuration.CHANGES_PARAM, "16")
                .withParam(Configuration.SESSION_PARAM, "build_session");
        MeasurementRow changed = MeasurementRow.of(update, 1, 1, "save_time", 42, "ns");
        assertEquals(16, changed.changes());
        assertEquals("build_session", changed.session());
        assertEquals(changed, MeasurementRow.parse(changed.cells()));
    }

    @Test
    void rowsWrittenBeforeTheColumnsParse() {
        List<String> old = new ArrayList<>(MeasurementRow.of(cell(Configuration.PLAIN), 1, 1, "open_first_access_time",
                42, "ns").cells());
        old.remove(old.size() - 1);
        old.remove(old.size() - 1);
        MeasurementRow beforeTheUpdates = MeasurementRow.parse(old);
        assertEquals(Configuration.PLAIN, beforeTheUpdates.accessMode());
        assertNull(beforeTheUpdates.changes());
        old.remove(old.size() - 1);
        assertEquals(Configuration.PLAIN, MeasurementRow.parse(old).accessMode(), "and before access_mode, plain");
    }
}
