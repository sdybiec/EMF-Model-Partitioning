// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.humanfactor.modelforge.IsolatedGeneration;

/**
 * The checked-in code of Tessera's two internal EMF models is what ModelForge generates from their {@code .ecore}s and
 * genmodels, file for file: ADR 0015's bookkeeping ({@code tessera-bookkeeping.ecore}) and ADR 0017's stored sidecars
 * ({@code tessera-sidecar.ecore}). The code is generated as it is and never edited, so a model and its code cannot
 * drift. After changing an {@code .ecore}, run {@code mvn -Pcodegen generate-sources} and commit what it writes.
 */
class BookkeepingGenerationTest {

    private static final Path MODELS = Path.of("src/main/resources/com/humanfactor/emf/partitioning/core");
    private static final Path INTERNAL = Path.of("com/humanfactor/emf/partitioning/internal");

    @ParameterizedTest
    @ValueSource(strings = {"bookkeeping", "sidecar"})
    void theCheckedInCodeIsWhatModelForgeGeneratesFromTheEcore(String model, @TempDir Path out) throws Exception {
        Path genmodel = MODELS.resolve("tessera-" + model + ".genmodel");
        Path pkg = INTERNAL.resolve(model);
        // In a class loader of its own, as the Maven plugin runs it: generation changes EMF's global registries.
        try (URLClassLoader jars = new URLClassLoader(testClassPath(), null)) {
            IsolatedGeneration.run(jars, genmodel.toAbsolutePath().toString(), Map.of("MODEL", out.toString()), true,
                    null);
        }

        Map<String, String> generated = sources(out.resolve(pkg));
        Map<String, String> checkedIn = sources(Path.of("src/main/java").resolve(pkg));
        assertFalse(generated.isEmpty(), "ModelForge generated nothing");
        assertEquals(generated.keySet(), checkedIn.keySet(), "the generated files");
        for (String file : generated.keySet()) {
            assertEquals(generated.get(file), checkedIn.get(file),
                    file + " differs from what the .ecore generates: run mvn -Pcodegen generate-sources");
        }
    }

    /** Each {@code .java} file in {@code dir} by name, with its line ends as \n, as a checkout on Windows may not. */
    private static Map<String, String> sources(Path dir) throws IOException {
        Map<String, String> sources = new TreeMap<>();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.list(dir)) {
                for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                    sources.put(file.getFileName().toString(), Files.readString(file).replace("\r\n", "\n"));
                }
            }
        }
        return sources;
    }

    /** The test's class path: Surefire's, which its launcher jar hides from {@code java.class.path}. */
    private static URL[] testClassPath() throws MalformedURLException {
        String path = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        List<URL> urls = new ArrayList<>();
        for (String entry : path.split(File.pathSeparator)) {
            if (!entry.isBlank()) {
                urls.add(Path.of(entry).toUri().toURL());
            }
        }
        return urls.toArray(URL[]::new);
    }
}
