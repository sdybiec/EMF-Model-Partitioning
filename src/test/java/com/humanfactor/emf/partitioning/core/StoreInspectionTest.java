// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * {@link StoreInspection}: what a store holds, read without opening it for editing. The store is a library of three
 * branches, each a partition of its own with one shelf and two books, saved by Tessera.
 */
class StoreInspectionTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private String rootId;

    @BeforeEach
    void persist() {
        DefaultPartitionManager manager = LibraryManagers.branchFragmenting(URI.createFileURI(tmp.toString()), mm);
        Resource mono = manager.resourceSet().createResource(URI.createFileURI(tmp.resolve("mono.xmi").toString()));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < 3; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            for (int b = 0; b < 2; b++) {
                EObject book = mm.create(mm.book);
                mm.setName(book, "book " + i + "." + b);
                mm.add(shelf, mm.books, book);
            }
        }
        mono.getContents().add(library);
        rootId = manager.partition(mono).id();
        manager.save();
    }

    @Test
    void itReportsThePartitionsModelsAndSidecarsOfAStore() throws IOException {
        StoreInspection.Report report = StoreInspection.inspect(tmp);

        assertEquals("xmi", report.format());
        assertEquals(4, report.partitions().size(), "the root and three branches");
        assertEquals(1, report.models().size());
        StoreInspection.ModelInfo model = report.models().get(0);
        assertEquals(rootId, model.id());
        assertEquals(4, model.partitions());
        assertEquals(report.partitionBytes(), model.bytes());
        for (StoreInspection.PartitionInfo partition : report.partitions()) {
            assertEquals(rootId, partition.modelId());
            assertTrue(partition.bytes() > 0);
            if (!partition.id().equals(rootId)) {
                assertEquals(4, partition.objects(), partition.id() + ": a branch, a shelf and two books");
            }
        }
        assertEquals(3, report.sidecars().size());
        StoreInspection.SidecarInfo catalog = report.sidecars().get(0);
        assertEquals("partition-catalog", catalog.name());
        assertEquals(4, catalog.entries());
        assertTrue(catalog.shardFiles() >= 1 && catalog.bytes() > 0);
        assertEquals(4, report.sidecars().get(1).entries(), "the location index has an entry for each partition");
        assertTrue(report.findings().isEmpty(), report.findings().toString());
    }

    @Test
    void itReportsWhereTheFilesAndTheSidecarsDisagree() throws IOException {
        StoreInspection.Report before = StoreInspection.inspect(tmp);
        StoreInspection.PartitionInfo branch = before.partitions().stream()
                .filter(p -> !p.id().equals(rootId)).findFirst().orElseThrow();
        Files.delete(tmp.resolve("partitions").resolve(branch.fileName()));

        StoreInspection.Report after = StoreInspection.inspect(tmp);

        assertEquals(3, after.partitions().size());
        assertTrue(after.findings().stream().anyMatch(f -> f.contains("catalog records partition " + branch.id())),
                after.findings().toString());
        assertTrue(after.findings().stream().anyMatch(f -> f.contains("location index has an entry for partition "
                + branch.id())), after.findings().toString());
    }

    @Test
    void itWritesNothing() throws IOException {
        Map<String, FileTime> before = files();

        StoreInspection.inspect(tmp);

        assertEquals(before, files(), "no file was written, created or deleted");
    }

    /** Every file under the store, with its last modification time. */
    private Map<String, FileTime> files() throws IOException {
        Map<String, FileTime> files = new TreeMap<>();
        try (Stream<Path> all = Files.walk(tmp)) {
            for (Path file : (Iterable<Path>) all.filter(Files::isRegularFile)::iterator) {
                files.put(tmp.relativize(file).toString(), Files.getLastModifiedTime(file));
            }
        }
        return files;
    }
}
