// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.handsplit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * The hand-split baseline is plain EMF: its classes may use the JDK, EMF and their own package, and nothing
 * else of this project, so no Tessera class can help it (docs/research/experiment-plan.md, workstream 1).
 * Anything the experiments need to give it, such as the XMI options, is passed in by the harness.
 */
class HandSplitImportRuleTest {

    private static final Path SOURCES = Path.of("src/experiments/java/com/humanfactor/emf/partitioning/benchmark/handsplit");
    private static final String OWN_PACKAGE = "com.humanfactor.emf.partitioning.benchmark.handsplit";
    private static final Pattern PROJECT_NAME = Pattern.compile("com\\.humanfactor\\.[\\w.]+");

    @Test
    void baselineClassesUseNoProjectClassOutsideTheirPackage() throws IOException {
        assertTrue(Files.isDirectory(SOURCES), "run from the project root: " + SOURCES.toAbsolutePath());
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.list(SOURCES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                List<String> lines = Files.readAllLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i).trim();
                    if (line.startsWith("package ") || line.startsWith("//") || line.startsWith("*")) {
                        continue;
                    }
                    Matcher name = PROJECT_NAME.matcher(line);
                    while (name.find()) {
                        String used = name.group();
                        if (!used.equals(OWN_PACKAGE) && !used.startsWith(OWN_PACKAGE + ".")) {
                            violations.add(file.getFileName() + ":" + (i + 1) + ": " + used);
                        }
                    }
                }
            }
        }
        assertFalse(SOURCES.toFile().list().length == 0, "no baseline sources found");
        assertTrue(violations.isEmpty(), "the hand-split baseline must not use Tessera or harness classes: " + violations);
    }
}
