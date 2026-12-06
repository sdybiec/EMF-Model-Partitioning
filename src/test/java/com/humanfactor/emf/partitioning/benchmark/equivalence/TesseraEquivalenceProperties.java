// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.ShrinkingMode;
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
 * <p>jqwik generates each sequence from the model's current state, one operation at a time, and
 * reports the seed of a failing try. A failing sequence is then shrunk by delta debugging over the
 * operations as recorded, replayed exactly ({@link EquivalenceRun#minimize}), not by jqwik's own
 * shrinking: its action-chain shrinking regenerates each state-dependent operation from a changed state,
 * and in a check with a planted one-operation fault it had not got below twenty operations after two
 * minutes, where delta debugging gets to the one operation in about a second. The minimal sequence is
 * printed in the failure and written to {@code target/equivalence-failures/}, in the format of the
 * regression cases ({@code src/test/resources/equivalence/regressions}), so it can be committed as one.
 *
 * <p><b>Sizes.</b> The defaults are the CI size, run in every {@code mvn test}: 200 sequences
 * ({@code jqwik.tries.default} in {@code junit-platform.properties}) of 50 operations on a model of
 * about 500 objects. The long run runs through the experiment runner ({@link EquivalenceScenario}), which
 * sets them by system property and records the totals; they can also be set on a plain {@code mvn test}:
 * <ul>
 *   <li>{@code jqwik.tries.default}: sequences;</li>
 *   <li>{@code equivalence.length}: operations per sequence;</li>
 *   <li>{@code equivalence.objects}: model size;</li>
 *   <li>{@code equivalence.hub}, {@code equivalence.budget}, {@code equivalence.storage},
 *       {@code equivalence.access}, {@code equivalence.eviction}: fix the hub policy (ROOT or SHARDED), the
 *       budget, where Tessera stores its partitions (FILE or S3, an in-memory object store), its access
 *       strategy (PLAIN or EMF_TRANSACTION) and its eviction manager (DEFAULT, FAIR or WEIGHTED), which
 *       otherwise vary across sequences (B = 4 or 64, the root counting 1). EMF_TRANSACTION is drawn only when
 *       {@code -Pemf-transaction} puts its strategy on the class path.</li>
 *   <li>{@code equivalence.bookkeeping}, {@code equivalence.sidecars}: fix the bookkeeping (MAP_BOOKKEEPING or
 *       EMF_BOOKKEEPING) and the format a new store's sidecars are written in ({@code properties}, {@code xmi} or
 *       {@code binary}, ADR 0017), which otherwise vary too.</li>
 * </ul>
 */
class TesseraEquivalenceProperties {

    /** Scratch space for the arms' files; {@code equivalence.work} overrides it. Read at use, not at class load. */
    static Path work() {
        return Path.of(System.getProperty("equivalence.work", "target/equivalence-work"));
    }

    /** Where minimal sequences are written; {@code equivalence.failures} overrides it. */
    static Path failures() {
        return Path.of(System.getProperty("equivalence.failures", "target/equivalence-failures"));
    }

    /** Every run this thread opened, closed when the try ends, whether it passed or not. */
    private static final ThreadLocal<List<EquivalenceRun>> OPEN = ThreadLocal.withInitial(ArrayList::new);
    /** The cell of the current try: a parameter of its own, so jqwik shrinks it apart from the operations. */
    private static final ThreadLocal<EquivalenceRun.Cell> CELL = new ThreadLocal<>();

    @Property(shrinking = ShrinkingMode.OFF) // delta debugging shrinks instead (class comment)
    void tesseraNeverChangesTheLogicalModel(@ForAll("cells") EquivalenceRun.Cell cell,
                                            @ForAll("sequences") ActionChain<EquivalenceRun> chain) {
        CELL.set(cell);
        try {
            EquivalenceRun run = chain.run();
            run.finish();
        } catch (AssertionError mismatch) {
            throw minimized(cell, chain, mismatch);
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
        String storage = System.getProperty("equivalence.storage");
        Arbitrary<EquivalenceRun.Storage> storages = storage != null
                ? Arbitraries.just(EquivalenceRun.Storage.valueOf(storage)) : Arbitraries.of(EquivalenceRun.Storage.class);
        String access = System.getProperty("equivalence.access");
        Arbitrary<EquivalenceRun.Access> accesses = access != null
                ? Arbitraries.just(EquivalenceRun.Access.valueOf(access))
                : Arbitraries.of(java.util.Arrays.stream(EquivalenceRun.Access.values())
                        .filter(EquivalenceRun.Access::available).toList()); // EMF Transaction with -Pemf-transaction
        String eviction = System.getProperty("equivalence.eviction");
        Arbitrary<EquivalenceRun.Eviction> evictions = eviction != null
                ? Arbitraries.just(EquivalenceRun.Eviction.valueOf(eviction)) : Arbitraries.of(EquivalenceRun.Eviction.class);
        String bookkeeping = System.getProperty("equivalence.bookkeeping");
        Arbitrary<EquivalenceRun.Bookkeeping> bookkeepings = bookkeeping != null
                ? Arbitraries.just(EquivalenceRun.Bookkeeping.valueOf(bookkeeping))
                : Arbitraries.of(EquivalenceRun.Bookkeeping.class);
        String sidecar = System.getProperty("equivalence.sidecars");
        Arbitrary<EquivalenceRun.Sidecars> sidecars = sidecar != null
                ? Arbitraries.just(EquivalenceRun.Sidecars.of(sidecar)) : Arbitraries.of(EquivalenceRun.Sidecars.class);
        return Combinators.combine(Arbitraries.longs().between(1, 1_000_000), hubs, budgets, storages, accesses, evictions,
                        bookkeepings, sidecars)
                .as((seed, h, b, st, ac, ev, bk, sc) -> new EquivalenceRun.Cell(seed, objects, h, b, st, ac, ev, bk, sc))
                .dontShrink(); // shrinking the model would orphan the IDs the sequence names; shrink the sequence
    }

    @Provide
    Arbitrary<ActionChain<EquivalenceRun>> sequences() {
        return ActionChain.startWith(TesseraEquivalenceProperties::open)
                .withAction(new Operation())
                .withMaxTransformations(Integer.getInteger("equivalence.length", 50));
    }

    private static EquivalenceRun open() {
        EquivalenceRun run = EquivalenceRun.start(CELL.get(), work());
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

    /**
     * Shrink the failing sequence by delta debugging, write it to {@code target/equivalence-failures}, and
     * return a mismatch that names the original failure, the cell and the minimal sequence.
     */
    private static AssertionError minimized(EquivalenceRun.Cell cell, ActionChain<EquivalenceRun> chain,
                                            AssertionError mismatch) {
        List<Op> ops = chain.finalState().map(EquivalenceRun::ops).orElse(List.of());
        if (ops.isEmpty()) {
            return mismatch;
        }
        Map<String, Long> totals = EquivalenceRun.Totals.snapshot(); // shrinking's replays are not counted
        List<Op> minimal;
        String divergence;
        try {
            minimal = EquivalenceRun.minimize(cell, ops, work());
            divergence = EquivalenceRun.divergence(cell, minimal, work());
        } finally {
            EquivalenceRun.Totals.restore(totals);
        }
        String sequence = EquivalenceRun.format(cell, minimal);
        try {
            Files.createDirectories(failures());
            Files.writeString(failures().resolve("minimal-" + System.nanoTime() + ".seq"),
                    "# " + firstLine(mismatch.getMessage()) + "\n" + sequence);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        AssertionError minimized = new AssertionError(mismatch.getMessage() + "\n\nShrunk from " + ops.size()
                + " to " + minimal.size() + " operations (a regression case; replay it with EquivalenceRun.replay):\n"
                + sequence + "\nMinimal sequence's divergence: " + divergence);
        minimized.initCause(mismatch);
        return minimized;
    }

    private static String firstLine(String text) {
        int newline = text.indexOf('\n');
        return newline < 0 ? text : text.substring(0, newline);
    }
}
