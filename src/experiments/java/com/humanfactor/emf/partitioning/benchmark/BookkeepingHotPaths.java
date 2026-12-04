// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;

/**
 * One session over a Tessera model, in phases, timing each: the workload behind the design review's section 14,
 * which counts what each phase reads and writes of Tessera's bookkeeping and profiles where its time goes.
 * Exploratory: one JVM, one run. Run it under Java Flight Recorder to profile it.
 *
 * <p>The model: {@code args[0]} objects, a partition per branch, hub policy {@code SHARDED}, an eviction budget of
 * {@code args[1]} partitions. The phases:
 * <ol>
 *   <li>a cold open;</li>
 *   <li>10,000 reads ({@link ScenarioSupport#hotReads}) over a working set of half the budget;</li>
 *   <li>10,000 reads over a working set of four times the budget, so that nearly every read loads a partition
 *       and evicts another;</li>
 *   <li>1,000 attribute edits (a book's title) in the first working set;</li>
 *   <li>200 reference edits (a book's author, from another branch of the working set);</li>
 *   <li>200 structural adds (a new loan in a branch);</li>
 *   <li>a save;</li>
 *   <li>20 rounds of 10 attribute edits and a save.</li>
 * </ol>
 */
public final class BookkeepingHotPaths {

    private static long phaseStart;

    private BookkeepingHotPaths() {
    }

    private static void phase(String name, long operations) {
        long now = System.nanoTime();
        System.out.printf(Locale.ROOT, "%s: %d operations, %.1f ms, %.1f us an operation%n", name, operations,
                (now - phaseStart) / 1e6, (now - phaseStart) / 1e3 / operations);
        phaseStart = System.nanoTime();
    }

    public static void main(String[] args) throws Exception {
        long objects = Long.parseLong(args[0]);
        int budget = Integer.parseInt(args[1]);
        Path dir = Files.createTempDirectory("bookkeeping-hot-paths");
        Configuration config = ScenarioSupport.configuration("bookkeeping-hot-paths", Configuration.TESSERA,
                ScenarioSupport.BRANCH, ScenarioSupport.model(HubPolicy.SHARDED, objects), budget,
                Configuration.PARTITIONS, Map.of()).withParam(ExperimentRunner.DATA_SEED_PARAM, "1");
        ScenarioSupport.persist(config, dir);

        phaseStart = System.nanoTime();
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, dir);
        LibraryMetamodel mm = cold.mm();
        int branches = cold.layout().branches();
        System.out.println(objects + " objects, " + branches + " branches, budget " + budget + " partitions");
        EObject root = cold.open();
        phase("cold open", 1);

        long[] latencies = new long[10_000];
        ScenarioSupport.hotReads(cold, root, 10_000, budget / 2, Configuration.UNIFORM, 11, latencies);
        phase("reads, working set half the budget", 10_000);
        ScenarioSupport.hotReads(cold, root, 10_000, budget * 4, Configuration.UNIFORM, 12, latencies);
        phase("reads, working set four times the budget", 10_000);

        Random random = new Random(5);
        int[] hot = ScenarioSupport.hotSet(branches, budget / 2, new Random(9));
        for (int i = 0; i < 1000; i++) {
            mm.set(randomBook(cold, root, hot, random), mm.bookTitle, "edited " + i);
        }
        phase("attribute edits", 1000);

        for (int i = 0; i < 200; i++) {
            EObject book = randomBook(cold, root, hot, random);
            List<EObject> writers = mm.many(cold.branch(root, hot[random.nextInt(hot.length)]), mm.writers);
            mm.set(book, mm.bookAuthor, writers.get(random.nextInt(writers.size())));
        }
        phase("reference edits", 200);

        for (int i = 0; i < 200; i++) {
            EObject loan = mm.create(mm.loan);
            mm.set(loan, mm.loanDueDate, 1_800_000_000_000L);
            mm.add(cold.branch(root, hot[random.nextInt(hot.length)]), mm.loans, loan);
        }
        phase("structural adds", 200);

        cold.save();
        phase("save after those edits", 1);

        for (int s = 0; s < 20; s++) {
            for (int i = 0; i < 10; i++) {
                mm.set(randomBook(cold, root, hot, random), mm.bookTitle, "again " + s + "." + i);
            }
            cold.save();
        }
        phase("10 attribute edits and a save", 20);
    }

    private static EObject randomBook(ScenarioSupport.ColdModel cold, EObject root, int[] hot, Random random) {
        List<EObject> books = cold.mm().many(cold.branch(root, hot[random.nextInt(hot.length)]), cold.mm().books);
        return books.get(random.nextInt(books.size()));
    }
}
