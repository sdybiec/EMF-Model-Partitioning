// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

/**
 * What a run plans from an experiment's design: each implementation side by side ({@code --implementation}, repeated),
 * and only the cells {@code --only} admits. No fork runs here.
 */
class RunPlanTest {

    private static List<Configuration> plan(String experiment, String... args) {
        String[] all = new String[args.length + 2];
        all[0] = "--profile";
        all[1] = "full";
        System.arraycopy(args, 0, all, 2, args.length);
        ExperimentRunner.Options options = ExperimentRunner.Options.parse(all);
        return ExperimentRunner.planned(Scenarios.byName(experiment).configurations(Profile.FULL), true, options, 1);
    }

    @Test
    void bothImplementationsRunSideBySidePaired() {
        List<Configuration> one = plan("cold-start");
        List<Configuration> both = plan("cold-start", "--implementation", "dynamic", "--implementation", "generated");
        assertTrue(one.stream().allMatch(c -> c.implementation().equals(Configuration.DYNAMIC)), "dynamic by default");
        assertEquals(2 * one.size(), both.size());
        Map<String, Long> byImplementation = both.stream()
                .collect(Collectors.groupingBy(Configuration::implementation, Collectors.counting()));
        assertEquals(Map.of("dynamic", (long) one.size(), "generated", (long) one.size()), byImplementation);
        // Each generated configuration is a dynamic one with its implementation changed, and nothing else.
        Set<Configuration> dynamic = Set.copyOf(both.stream().filter(c -> c.implementation().equals("dynamic")).toList());
        assertTrue(both.stream().filter(c -> c.implementation().equals("generated"))
                .allMatch(c -> dynamic.contains(c.withImplementation("dynamic"))), "paired cell for cell");
        assertEquals(one.size(), plan("cold-start", "--implementation", "generated").size());
    }

    @Test
    void onlyAdmitsTheCellsNamed() {
        List<Configuration> all = plan("read-mix");
        List<Configuration> h1 = plan("read-mix", "--only", "hub=sharded", "--only", "w=8");
        assertFalse(h1.isEmpty());
        assertTrue(h1.size() < all.size());
        assertTrue(h1.stream().allMatch(c -> c.hubPolicy().equals("sharded") && c.workingSet() == 8), h1.toString());
        assertEquals(all.stream().filter(c -> c.hubPolicy().equals("sharded") && c.workingSet() == 8).count(),
                h1.size(), "and every one of them");
        assertTrue(h1.stream().anyMatch(c -> c.mode().equals(Configuration.MONOLITH)
                && c.heapSeries().equals(Configuration.HEAP_LARGE)), "the monolith's large heap too");

        List<Configuration> modes = plan("read-mix", "--only", "mode=tessera,hand-split");
        assertEquals(Set.of(Configuration.TESSERA, Configuration.HAND_SPLIT),
                modes.stream().map(Configuration::mode).collect(Collectors.toSet()));
        List<Configuration> equal = plan("read-mix", "--only", "heap=equal");
        assertTrue(equal.stream().allMatch(c -> c.heapSeries().equals(Configuration.HEAP_EQUAL)));
    }

    @Test
    void onlyComparesNumbersByBound() {
        List<Configuration> big = plan("cold-start", "--only", "size>=900000");
        List<Configuration> small = plan("cold-start", "--only", "size<=900000");
        assertFalse(big.isEmpty());
        assertTrue(big.stream().allMatch(c -> c.modelSizeObjects() >= 900_000));
        assertTrue(small.stream().allMatch(c -> c.modelSizeObjects() <= 900_000));
        assertEquals(plan("cold-start").size(), big.size() + small.size());
    }

    @Test
    void aFilterThatCannotHoldIsRefusedByName() {
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
                () -> plan("cold-start", "--only", "colour=blue"));
        assertTrue(unknown.getMessage().contains("no configuration field colour"), unknown.getMessage());
        assertTrue(unknown.getMessage().contains("hub"), "and lists the fields: " + unknown.getMessage());
        assertThrows(IllegalArgumentException.class, () -> ExperimentRunner.Filter.parse("hub"));
        assertThrows(IllegalArgumentException.class, () -> ExperimentRunner.Filter.parse("size>=big"));
        assertThrows(IllegalArgumentException.class, () -> ExperimentRunner.Filter.parse("size>=1,2"));
        assertThrows(IllegalArgumentException.class,
                () -> ExperimentRunner.Options.parse(new String[] {"--profile", "full", "--implementation", "both"}));
    }

    /** A filter that admits nothing would make an empty run: refused before anything is written. */
    @Test
    void aRunTheFiltersLeaveEmptyIsRefusedBeforeWriting(@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp) {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> ExperimentRunner.run(
                ExperimentRunner.Options.parse(new String[] {"--profile", "smoke", "--experiment", "cold-start",
                        "--only", "size>=1000000000", "--out", temp.resolve("raw").toString(),
                        "--work", temp.resolve("work").toString()})));
        assertTrue(refused.getMessage().contains("admits none of cold-start"), refused.getMessage());
        assertFalse(java.nio.file.Files.exists(temp.resolve("raw")), "nothing written");
    }
}
