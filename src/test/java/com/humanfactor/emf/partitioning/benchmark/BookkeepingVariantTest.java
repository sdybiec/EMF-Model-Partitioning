// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner.Options;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;

/**
 * How Tessera keeps its bookkeeping (ADR 0015), as a dimension of the performance scenarios' Tessera cells: the
 * runner's {@code --bookkeeping} runs each cell under the maps, the EMF model, or both side by side, and
 * {@code --mode} narrows a run to some modes.
 */
class BookkeepingVariantTest {

    private static Configuration cell(String mode) {
        return ScenarioSupport.configuration("cold-start", mode, mode.equals(Configuration.MONOLITH)
                        ? ScenarioSupport.NONE : ScenarioSupport.BRANCH, ScenarioSupport.model(HubPolicy.ROOT, 500),
                null, null, Map.of());
    }

    private static Options options(String... args) {
        return Options.parse(java.util.stream.Stream.concat(java.util.stream.Stream.of("--profile", "smoke"),
                java.util.stream.Stream.of(args)).toArray(String[]::new));
    }

    @Test
    void anEmfBookkeepingCellIsAVariantOfItsMapCellAndSharesItsPreparedModel() {
        Configuration map = cell(Configuration.TESSERA);
        Configuration emf = map.withParam(Configuration.VARIANT_PARAM, Configuration.EMF_BOOKKEEPING);
        assertFalse(map.emfBookkeeping(), "the maps, as before: no variant");
        assertTrue(emf.emfBookkeeping());
        assertEquals(emf, Configuration.decode(emf.encode()));
        assertNotEquals(map.label(), emf.label());
        assertEquals(map.cacheKey(), emf.cacheKey(), "both bookkeepings measure one prepared model");
    }

    @Test
    void byDefaultEachCellRunsOnceAsDesigned() {
        List<Configuration> designed = List.of(cell(Configuration.MONOLITH), cell(Configuration.TESSERA),
                cell(Configuration.HAND_SPLIT));
        assertEquals(designed, ExperimentRunner.inBookkeepings(designed, true, options()));
    }

    @Test
    void bothBookkeepingsRunEachTesseraCellTwiceAndNothingElse() {
        Configuration tessera = cell(Configuration.TESSERA);
        List<Configuration> designed = List.of(cell(Configuration.MONOLITH), tessera, cell(Configuration.HAND_SPLIT));
        List<Configuration> planned = ExperimentRunner.inBookkeepings(designed, true,
                options("--bookkeeping", "map", "--bookkeeping", "emf"));
        assertEquals(List.of(cell(Configuration.MONOLITH), tessera,
                tessera.withParam(Configuration.VARIANT_PARAM, Configuration.EMF_BOOKKEEPING),
                cell(Configuration.HAND_SPLIT)), planned);
    }

    @Test
    void modeNarrowsTheRun() {
        List<Configuration> designed = List.of(cell(Configuration.MONOLITH), cell(Configuration.TESSERA),
                cell(Configuration.HAND_SPLIT));
        assertEquals(List.of(cell(Configuration.TESSERA).withParam(Configuration.VARIANT_PARAM,
                        Configuration.EMF_BOOKKEEPING)),
                ExperimentRunner.inBookkeepings(designed, true, options("--mode", "tessera", "--bookkeeping", "emf")));
    }

    @Test
    void aCellWithAVariantOfItsOwnOrAMicrobenchmarkRunsOnce() {
        Configuration variant = cell(Configuration.TESSERA).withParam(Configuration.VARIANT_PARAM, "SHARDED");
        Options both = options("--bookkeeping", "map", "--bookkeeping", "emf");
        assertEquals(List.of(variant), ExperimentRunner.inBookkeepings(List.of(variant), true, both));
        Configuration micro = cell(Configuration.TESSERA);
        assertEquals(List.of(micro), ExperimentRunner.inBookkeepings(List.of(micro), false, both));
    }

    /** A sidecar format is a variant too, after the bookkeeping's, and its prepared store is its own (ADR 0017). */
    @Test
    void eachSidecarFormatIsAVariantWithAPreparedStoreOfItsOwn() {
        Configuration tessera = cell(Configuration.TESSERA);
        List<Configuration> planned = ExperimentRunner.inBookkeepings(List.of(tessera), true, options(
                "--bookkeeping", "map", "--bookkeeping", "emf", "--sidecars", "properties", "--sidecars", "xmi"));
        assertEquals(List.of(tessera,
                tessera.withParam(Configuration.VARIANT_PARAM, "xmi_sidecars"),
                tessera.withParam(Configuration.VARIANT_PARAM, Configuration.EMF_BOOKKEEPING),
                tessera.withParam(Configuration.VARIANT_PARAM, "emf_bookkeeping+xmi_sidecars")), planned);
        Configuration both = planned.get(3);
        assertTrue(both.emfBookkeeping());
        assertEquals("xmi", both.sidecars());
        assertEquals("properties", tessera.sidecars());
        assertEquals(List.of("emf_bookkeeping", "xmi_sidecars"), both.variantTokens());
        assertEquals(both, Configuration.decode(both.encode()));
        assertEquals(planned.get(1).cacheKey(), both.cacheKey(), "the bookkeepings share the XMI store");
        assertNotEquals(tessera.cacheKey(), planned.get(1).cacheKey(), "the formats do not share a store");
    }

    @Test
    void anUnknownSidecarFormatIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> options("--sidecars", "json"));
    }

    @Test
    void anUnknownModeOrBookkeepingIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> options("--mode", "tesera"));
        assertThrows(IllegalArgumentException.class, () -> options("--bookkeeping", "ecore"));
        assertEquals(Profile.SMOKE, options().profile());
    }
}
