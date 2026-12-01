// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.state.Action;
import net.jqwik.api.state.ActionChain;
import net.jqwik.api.state.Transformer;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;

/**
 * Tessera never changes the logical model (docs/research/experiment-plan.md, workstream 5): random
 * sequences of edits, saves, reopens, eviction passes, splits and merges, applied to a monolith and to
 * Tessera built from the same seed, leave the two with the same canonical state at every checkpoint
 * ({@link EquivalenceRun}).
 *
 * <p>jqwik generates each sequence from the model's current state, one operation at a time, and on a
 * mismatch shrinks it to a minimal failing sequence, which it prints with its seed. The smallest failing
 * sequence seen is also written to {@code target/equivalence-failures/minimal.seq}, in the format of the
 * regression cases ({@code src/test/resources/equivalence/regressions}), so it can be committed as one.
 *
 * <p><b>Sizes.</b> The defaults are the CI size, run in every {@code mvn test}: 200 sequences
 * ({@code jqwik.tries.default} in {@code junit-platform.properties}) of 50 operations on a model of
 * about 500 objects. The long run sets them by system property, and runs through the experiment runner
 * ({@code --experiment equivalence}, see {@code EquivalenceScenario}), which records the totals:
 * <ul>
 *   <li>{@code jqwik.tries.default}: sequences;</li>
 *   <li>{@code equivalence.length}: operations per sequence;</li>
 *   <li>{@code equivalence.objects}: model size;</li>
 *   <li>{@code equivalence.hub}, {@code equivalence.budget}: fix the hub policy (ROOT or SHARDED) and
 *       the budget, which otherwise vary across sequences (B = 4 or 64, the root counting 1).</li>
 * </ul>
 */
class TesseraEquivalenceProperties {

    static final Path WORK = Path.of("target", "equivalence-work");
    static final Path FAILURES = Path.of("target", "equivalence-failures");

    /** Every run this thread opened, closed when the try ends, whether it passed or not. */
    private static final ThreadLocal<List<EquivalenceRun>> OPEN = ThreadLocal.withInitial(ArrayList::new);
    /** The cell of the current try: a parameter of its own, so jqwik shrinks it apart from the operations. */
    private static final ThreadLocal<EquivalenceRun.Cell> CELL = new ThreadLocal<>();
    private static int smallestFailure = Integer.MAX_VALUE;

    @Property
    void tesseraNeverChangesTheLogicalModel(@ForAll("cells") EquivalenceRun.Cell cell,
                                            @ForAll("sequences") ActionChain<EquivalenceRun> chain) {
        CELL.set(cell);
        try {
            EquivalenceRun run = chain.run();
            run.finish();
        } catch (AssertionError mismatch) {
            chain.finalState().ifPresent(TesseraEquivalenceProperties::keepIfSmallest);
            throw mismatch;
        } finally {
            OPEN.get().forEach(EquivalenceRun::close);
            OPEN.get().clear();
            CELL.remove();
        }
    }

    @Provide
    Arbitrary<EquivalenceRun.Cell> cells() {
        long objects = Long.getLong("equivalence.objects", 500);
        String hub = System.getProperty("equivalence.hub");
        String budget = System.getProperty("equivalence.budget");
        Arbitrary<HubPolicy> hubs = hub != null ? Arbitraries.just(HubPolicy.valueOf(hub))
                : Arbitraries.of(HubPolicy.ROOT, HubPolicy.SHARDED);
        Arbitrary<Integer> budgets = budget != null ? Arbitraries.just(Integer.valueOf(budget)) : Arbitraries.of(4, 64);
        return Combinators.combine(Arbitraries.longs().between(1, 1_000_000), hubs, budgets)
                .as((seed, h, b) -> new EquivalenceRun.Cell(seed, objects, h, b));
    }

    @Provide
    Arbitrary<ActionChain<EquivalenceRun>> sequences() {
        return ActionChain.startWith(TesseraEquivalenceProperties::open)
                .withAction(new Operation())
                .withMaxTransformations(Integer.getInteger("equivalence.length", 50));
    }

    private static EquivalenceRun open() {
        EquivalenceRun run = EquivalenceRun.start(CELL.get(), WORK);
        OPEN.get().add(run);
        return run;
    }

    /** One operation, drawn from the model's current state; its description is what a failure prints. */
    static final class Operation implements Action.Dependent<EquivalenceRun> {
        @Override
        public Arbitrary<Transformer<EquivalenceRun>> transformer(EquivalenceRun run) {
            return Arbitraries.randomValue(run::generate)
                    .map(op -> Transformer.mutate(op.toString(), state -> state.apply(op)));
        }
    }

    /** Write the run's sequence as a regression case if it is the smallest failure so far. */
    private static synchronized void keepIfSmallest(EquivalenceRun run) {
        if (run.ops().size() >= smallestFailure) {
            return;
        }
        smallestFailure = run.ops().size();
        StringBuilder text = new StringBuilder("# A minimal failing sequence; copy it into src/test/resources/"
                + "equivalence/regressions once the cause is fixed.\n")
                .append("cell: ").append(run.cell()).append('\n');
        run.ops().forEach(op -> text.append(op).append('\n'));
        try {
            Files.createDirectories(FAILURES);
            Files.writeString(FAILURES.resolve("minimal.seq"), text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
