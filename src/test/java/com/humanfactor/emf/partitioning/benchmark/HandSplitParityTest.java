// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;

/**
 * The plan's byte-identity gate (docs/research/experiment-plan.md, workstream 1): the same model, split by
 * the hand-split baseline and by Tessera, gives the same partition files, byte for byte. Tessera's
 * sidecars (its catalog and reverse index) are its own and are not compared. 40 branches make three
 * writer regions under {@code SHARDED}; at granularity {@code book} every book is a file too.
 */
class HandSplitParityTest {

    @ParameterizedTest
    @CsvSource({
        "branch, ROOT, dynamic",
        "branch, SHARDED, dynamic",
        "branch, ROOT, generated",
        "branch, SHARDED, generated",
        "book, ROOT, dynamic",
        "book, SHARDED, generated",
    })
    void handSplitAndTesseraWriteTheSamePartitionFiles(String granularity, HubPolicy hub, String implementation,
                                                       @TempDir Path dir) throws IOException {
        ExtendedLibraryGenerator.Config model = ExtendedLibraryGenerator.Config.defaults(0, 40)
                .withHubPolicy(hub, ScenarioSupport.REGION_SIZE).withObjectsPerBranch(20);
        Map<String, byte[]> tessera = split(Configuration.TESSERA, granularity, model, implementation,
                dir.resolve("tessera"));
        Map<String, byte[]> handSplit = split(Configuration.HAND_SPLIT, granularity, model, implementation,
                dir.resolve("hand-split"));

        int regions = hub == HubPolicy.SHARDED ? 3 : 0;
        int books = granularity.equals("book") ? 40 * model.booksPerBranch() : 0;
        assertEquals(1 + 40 + regions + books, tessera.size(), "root, branches, regions and books");
        assertEquals(tessera.keySet(), handSplit.keySet(), "the same partition files");
        tessera.forEach((name, bytes) -> assertArrayEquals(bytes, handSplit.get(name), name + " differs"));
    }

    private static Map<String, byte[]> split(String mode, String granularity, ExtendedLibraryGenerator.Config model,
                                             String implementation, Path directory) throws IOException {
        Configuration config = ScenarioSupport.configuration("parity", mode, granularity, model, null, null, Map.of())
                .withParam(ExperimentRunner.DATA_SEED_PARAM, "7").withImplementation(implementation);
        Files.createDirectories(directory);
        ScenarioSupport.persist(config, directory);
        Map<String, byte[]> files = new TreeMap<>();
        Path partitions = directory.resolve("partitions");
        assertTrue(Files.isDirectory(partitions), mode + " wrote no partitions/ directory");
        try (Stream<Path> list = Files.list(partitions)) {
            for (Path file : list.toList()) {
                files.put(file.getFileName().toString(), Files.readAllBytes(file));
            }
        }
        return files;
    }
}
