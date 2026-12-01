// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * Small update and save, H2's workload (docs/research/experiment-plan.md, workstream 3): open the model
 * cold, change one partition, and save. H2 predicts that a split model's save cost tracks the changed
 * partitions (here one), while the monolith rewrites everything.
 *
 * <p>Change kinds, each a configuration of its own ({@code change_kind}), on branch {@value #BRANCH}'s
 * first book:
 * <ul>
 *   <li>{@code A}: edit an attribute, the book's title;</li>
 *   <li>{@code S}: add an object inside the partition, a new loan of that book to the branch's first
 *       borrower (both in the same branch, so only that branch's partition changes).</li>
 * </ul>
 * k = 1 changed partition, in a cold-open session: only the partitions the change touches are loaded.
 * Opening and navigating are untimed. Timed: {@code update_save_time} (the change and the save) and
 * {@code save_time} (the save alone). {@code files_written} and {@code bytes_written} count every file
 * the save writes ({@link IoCounter}), Tessera's sidecars included. Every iteration starts from a fresh
 * copy of the model, so each saves the same change.
 */
public final class UpdateSaveScenario implements Scenario {

    static final String NAME = "update-save";
    static final int BRANCH = 2;
    static final List<String> CHANGE_KINDS = List.of("A", "S");

    /** Per profile: target sizes, warmup and measured iterations. */
    private record Design(List<Long> sizes, int warmup, int iterations) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(500L), 1, 2),
            Profile.FULL, new Design(List.of(10_000L, 30_000L, 100_000L, 300_000L, 1_000_000L), 5, 20));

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
                ExtendedLibraryGenerator.Config model = ScenarioSupport.model(hub, size);
                for (String kind : CHANGE_KINDS) {
                    configs.add(ScenarioSupport.configuration(NAME, Configuration.MONOLITH, ScenarioSupport.NONE,
                            model, null, null, Map.of()).withChangeKind(kind)
                            .withIterations(design.warmup(), design.iterations()));
                    for (String mode : ScenarioSupport.SPLIT_MODES) {
                        configs.add(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH, model,
                                null, null, Map.of()).withChangeKind(kind)
                                .withIterations(design.warmup(), design.iterations()));
                    }
                }
            }
        }
        return configs;
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory);
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory);
        LibraryMetamodel mm = cold.mm();
        EObject root = cold.open();
        EObject branch = cold.branch(root, BRANCH);
        EObject book = mm.many(branch, mm.books).get(0);
        EObject borrower = mm.many(branch, mm.borrowers).get(0);
        IoCounter io = IoCounter.install(cold.resourceSet());

        long start = System.nanoTime();
        if (config.changeKind().equals("A")) {
            mm.set(book, mm.bookTitle, book.eGet(mm.bookTitle) + " (revised)");
        } else {
            EObject loan = mm.create(mm.loan);
            mm.set(loan, mm.loanCheckoutDate, 1_800_000_000_000L);
            mm.set(loan, mm.loanDueDate, 1_800_000_000_000L + 21L * 24 * 3600 * 1000);
            mm.set(loan, mm.loanReturned, Boolean.FALSE);
            mm.set(loan, mm.loanItem, book);
            mm.set(loan, mm.loanBorrower, borrower);
            mm.add(branch, mm.loans, loan);
        }
        long changed = System.nanoTime();
        cold.save();
        long end = System.nanoTime();

        recorder.record("update_save_time", end - start, "ns");
        recorder.record("save_time", end - changed, "ns");
        recorder.record("files_written", io.filesWritten(), "count");
        recorder.record("bytes_written", io.bytesWritten(), "bytes");
    }
}
