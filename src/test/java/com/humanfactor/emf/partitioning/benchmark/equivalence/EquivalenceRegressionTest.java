// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every minimal failing sequence the equivalence test has found, replayed on the cell it came from
 * (docs/research/experiment-plan.md, workstream 5, "Findings"). Each diverged before the fix its file
 * names; each must stay equivalent, with every operation applying.
 *
 * <p>A case is a file in {@code src/test/resources/equivalence/regressions}: {@code #} comments saying
 * what it found, a {@code cell:} line, and one operation per line, as the property writes a failure to
 * {@code target/equivalence-failures/minimal.seq}. A case found under EMF Transaction is skipped unless
 * {@code -Pemf-transaction} puts that strategy on the class path. {@code -Dequivalence.sidecars=xmi} (or
 * {@code binary}) replays every case whose cell names no sidecar format in that one instead (ADR 0017, step 2).
 */
class EquivalenceRegressionTest {

    @TempDir
    Path work;

    @TestFactory
    Stream<DynamicTest> everyRecordedFailureStaysFixed() throws IOException, URISyntaxException {
        Path dir = Path.of(getClass().getResource("/equivalence/regressions").toURI());
        List<Path> cases;
        try (Stream<Path> files = Files.list(dir)) {
            cases = files.filter(f -> f.toString().endsWith(".seq")).sorted().toList();
        }
        assertFalse(cases.isEmpty(), "regression cases exist");
        return cases.stream().map(file -> DynamicTest.dynamicTest(file.getFileName().toString(), () -> replay(file)));
    }

    private void replay(Path file) throws IOException {
        EquivalenceRun.Cell cell = null;
        List<Op> ops = new ArrayList<>();
        for (String line : Files.readAllLines(file)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("cell: ")) {
                cell = EquivalenceRun.Cell.parse(line.substring("cell: ".length()));
                String sidecars = System.getProperty("equivalence.sidecars");
                if (sidecars != null && cell.sidecars() == EquivalenceRun.Sidecars.PROPERTIES_SIDECARS) {
                    cell = cell.withSidecars(EquivalenceRun.Sidecars.of(sidecars)); // every case, in another format
                }
            } else {
                ops.add(Op.parse(line));
            }
        }
        EquivalenceRun.Access access = cell.access();
        org.junit.jupiter.api.Assumptions.assumeTrue(access.available(), () -> access + " needs -Pemf-transaction");
        try (EquivalenceRun run = EquivalenceRun.start(cell, work)) {
            ops.forEach(run::apply);
            run.finish();
            // Every operation applies, but those skipped on both arms by design: an undo or redo with nothing to
            // undo or redo (failed-reopen-is-retried.seq ends with one), and another session's edit of what is not
            // committed (other-session-reorder-past-the-committed-list.seq).
            long skippable = ops.stream()
                    .filter(op -> Op.UNDO_REDO.contains(op.type()) || op.type() == Op.Type.OTHER).count();
            assertTrue(run.applied() >= ops.size() - skippable, "every operation applies: " + run.applied() + " of "
                    + ops.size());
        }
    }
}
