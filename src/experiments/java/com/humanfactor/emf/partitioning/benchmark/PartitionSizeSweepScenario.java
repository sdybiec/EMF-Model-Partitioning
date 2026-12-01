// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.MemoryProbe;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * The partition-size sweep for H3 (docs/research/experiment-plan.md, "Partition-size sweep"): at a fixed
 * model size, the same kind of model persisted and read with partitions of different sizes, with the
 * monolith as the baseline. It replaces the {@link BenchmarkHarness}'s granularity sweep (coarse, medium
 * and fine over {@link BenchmarkModel}'s shelves), whose levels were fixed by that model's shape.
 *
 * <p>The levels, each recorded in the {@code objects_per_partition} column:
 * <ul>
 *   <li>granularity {@code branch}: a partition per branch, with every branch scaled to about 10, 100
 *       or 1,000 objects by {@link ExtendedLibraryGenerator.Config#withObjectsPerBranch} (writers, books,
 *       borrowers and loans in today's proportions), and the branch count chosen to keep the model at
 *       the target size;</li>
 *   <li>granularity {@code book}: today's 89-object branches, with a partition per book as well
 *       ({@code objects_per_partition} 1);</li>
 *   <li>the monolith ({@code none}): one file, today's branches.</li>
 * </ul>
 * Every level runs under both hub policies. A level is left out where it would need more than
 * {@value #PARTITION_CAP} partitions (target size ÷ objects per partition), the plan's cap on
 * fine-grained partitions ("Fine-grained partitions: cap").
 *
 * <p>Persisting and reading are two <b>phases</b>, each a configuration of its own, so each is measured
 * in JVMs that have done nothing else:
 * <ul>
 *   <li><b>persist</b>: generate the model in memory (untimed), then time writing it: the monolith's one
 *       save, or Tessera's {@code partition()}, which writes every partition. Records
 *       {@code persist_time}, GC activity during it, {@code xmi_files} and {@code bytes_on_disk}.</li>
 *   <li><b>read</b>: open the persisted model cold and read {@value ColdRandomReadScenario#READS}
 *       random books, exactly as {@link ColdRandomReadScenario}, with Tessera under a <b>byte</b>
 *       budget (below).</li>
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

    /**
     * Per profile: the fixed model sizes, the branch sizes swept at each, and the read phase's byte
     * budget. On disk a 10-object branch is about 1.3 KB, a 100-object one 11.5 KB, a 1,000-object one
     * 114 KB, and a book about 0.3 KB.
     */
    private record Design(List<Long> sizes, List<Integer> branchObjects, int budgetBytes) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(1_000L), List.of(10, 100), 32 * 1024),
            Profile.FULL, new Design(List.of(100_000L, 1_000_000L), List.of(10, 100, 1_000), 512 * 1024));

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
            for (String phase : PHASES) {
                Map<String, String> params = Map.of("phase", phase,
                        "reads", Integer.toString(ColdRandomReadScenario.READS),
                        "read_seed", Long.toString(ColdRandomReadScenario.READ_SEED));
                boolean read = phase.equals("read");
                Integer budget = read ? design.budgetBytes() : null;
                String unit = read ? Configuration.BYTES : null;
                for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                    ExtendedLibraryGenerator.Config today = ScenarioSupport.model(hub, size);
                    configs.add(ScenarioSupport.configuration(NAME, Configuration.MONOLITH, ScenarioSupport.NONE,
                            today, null, null, params));
                    for (String mode : ScenarioSupport.SPLIT_MODES) {
                        for (int branchObjects : design.branchObjects()) {
                            if (size / branchObjects <= PARTITION_CAP) {
                                configs.add(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH,
                                        ScenarioSupport.model(hub, size, branchObjects), budget, unit, params));
                            }
                        }
                        if (size <= PARTITION_CAP) {
                            configs.add(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BOOK,
                                    today, budget, unit, params));
                        }
                    }
                }
            }
        }
        return configs;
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
        Supplier<String> write = ScenarioSupport.build(config, directory); // generating is not timed

        MemoryProbe.settledHeap(); // start from a collected heap, as every other measurement does
        MemoryProbe.GcSnapshot gcStart = MemoryProbe.gcSnapshot();
        long start = System.nanoTime();
        write.get();
        long elapsed = System.nanoTime() - start;
        MemoryProbe.GcSnapshot gc = MemoryProbe.gcSnapshot().minus(gcStart);

        recorder.record("persist_time", elapsed, "ns");
        ScenarioSupport.recordGc(recorder, gc);
        recorder.record("xmi_files", ScenarioSupport.xmiFiles(directory), "count");
        recorder.record("bytes_on_disk", ScenarioSupport.bytesOnDisk(directory), "bytes");
        if (!Files.isDirectory(directory)) {
            throw new IllegalStateException("unreachable");
        }
    }
}
