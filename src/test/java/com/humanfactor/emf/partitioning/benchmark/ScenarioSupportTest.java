// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;

/** The scenarios' model plumbing, in process: configurations, persisting, opening cold, branch layout. */
class ScenarioSupportTest {

    /**
     * Every mode, hub policy and implementation persists and reopens the same model, and the computed
     * layout finds every real branch among the root's {@code branches}, which under {@code SHARDED} also
     * hold the writer regions. 40 branches make three regions (before branches 0, 16 and 32).
     */
    @ParameterizedTest
    @CsvSource({
        "monolith, none, ROOT, dynamic",
        "monolith, none, SHARDED, generated",
        "tessera, branch, ROOT, generated",
        "tessera, branch, SHARDED, dynamic",
        "tessera, book, SHARDED, generated",
    })
    void persistedModelsReopenWithEveryBranchWhereTheLayoutSays(String mode, String granularity, HubPolicy hub,
                                                                String implementation, @TempDir Path dir)
            throws Exception {
        ExtendedLibraryGenerator.Config model = ExtendedLibraryGenerator.Config.defaults(0, 40)
                .withHubPolicy(hub, ScenarioSupport.REGION_SIZE);
        Configuration config = ScenarioSupport.configuration("test", mode, granularity, model, null, null, Map.of())
                .withParam(ExperimentRunner.DATA_SEED_PARAM, "5").withImplementation(implementation);

        ScenarioSupport.persist(config, dir); // also checks the generated object count against the column
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, dir);
        EObject root = cold.open();
        List<EObject> children = cold.mm().many(root, cold.mm().branches);
        assertEquals(40 + (hub == HubPolicy.SHARDED ? 3 : 0), children.size());
        assertEquals(implementation.equals("generated"),
                root.getClass().getName().contains(".examples.extlib."), root.getClass().getName());
        for (int b = 0; b < 40; b++) {
            assertEquals("Branch " + b, cold.branch(root, b).eGet(cold.mm().libraryName));
        }
        assertTrue(ScenarioSupport.firstAccess(cold, root) > 0);
        long expectedFiles = mode.equals("monolith") ? 1
                : 1 + children.size() + (granularity.equals("book") ? 40 * 40 : 0);
        assertEquals(expectedFiles, ScenarioSupport.xmiFiles(dir));
    }

    @Test
    void configurationColumnsDescribeTheModel() {
        ExtendedLibraryGenerator.Config model = ScenarioSupport.model(HubPolicy.SHARDED, 10_000, 100);
        Configuration branch = ScenarioSupport.configuration("t", Configuration.TESSERA, ScenarioSupport.BRANCH,
                model, 4, Configuration.PARTITIONS, Map.of());
        assertEquals("sharded", branch.hubPolicy());
        assertEquals(100, branch.objectsPerPartition());
        assertEquals("dynamic", branch.implementation());
        assertEquals(model.expectedObjects(), branch.modelSizeObjects());
        assertEquals(1, ScenarioSupport.configuration("t", Configuration.TESSERA, ScenarioSupport.BOOK, model, 4,
                Configuration.PARTITIONS, Map.of()).objectsPerPartition());
        assertNull(ScenarioSupport.configuration("t", Configuration.MONOLITH, ScenarioSupport.NONE, model, null,
                null, Map.of()).objectsPerPartition());
        assertThrows(IllegalArgumentException.class, () -> ScenarioSupport.configuration("t",
                Configuration.MONOLITH, ScenarioSupport.BRANCH, model, null, null, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> ScenarioSupport.configuration("t",
                Configuration.TESSERA, ScenarioSupport.BRANCH, model, 4, null, Map.of()), "a budget needs a unit");
        assertThrows(IllegalArgumentException.class, () -> ScenarioSupport.configuration("t",
                Configuration.TESSERA, ScenarioSupport.BRANCH, model, null, Configuration.BYTES, Map.of()));

        // The generator configuration round-trips through the columns and parameters.
        Configuration seeded = branch.withParam(ExperimentRunner.DATA_SEED_PARAM, "9");
        ExtendedLibraryGenerator.Config back = ScenarioSupport.generatorConfig(seeded);
        assertEquals(List.of(9L, model.branches(), 100, HubPolicy.SHARDED, ScenarioSupport.REGION_SIZE),
                List.of(back.seed(), back.branches(), back.objectsPerBranch(), back.hubPolicy(), back.regionSize()));
        assertEquals(model.expectedObjects(), back.expectedObjects());
        assertEquals(seeded, Configuration.decode(seeded.encode()));
    }

    /** The full sweep keeps the plan's cap: no level above 10⁵ partitions, so no per-book level at 10⁶. */
    @Test
    void fullPartitionSizeSweepRespectsTheCap() {
        List<Configuration> all = new PartitionSizeSweepScenario().configurations(Profile.FULL);
        List<Configuration> full = all.stream().filter(c -> c.accessMode().equals(Configuration.PLAIN)).toList();
        // A full run measures each read cell under EMF Transaction too; the persist phase is plain only.
        assertEquals(full.stream().filter(c -> c.param("phase").equals("read")).count(), all.size() - full.size());
        for (Configuration config : all) {
            if (config.objectsPerPartition() != null) {
                assertTrue(config.modelSizeObjects() / config.objectsPerPartition() <= 1.1 * PartitionSizeSweepScenario.PARTITION_CAP,
                        config.label());
            }
        }
        assertFalse(full.stream().anyMatch(c -> c.granularity().equals("book") && c.modelSizeObjects() > 200_000));
        assertTrue(full.stream().anyMatch(c -> c.granularity().equals("book") && c.modelSizeObjects() < 200_000));
        for (int s : new int[] {10, 89, 1_000}) {
            // 3 sizes × 2 phases × 2 hub policies × 2 split modes, plus low and high locality at 10⁵ under
            // SHARDED: 2 localities × 2 phases × 2 split modes
            assertEquals(24 + 8, full.stream().filter(c -> Integer.valueOf(s).equals(c.objectsPerPartition())).count(), "s=" + s);
        }
        // H3: one byte budget for every Tessera level's read phase, none for the monolith or the persist phase.
        for (Configuration config : all) {
            boolean budgeted = !config.mode().equals("monolith") && config.param("phase").equals("read");
            assertEquals(budgeted ? Integer.valueOf(512 * 1024) : null, config.evictionBudget(), config.label());
            assertEquals(budgeted ? "bytes" : null, config.evictionBudgetUnit(), config.label());
        }
    }

    /**
     * A byte budget bounds the on-disk bytes of the resident partitions other than the root, which
     * stays resident and counts nothing. With 100-object branches (about 11.5 KB each) and a 30,000-byte
     * budget, at most two branch partitions (and under {@code SHARDED} a small writer region a read's
     * reference reached) stay resident after 50 reads over 40 branches.
     */
    @ParameterizedTest
    @CsvSource({"ROOT", "SHARDED"})
    void aByteBudgetBoundsTheResidentBytesOfAllButTheRoot(HubPolicy hub, @TempDir Path dir) throws Exception {
        ExtendedLibraryGenerator.Config model = ExtendedLibraryGenerator.Config.defaults(0, 40)
                .withHubPolicy(hub, ScenarioSupport.REGION_SIZE).withObjectsPerBranch(100);
        Configuration config = ScenarioSupport.configuration("test", Configuration.TESSERA, ScenarioSupport.BRANCH,
                model, 30_000, Configuration.BYTES, Map.of()).withParam(ExperimentRunner.DATA_SEED_PARAM, "5");
        ScenarioSupport.persist(config, dir);

        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, dir);
        EObject root = cold.open();
        ScenarioSupport.hotReads(cold, root, 50, 64, Configuration.UNIFORM, 3, new long[50]);
        long residentBytes = cold.residentBytes();
        assertTrue(residentBytes > 0 && residentBytes <= 30_000, "resident bytes " + residentBytes);
        long resident = cold.loadedResources();
        assertTrue(resident >= 2 && resident <= 4, "the root plus one or two branches, and a region: " + resident);
        assertTrue(cold.resourceSet().getResource(cold.first(), false).isLoaded(), "the root stays resident");
    }
}
