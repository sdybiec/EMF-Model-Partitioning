// SPDX-License-Identifier: EPL-2.0

package com.example.tracker.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.example.tracker.edit.EditorScript.Save;
import com.example.tracker.edit.EditorSession.Cell;

/**
 * Step 2 of the eviction-events proposal (docs/research/proposal-eviction-events.md): what an editor built on
 * EMF.Edit sees when its model is partitioned by Tessera. The same script ({@link EditorScript}) runs in every cell
 * and with both ways to save; each step's view is compared with the run on a model in one resource, and the
 * differences are written to {@code target/editor-harness/report.md}.
 *
 * <p>The test asserts the differences found so far, so that a change in them is noticed: with no eviction, none;
 * under an eviction budget, the ones that follow from the editor's selection becoming a dead copy while the user
 * browses elsewhere (findings E1 and E2 in the proposal):
 * <ul>
 *   <li><b>4:</b> its properties are read from the dead copy, a proxy, with no sign that they may be stale;</li>
 *   <li><b>5:</b> setting its title through the command stack is lost: Tessera throws {@code StaleObjectException},
 *       and {@code BasicCommandStack} catches and only logs it;</li>
 *   <li><b>5b:</b> the same write made directly throws {@code StaleObjectException}, as Tessera means it to;</li>
 *   <li><b>14:</b> so the stored model lacks the edit.</li>
 * </ul>
 */
class EditorHarnessTest {

    @TempDir
    Path tmp;

    @Test
    void theEditorsScriptInEveryCell() throws IOException {
        StringBuilder report = new StringBuilder("# What the generated editor sees under Tessera\n\n");
        Map<String, String> reference = null;
        List<String> differences = new ArrayList<>();
        for (Save save : Save.values()) {
            for (Cell cell : Cell.values()) {
                Path dir = tmp.resolve(cell + "-" + save);
                EditorSession.create(cell, dir);
                Map<String, String> views = EditorScript.run(cell, dir, save);
                if (reference == null) {
                    reference = views;
                    assertFalse(views.values().stream().anyMatch(v -> v.startsWith("threw")),
                            "the script runs cleanly on a model in one resource: " + views);
                    report.append("## Reference: one resource\n\n");
                    views.forEach((step, view) -> report.append("- **").append(step).append(":** ")
                            .append(view.replace("\n", " / ")).append('\n'));
                    report.append('\n');
                    continue;
                }
                report.append("## ").append(cell).append(", save ").append(save).append("\n\n");
                boolean same = true;
                List<String> differing = new ArrayList<>();
                for (Map.Entry<String, String> step : views.entrySet()) {
                    String expected = reference.get(step.getKey().replace("(" + save + ")", "(EDITOR)"));
                    if (!step.getValue().equals(expected)) {
                        same = false;
                        differing.add(step.getKey().split(" ")[0]);
                        report.append("- **").append(step.getKey()).append(":** ")
                                .append(step.getValue().replace("\n", " / ")).append('\n')
                                .append("  - one resource: ").append(String.valueOf(expected).replace("\n", " / "))
                                .append('\n');
                    }
                }
                report.append(same ? "Every step as on one resource.\n\n" : "\n");
                differences.add(cell + "/" + save + ": " + differing);
            }
        }
        Path out = Path.of("target", "editor-harness", "report.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report);
        System.out.println(report);

        List<String> evicting = List.of("4", "5", "5b", "14");
        assertEquals(List.of(
                "NO_EVICTION/EDITOR: []", "BUDGET_3/EDITOR: " + evicting, "BUDGET_2/EDITOR: " + evicting,
                "ONE_RESOURCE/TESSERA: []", "NO_EVICTION/TESSERA: []", "BUDGET_3/TESSERA: " + evicting,
                "BUDGET_2/TESSERA: " + evicting), differences, "the steps that differ from one resource, by cell");
    }
}
