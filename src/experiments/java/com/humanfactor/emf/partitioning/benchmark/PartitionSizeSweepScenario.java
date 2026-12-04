// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.MemoryProbe;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * The granularity (partition-size) sweep for H3 (docs/research/experiment-plan.md, "Partition-size
 * sweep"): the same kind of model persisted and read with partitions of different sizes, with the
 * monolith as the baseline, at N = 10⁴, 10⁵ and 10⁶. It replaces the {@link BenchmarkHarness}'s
 * granularity sweep (coarse, medium and fine over {@link BenchmarkModel}'s shelves), whose levels were
 * fixed by that model's shape: the extended library has no shelf level.
 *
 * <p>The levels, each recorded in the {@code objects_per_partition} column:
 * <ul>
 *   <li>granularity {@code branch}: a partition per branch, with every branch scaled to about 10 (the
 *       shelf-sized level), 89 (today's branch, the partition every other experiment uses) or 1,000
 *       objects by {@link ExtendedLibraryGenerator.Config#withObjectsPerBranch} (writers, books,
 *       borrowers and loans in today's proportions), and the branch count chosen to keep the model at
 *       the target size;</li>
 *   <li>granularity {@code book}: today's 89-object branches, with a partition per book as well
 *       ({@code objects_per_partition} 1);</li>
 *   <li>the monolith ({@code none}): one file, today's branches.</li>
 * </ul>
 * Every level runs under both hub policies at medium locality, and under the full profile also at low
 * and high locality at {@value #LOCALITY_SIZE} objects under {@code SHARDED}. A level is left out where
 * it would need more than {@value #PARTITION_CAP} partitions (target size ÷ objects per partition), the
 * plan's cap on fine-grained partitions ("Fine-grained partitions: cap").
 *
 * <p>Persisting and reading are two <b>phases</b>, each a configuration of its own, so each is measured
 * in JVMs that have done nothing else:
 * <ul>
 *   <li><b>persist</b>: generate the model in memory (untimed), then time writing it: the monolith's one
 *       save, Tessera's {@code partition()} or the hand-split's {@code split()}, each writing every
 *       file. Records {@code persist_time}, GC activity and {@code heap_peak} during it, {@code xmi_files}
 *       and {@code bytes_on_disk}.</li>
 *   <li><b>read</b>: open the persisted model cold and read, exactly as {@link ColdRandomReadScenario},
 *       with the split modes under a <b>byte</b> budget (below).</li>
 * </ul>
 * Both phases' rows share the configuration columns and are told apart by their metric names.
 *
 * <p><b>The read budget is in bytes, equal at every level</b> (H3 compares partition sizes at equal
 * resident bytes; a count budget would favour small partitions). It counts the on-disk bytes of the
 * resident partitions other than the root, which is held resident regardless and whose size depends on
 * the level (see {@link ScenarioSupport#coldModel}). The budget, per profile, holds a few of the largest
 * partitions: about four 1,000-object branches in the full profile, and two or three 100-object
 * branches in the smoke profile, so even the largest level reads under eviction rather than thrashing
 * on a budget smaller than one partition.
 */
public final class PartitionSizeSweepScenario implements Scenario {

    static final String NAME = "partition-size-sweep";
    static final long PARTITION_CAP = 100_000;
    private static final List<String> PHASES = List.of("persist", "read");

    /** The locality conditions beside the default (medium), at this size, under {@code SHARDED}. */
    static final long LOCALITY_SIZE = 100_000L;

    /**
     * Per profile: the model sizes, the branch sizes swept at each, the read phase's reads and byte
     * budget. On disk a 10-object branch is about 1.3 KB, an 89-object one 10 KB, a 1,000-object one
     * 114 KB, and a book about 0.3 KB.
     */
    private record Design(List<Long> sizes, List<Integer> branchObjects, int reads, int budgetBytes) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(1_000L), List.of(10, 89), 50, 32 * 1024),
            Profile.FULL, new Design(List.of(10_000L, 100_000L, 1_000_000L), List.of(10, 89, 1_000), 200, 512 * 1024));

    /** Reads, hot set and distribution of the read phase: as the cold random read's. */
    private static final int WORKING_SET = 64;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        List<Configuration> configs = new ArrayList<>();
        if (design == null) {
            return configs; // no cells in this profile (the pilot)
        }
        for (long size : design.sizes()) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                addLevels(configs, profile, design, size, hub, Configuration.LOCALITY_MEDIUM);
            }
        }
        if (profile == Profile.FULL) {
            for (String locality : List.of(Configuration.LOCALITY_LOW, Configuration.LOCALITY_HIGH)) {
                addLevels(configs, profile, design, LOCALITY_SIZE, HubPolicy.SHARDED, locality);
            }
        }
        // The read phase in each access mode; the persist phase, the initial partitioning, with plain access.
        return ScenarioSupport.inAccessModes(configs, profile, config -> config.param("phase").equals("read"));
    }

    private static void addLevels(List<Configuration> configs, Profile profile, Design design, long size, HubPolicy hub,
                                  String locality) {
        for (String phase : PHASES) {
            Map<String, String> params = Map.of("phase", phase,
                    "reads", Integer.toString(design.reads()),
                    "read_seed", Long.toString(ColdRandomReadScenario.READ_SEED));
            boolean read = phase.equals("read");
            Integer budget = read ? design.budgetBytes() : null;
            String unit = read ? Configuration.BYTES : null;
            ExtendedLibraryGenerator.Config today = ScenarioSupport.model(hub, size);
            configs.add(cell(ScenarioSupport.configuration(NAME, Configuration.MONOLITH, ScenarioSupport.NONE,
                    today, null, null, params), profile, read, locality));
            for (String mode : ScenarioSupport.SPLIT_MODES) {
                for (int branchObjects : design.branchObjects()) {
                    if (size / branchObjects <= PARTITION_CAP) {
                        configs.add(cell(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH,
                                ScenarioSupport.model(hub, size, branchObjects), budget, unit, params),
                                profile, read, locality));
                    }
                }
                if (size <= PARTITION_CAP) {
                    configs.add(cell(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BOOK,
                            today, budget, unit, params), profile, read, locality));
                }
            }
        }
    }

    private static Configuration cell(Configuration config, Profile profile, boolean read, String locality) {
        Configuration cell = config.withLocality(locality);
        if (read) {
            cell = cell.withWorkingSet(WORKING_SET).withAccessDistribution(Configuration.UNIFORM);
        }
        return ScenarioSupport.forks(cell, profile, ScenarioSupport.WARM_FORKS);
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        if (config.param("phase").equals("read")) {
            ScenarioSupport.persist(config, directory);
        }
        // persist phase: nothing to prepare, the measured fork builds and writes the model itself
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        if (config.param("phase").equals("read")) {
            ColdRandomReadScenario.coldRandomRead(config, directory, recorder);
        } else {
            persist(config, directory, recorder);
        }
    }

    private static void persist(Configuration config, Path directory, Recorder recorder) throws IOException {
        ScenarioSupport.Build build = ScenarioSupport.build(config, directory); // generating is not timed

        MemoryProbe.settledHeap(); // start from a collected heap, as every other measurement does
        MemoryProbe.GcSnapshot gcStart = MemoryProbe.gcSnapshot();
        MemoryProbe.PeakHeap peak = MemoryProbe.PeakHeap.open();
        long start = System.nanoTime();
        build.write().get();
        long elapsed = System.nanoTime() - start;
        long peakBytes = peak.close();
        MemoryProbe.GcSnapshot gc = MemoryProbe.gcSnapshot().minus(gcStart);

        recorder.record("persist_time", elapsed, "ns");
        ScenarioSupport.recordGc(recorder, gc);
        recorder.record("heap_peak", peakBytes, "bytes");
        recorder.record("xmi_files", ScenarioSupport.xmiFiles(directory), "count");
        recorder.record("bytes_on_disk", ScenarioSupport.bytesOnDisk(directory), "bytes");
        recorder.record("intra_partition_reference_share", build.intraShare(), "ratio");
        if (!Files.isDirectory(directory)) {
            throw new IllegalStateException("unreachable");
        }
    }
}
