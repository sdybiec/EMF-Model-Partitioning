// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * The access mode of the performance scenarios (spec §12.4): a column of every configuration and result row, each
 * scenario's cells in each mode the run measures, and a full run that refuses to leave EMF Transaction out unless
 * told to.
 */
class AccessModeTest {

    /** The scenarios of workstreams 1–4. */
    private static final List<Scenario> PERFORMANCE = List.of(new ColdStartScenario(), new ColdRandomReadScenario(),
            new PartitionSizeSweepScenario(), new EvictionBudgetScenario(), new ReadMixScenario(),
            new UpdateSaveScenario(), new HeapBreakdownScenario());

    private static Configuration cell() {
        return ScenarioSupport.configuration("cold-start", Configuration.TESSERA, ScenarioSupport.BRANCH,
                ScenarioSupport.model(HubPolicy.ROOT, 500), null, null, Map.of());
    }

    @Test
    void aConfigurationCarriesItsAccessModeThroughItsEncoding() {
        Configuration plain = cell();
        Configuration transactional = plain.withAccessMode(Configuration.EMF_TRANSACTION);
        assertEquals(Configuration.PLAIN, plain.accessMode(), "plain unless told otherwise");
        assertEquals(transactional, Configuration.decode(transactional.encode()));
        assertTrue(transactional.label().endsWith("/" + Configuration.EMF_TRANSACTION), transactional.label());
        assertEquals(plain.label(), plain.label().replace("/" + Configuration.EMF_TRANSACTION, ""));
        assertNotEquals(plain.encode(), transactional.encode());
        assertEquals(plain.cacheKey(), transactional.cacheKey(), "both access modes measure one prepared model");
        assertThrows(IllegalArgumentException.class, () -> plain.withAccessMode("emf"));
    }

    @Test
    void anEncodingFromBeforeTheColumnDecodesAsPlain() {
        String encoded = cell().encode();
        String old = encoded.replace("&access_mode=" + Configuration.PLAIN, "");
        assertNotEquals(encoded, old);
        assertEquals(cell(), Configuration.decode(old));
    }

    @Test
    void everyPerformanceCellRunsInEachAccessModeOfTheRun() {
        List<String> modes = WorkloadAccess.modes(Profile.SMOKE);
        for (Scenario scenario : PERFORMANCE) {
            List<Configuration> configs = scenario.configurations(Profile.SMOKE);
            Map<Configuration, Set<String>> byCell = configs.stream().collect(Collectors.groupingBy(
                    config -> config.withAccessMode(Configuration.PLAIN),
                    Collectors.mapping(Configuration::accessMode, Collectors.toSet())));
            byCell.forEach((config, measured) -> {
                // Plain access only: the sweep's persist phase, and update-save's k above 1 and build session, which
                // vary what the save does, not how the application reaches the model.
                boolean plainOnly = "persist".equals(config.params().get("phase"))
                        || (config.changes() != null && config.changes() > 1)
                        || "build_session".equals(config.session());
                assertEquals(plainOnly ? Set.of(Configuration.PLAIN) : Set.copyOf(modes), measured,
                        scenario.name() + ": " + config.label());
            });
            assertEquals(configs.size(), byCell.values().stream().mapToInt(Set::size).sum(), scenario.name());
        }
    }

    @Test
    void aFullRunMeasuresBothAndOtherRunsWhatIsThere() {
        assumeTrue(System.getenv(WorkloadAccess.ACCESS_ENV) == null, "unless told to leave one out");
        assertEquals(Configuration.ACCESS_MODES, WorkloadAccess.modes(Profile.FULL), "whatever is on the class path");
        assertEquals(WorkloadAccess.transactionAvailable() ? Configuration.ACCESS_MODES : List.of(Configuration.PLAIN),
                WorkloadAccess.modes(Profile.SMOKE));
    }

    @Test
    void underEmfTransactionEveryRunMeasuresBoth() {
        assumeTrue(WorkloadAccess.transactionAvailable(), "needs -Pemf-transaction");
        assumeTrue(System.getenv(WorkloadAccess.ACCESS_ENV) == null, "unless told to leave it out");
        for (Profile profile : Profile.values()) {
            assertEquals(Configuration.ACCESS_MODES, WorkloadAccess.modes(profile), profile.label());
        }
    }
}
