// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;

/**
 * Step 5 of the eviction-events proposal (docs/research/proposal-eviction-events.md): an editor's actions as
 * operations of the equivalence harness. Random sequences, with the harness's edits, saves, evictions, splits,
 * merges, refreshes, reopens and faults, also keep a selection ({@link Op.Type#SELECT}) and set its title through
 * EMF.Edit's command stack after {@code current} ({@link Op.Type#SET_SELECTED}), as an editor adapted to Tessera
 * does (ADR 0019). The logical model must stay the monolith's, under plain access, in every plain cell.
 */
class EditorEquivalenceTest {

    /** Sequences a cell; {@code equivalence.editor.sequences} overrides it. */
    private static final int SEQUENCES = Integer.getInteger("equivalence.editor.sequences", 6);
    /** Operations a sequence. */
    private static final int OPERATIONS = 80;

    @Test
    void anEditorsKeptSelectionIsEditedAsOnTheMonolith() {
        Path work = TesseraEquivalenceProperties.work().resolve("editor");
        List<String> failures = new ArrayList<>();
        long selected = 0;
        int cells = 0;
        for (HubPolicy hub : List.of(HubPolicy.ROOT, HubPolicy.SHARDED)) {
            for (int budget : List.of(4, 64)) {
                for (EquivalenceRun.Storage storage : EquivalenceRun.Storage.values()) {
                    cells++;
                    for (int s = 0; s < SEQUENCES; s++) {
                        long seed = 7_000L + cells * 100L + s;
                        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(seed, 500, hub, budget, storage,
                                EquivalenceRun.Access.PLAIN, EquivalenceRun.Eviction.DEFAULT,
                                EquivalenceRun.Bookkeeping.EMF_BOOKKEEPING);
                        Random random = new Random(seed);
                        try (EquivalenceRun run = EquivalenceRun.start(cell, work).withEditor()) {
                            try {
                                for (int i = 0; i < OPERATIONS; i++) {
                                    run.apply(run.generate(random));
                                }
                                run.finish();
                            } catch (AssertionError | RuntimeException failed) {
                                failures.add(cell + ": " + failed.getMessage() + "\n  "
                                        + run.ops().stream().map(Op::toString).collect(Collectors.joining("\n  ")));
                            }
                            selected += run.ops().stream().filter(op -> op.type() == Op.Type.SET_SELECTED).count();
                        }
                    }
                }
            }
        }
        assertTrue(selected > cells * SEQUENCES, "the editor's edits were drawn: " + selected);
        assertTrue(failures.isEmpty(), failures.size() + " sequences diverged:\n" + String.join("\n", failures));
    }
}
