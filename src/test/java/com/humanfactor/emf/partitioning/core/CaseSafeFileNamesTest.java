// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.access.PlainModelAccessStrategy;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriProvider;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Partition files on case-insensitive file systems (spec §9.1). Ids are case-sensitive, and EMF's UUIDs often
 * differ only in case, so a file named after the raw id can be another partition's file on Windows or macOS.
 */
class CaseSafeFileNamesTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void partitionsWhoseIdsDifferOnlyInCaseGetTheirOwnFiles() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager mgr = manager(base);
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        mono.getContents().add(library);
        ((XMLResource) mono).setID(library, "_root");
        for (String id : List.of("_branchA", "_brancha")) { // one file on Windows and macOS, if named raw
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, id);
            mm.add(library, mm.branches, branch);
            ((XMLResource) mono).setID(branch, id);
        }
        Partition root = mgr.partition(mono);

        Set<String> files = partitionFiles();
        assertEquals(3, files.size());
        assertEquals(3, files.stream().map(name -> name.toLowerCase(Locale.ROOT)).distinct().count(),
                "the file names are distinct ignoring case: " + files);

        DefaultPartitionManager reader = manager(base);
        EObject reloaded = reader.attachModel(root.id()).root();
        Set<String> names = mm.many(reloaded, mm.branches).stream().map(mm::getName).collect(Collectors.toSet());
        assertEquals(Set.of("_branchA", "_brancha"), names, "each branch reloads its own content");
    }

    @Test
    void aModelWrittenWithRawFileNamesStillOpensAndGrowsCaseSafely() throws IOException {
        URI base = URI.createFileURI(tmp.toString());

        // Written as Tessera 1.1.1 and earlier wrote it: each file named after its raw id.
        DefaultPartitionManager writer = new DefaultPartitionManager(base, rs -> new PlainModelAccessStrategy(),
                new RawNames(base), DefaultPartitionUriProvider::new);
        register(writer);
        Resource mono = writer.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < 3; i++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "B" + i);
            mm.add(library, mm.branches, branch);
        }
        mono.getContents().add(library);
        String rootId = writer.partition(mono).id();
        Set<String> legacyFiles = partitionFiles();
        assertTrue(legacyFiles.stream().anyMatch(name -> !name.equals(name.toLowerCase(Locale.ROOT))),
                "the legacy names carry upper case (else this proves nothing): " + legacyFiles);

        // Opened with today's default layout: found where they are, edited, and grown by one partition.
        DefaultPartitionManager mgr = manager(base);
        EObject root = mgr.attachModel(rootId).root();
        List<EObject> branches = mm.many(root, mm.branches);
        assertEquals(3, branches.size());
        mm.setName(branches.get(0), "B0-edited");
        EObject added = mm.create(mm.branch);
        mm.setName(added, "B3");
        branches.add(added);
        mgr.save();

        Set<String> files = partitionFiles();
        assertTrue(files.containsAll(legacyFiles), "the legacy files stay where they are: " + files);
        assertEquals(legacyFiles.size() + 1, files.size(), "one new file, and no case-safe twin of an old one");
        String newFile = files.stream().filter(name -> !legacyFiles.contains(name)).findFirst().orElseThrow();
        assertEquals(newFile.toLowerCase(Locale.ROOT), newFile, "the new partition's name is case-safe");

        // And a fresh manager reads the mixed model back whole.
        DefaultPartitionManager reader = manager(base);
        EObject reread = reader.attachModel(rootId).root();
        EcoreUtil.resolveAll(reader.resourceSet());
        Set<String> names = mm.many(reread, mm.branches).stream().map(mm::getName).collect(Collectors.toSet());
        assertEquals(Set.of("B0-edited", "B1", "B2", "B3"), names);
    }

    // ---- helpers ------------------------------------------------------------------------------

    private DefaultPartitionManager manager(URI base) {
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        register(mgr);
        return mgr;
    }

    private void register(DefaultPartitionManager mgr) {
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
    }

    private Set<String> partitionFiles() throws IOException {
        try (Stream<Path> files = Files.list(tmp.resolve("partitions"))) {
            return files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".xmi"))
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }

    /** Tessera 1.1.1's default layout: {@code partitions/{id}.xmi}, the raw id. */
    private static final class RawNames implements PartitionUriResolver {
        private final URI base;

        RawNames(URI base) {
            this.base = base;
        }

        @Override
        public URI proxyUri(String fragmentRootId, String objectId) {
            return partitionResourceUri(fragmentRootId).appendFragment(objectId);
        }

        @Override
        public URI partitionResourceUri(String fragmentRootId) {
            return base.appendSegment("partitions").appendSegment(Objects.requireNonNull(fragmentRootId) + ".xmi");
        }

        @Override
        public String fragmentRootIdOf(URI proxyUri) {
            String file = proxyUri.trimFragment().lastSegment();
            return file.substring(0, file.lastIndexOf('.'));
        }

        @Override
        public String fragmentRootIdIfPartition(URI uri) {
            int n = uri == null ? 0 : uri.segmentCount();
            return n >= 2 && "partitions".equals(uri.segment(n - 2)) && "xmi".equals(uri.fileExtension())
                    ? fragmentRootIdOf(uri) : null;
        }

        @Override
        public String objectIdOf(URI proxyUri) {
            return proxyUri.fragment();
        }
    }
}
