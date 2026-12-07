// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * The steady-state read mix, H1's primary workload (docs/research/experiment-plan.md, workstream 3):
 * {@value #OPS} read operations over a hot set of W branches, with no fan-out, so the workload touches
 * exactly W branch partitions however large the model is. Tessera runs under a budget of B resident
 * partitions; with W > B it must evict and reload, which the plan's manipulation check requires.
 *
 * <p>The operations, in {@code WorkloadDriver}'s read proportions (35 : 20 : 10), each on a hot branch
 * picked uniformly:
 * <ul>
 *   <li>{@code POINT_READ}: read a random book's title;</li>
 *   <li>{@code BROWSE}: read every book's title;</li>
 *   <li>{@code QUERY}: read the borrower's last name of every unreturned loan. {@code WorkloadDriver}'s
 *       query follows a loan's item and that book's author, which can be in another branch or a writer
 *       region; that is fan-out, which the plan keeps out of this workload, so this query stays in the
 *       branch (a loan's borrower always is).</li>
 * </ul>
 *
 * <p>Each iteration opens the model cold, untimed, then touches every hot branch once (priming, also
 * untimed), and then times the operations: steady state means the hot set is resident, or as much of
 * it as the budget allows. The plan's warmup iterations warm the JIT; every iteration reopens the
 * model from a fresh copy, as the runner gives each one.
 *
 * <p>Recorded per iteration: {@code read_mix_time} (all operations), the 50th, 95th and 99th percentile
 * operation times overall and the 95th per operation type, the loads and unloads of resources during
 * the operations ({@link LoadCounter}: for Tessera, reloads and evictions), the memory window from just
 * before the open to just after the operations (so {@code heap_retained_delta} is what the model holds
 * in steady state), and residency.
 *
 * <p>The hot set and the operation sequence come from fixed seeds, so every fork and iteration runs
 * the same operations on the same branches: fork-to-fork variance is measurement variance. Cells with W
 * above the model's branch count are left out (W = 256 at N = 10⁴, which has 112 branches).
 */
public final class ReadMixScenario implements Scenario {

    static final String NAME = "read-mix";
    static final long HOT_SET_SEED = 13;
    static final long OPS_SEED = 17;

    /** Operation weights, as in {@code WorkloadDriver.Workload.readHeavy}'s reads. */
    static final int POINT_READ_WEIGHT = 35;
    static final int BROWSE_WEIGHT = 20;
    static final int QUERY_WEIGHT = 10;

    static final int OPS = 10_000;

    /** Per profile: target sizes, working sets, Tessera's budget in partitions, operations, warmup and iterations. */
    private record Design(List<Long> sizes, List<Integer> workingSets, int budget, int ops, int warmup,
                          int iterations) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(2_000L), List.of(1, 8), 4, 500, 1, 2),
            Profile.PILOT, new Design(List.of(10_000L, 1_000_000L), List.of(8), 64, OPS, 5, 20),
            Profile.FULL, new Design(List.of(10_000L, 30_000L, 100_000L, 300_000L, 1_000_000L),
                    List.of(1, 8, 64, 256), 64, OPS, 5, 20));

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        List<Configuration> configs = new ArrayList<>();
        Map<String, String> params = Map.of("ops", Integer.toString(design.ops()),
                "hot_set_seed", Long.toString(HOT_SET_SEED), "ops_seed", Long.toString(OPS_SEED));
        for (long size : design.sizes()) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                ExtendedLibraryGenerator.Config model = ScenarioSupport.model(hub, size);
                for (int w : design.workingSets()) {
                    if (w > model.branches()) {
                        continue; // the model has fewer branches than the working set
                    }
                    // The plan's warm-timing floor, 10 forks (workstream 2), which the fourth pilot confirmed; the full
                    // profile's default of 5 is for memory-only cells.
                    configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, Configuration.MONOLITH,
                                    ScenarioSupport.NONE, model, null, null, params)
                            .withWorkingSet(w).withIterations(design.warmup(), design.iterations()), profile,
                            ScenarioSupport.WARM_FORKS));
                    for (String mode : ScenarioSupport.SPLIT_MODES) {
                        configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, mode,
                                        ScenarioSupport.BRANCH, model, design.budget(), Configuration.PARTITIONS, params)
                                .withWorkingSet(w).withIterations(design.warmup(), design.iterations()), profile,
                                ScenarioSupport.WARM_FORKS));
                    }
                }
            }
        }
        return ScenarioSupport.inAccessModes(configs, profile);
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory);
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory);
        int[] hot = hotSet(cold.layout().branches(), config.workingSet(), Long.parseLong(config.param("hot_set_seed")));
        int ops = config.intParam("ops");

        ScenarioSupport.MemoryWindow window = ScenarioSupport.MemoryWindow.open();
        EObject root = cold.open();
        long sink = cold.read(() -> {
            long primed = 0;
            for (int b : hot) { // priming: the hot set becomes resident, as far as the budget allows
                primed += cold.mm().many(cold.branch(root, b), cold.mm().books).size();
            }
            return primed;
        });
        LoadCounter counter = LoadCounter.attach(cold.resourceSet());
        long[] all = new long[ops];
        long[][] byType = {new long[ops], new long[ops], new long[ops]};
        int[] counts = new int[3];
        Random random = new Random(Long.parseLong(config.param("ops_seed")));
        int total = POINT_READ_WEIGHT + BROWSE_WEIGHT + QUERY_WEIGHT;
        long start = System.nanoTime();
        for (int i = 0; i < ops; i++) {
            int draw = random.nextInt(total);
            int type = draw < POINT_READ_WEIGHT ? 0 : draw < POINT_READ_WEIGHT + BROWSE_WEIGHT ? 1 : 2;
            long[] timed = new long[2]; // the op's result and its time
            int b = hot[random.nextInt(hot.length)];
            cold.read(() -> { // each op one read: under EMF Transaction, a read transaction of its own
                EObject branch = cold.branch(root, b);
                long t0 = System.nanoTime();
                timed[0] = switch (type) {
                    case 0 -> pointRead(cold.mm(), branch, random);
                    case 1 -> browse(cold.mm(), branch);
                    default -> query(cold.mm(), branch);
                };
                timed[1] = System.nanoTime() - t0;
                return null;
            });
            sink += timed[0];
            long elapsed = timed[1];
            all[i] = elapsed;
            byType[type][counts[type]++] = elapsed;
        }
        long mixTime = System.nanoTime() - start;
        window.operationDone();
        long loads = counter.loads();
        long unloads = counter.unloads();

        recorder.record("read_mix_time", mixTime, "ns");
        Arrays.sort(all);
        recorder.record("op_time_p50", percentile(all, ops, 0.50), "ns");
        recorder.record("op_time_p95", percentile(all, ops, 0.95), "ns");
        recorder.record("op_time_p99", percentile(all, ops, 0.99), "ns");
        String[] names = {"point_read_time_p95", "browse_time_p95", "query_time_p95"};
        for (int type = 0; type < 3; type++) {
            if (counts[type] > 0) {
                Arrays.sort(byType[type], 0, counts[type]);
                recorder.record(names[type], percentile(byType[type], counts[type], 0.95), "ns");
            }
        }
        recorder.record("partition_loads", loads, "count");
        recorder.record("partition_unloads", unloads, "count");
        window.close(recorder, cold.resourceSet());
        cold.recordResidency(recorder);
        if (sink == Long.MIN_VALUE) {
            throw new IllegalStateException("unreachable");
        }
    }

    /** W distinct branch indices out of {@code branches}, drawn uniformly by a seeded partial shuffle. */
    public static int[] hotSet(int branches, int w, long seed) {
        if (w > branches) {
            throw new IllegalArgumentException("working set " + w + " exceeds " + branches + " branches");
        }
        int[] indices = new int[branches];
        Arrays.setAll(indices, i -> i);
        Random random = new Random(seed);
        for (int i = 0; i < w; i++) {
            int j = i + random.nextInt(branches - i);
            int swap = indices[i];
            indices[i] = indices[j];
            indices[j] = swap;
        }
        return Arrays.copyOf(indices, w);
    }

    private static long pointRead(LibraryMetamodel mm, EObject branch, Random random) {
        List<EObject> books = mm.many(branch, mm.books);
        return books.isEmpty() ? 0 : String.valueOf(books.get(random.nextInt(books.size())).eGet(mm.bookTitle)).length();
    }

    private static long browse(LibraryMetamodel mm, EObject branch) {
        long sink = 0;
        for (EObject book : mm.many(branch, mm.books)) {
            sink += String.valueOf(book.eGet(mm.bookTitle)).length();
        }
        return sink;
    }

    private static long query(LibraryMetamodel mm, EObject branch) {
        long sink = 0;
        for (EObject loan : mm.many(branch, mm.loans)) {
            if (Boolean.FALSE.equals(loan.eGet(mm.loanReturned))) {
                EObject borrower = (EObject) loan.eGet(mm.loanBorrower);
                sink += String.valueOf(borrower.eGet(mm.personLastName)).length();
            }
        }
        return sink;
    }

    /** The nearest-rank percentile of the first {@code n} sorted values. */
    static long percentile(long[] sorted, int n, double p) {
        int rank = (int) Math.ceil(p * n);
        return sorted[Math.max(0, Math.min(n - 1, rank - 1))];
    }
}
