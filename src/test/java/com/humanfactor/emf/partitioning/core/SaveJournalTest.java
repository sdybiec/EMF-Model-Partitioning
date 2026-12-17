// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;


import com.humanfactor.emf.partitioning.store.LocalFileSystemStore;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * The save's journal (docs/research/proposal-save-journal.md): a committed journal left by a save that stopped is
 * applied by the next open; an uncommitted one is discarded; a save that finishes leaves none.
 */
class SaveJournalTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    /** A model of a root library and one branch, saved; returns the root partition's ID. */
    private String saved(URI base) {
        DefaultPartitionManager manager = manager(base);
        manager.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        Resource mono = manager.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branch = mm.create(mm.branch);
        mm.setName(branch, "Original");
        mm.add(library, mm.branches, branch);
        mono.getContents().add(library);
        return manager.partition(mono).id();
    }

    private DefaultPartitionManager manager(URI base) {
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        return manager;
    }

    private String branchName(URI base, String rootId) {
        EObject root = manager(base).attachModel(rootId).root();
        return mm.getName((EObject) ((List<?>) root.eGet(mm.branches)).get(0));
    }

    private Path journalDirectory() {
        return tmp.resolve(SaveJournal.DIRECTORY);
    }

    private Path branchFile(URI base, String rootId) throws IOException {
        Path rootFile = Path.of(new DefaultPartitionUriResolver(base).partitionResourceUri(rootId).toFileString());
        try (Stream<Path> files = Files.list(rootFile.getParent())) {
            return files.filter(file -> !file.equals(rootFile)).findFirst().orElseThrow();
        }
    }

    @Test
    void aSaveThatFinishesLeavesNoJournal() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = saved(base);
        assertEquals("Original", branchName(base, rootId));
        if (Files.exists(journalDirectory())) {
            try (Stream<Path> left = Files.list(journalDirectory())) {
                assertEquals(List.of(), left.toList());
            }
        }
    }

    @Test
    void aCommittedJournalIsAppliedByTheNextOpen() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = saved(base);
        Path branch = branchFile(base, rootId);
        String stored = Files.readString(branch);
        String next = stored.replace("Original", "Saved");
        Files.createDirectories(journalDirectory());
        Files.writeString(journalDirectory().resolve("s1.0." + branch.getFileName() + ".staged"), next);
        Files.writeString(journalDirectory().resolve("s1.journal"),
                "W 0 u - " + URI.createFileURI(branch.toString()) + "\nEND 1\n", StandardCharsets.UTF_8);

        assertEquals("Saved", branchName(base, rootId), "the save the journal records, applied on open");
        assertEquals(next, Files.readString(branch));
        try (Stream<Path> left = Files.list(journalDirectory())) {
            assertEquals(List.of(), left.toList(), "the journal and its staged file are gone");
        }
    }

    @Test
    void anUncommittedJournalIsDiscarded() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = saved(base);
        Path branch = branchFile(base, rootId);
        String stored = Files.readString(branch);
        Files.createDirectories(journalDirectory());
        Files.writeString(journalDirectory().resolve("s1.0." + branch.getFileName() + ".staged"), stored.replace("Original", "Never"));
        Files.writeString(journalDirectory().resolve("s1.journal"),
                "W 0 u - " + URI.createFileURI(branch.toString()) + "\n", StandardCharsets.UTF_8); // no END line

        assertEquals("Original", branchName(base, rootId), "a save that never committed changed nothing");
        assertEquals(stored, Files.readString(branch));
        try (Stream<Path> left = Files.list(journalDirectory())) {
            assertFalse(left.findAny().isPresent(), "what it staged is gone");
        }
    }

    @Test
    void aJournalWhoseWriteLostARaceDoesNotBlockTheNextOpen() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = saved(base);
        Path branch = branchFile(base, rootId);
        String stored = Files.readString(branch);
        Files.createDirectories(journalDirectory());
        Files.writeString(journalDirectory().resolve("s3.0." + branch.getFileName() + ".staged"), stored.replace("Original", "Lost"));
        Files.writeString(journalDirectory().resolve("s3.journal"),
                "W 0 c not-the-stored-token " + URI.createFileURI(branch.toString()) + "\nEND 1\n",
                StandardCharsets.UTF_8);

        DefaultPartitionManager reader = manager(base);
        reader.installStore(new LocalFileSystemStore());
        EObject root = reader.attachModel(rootId).root();
        assertEquals("Original", mm.getName((EObject) ((List<?>) root.eGet(mm.branches)).get(0)),
                "another session wrote the partition after the save checked it: the save lost, and the open works");
        try (Stream<Path> left = Files.list(journalDirectory())) {
            assertEquals(List.of(), left.toList(), "the lost save's journal is dropped, not replayed on every open");
        }
    }

    @Test
    void aSaveThatFailsBeforeItsCommitIsReportedAndChangesNothingStored() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = saved(base);
        Path branch = branchFile(base, rootId);
        String stored = Files.readString(branch);

        DefaultPartitionManager session = manager(base);
        boolean[] fail = {true};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, new FileURIHandlerImpl() {
            @Override
            public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
                if (fail[0] && uri.toString().contains("/" + SaveJournal.DIRECTORY + "/")) {
                    fail[0] = false;
                    throw new IOException("disk full"); // the first write the save stages
                }
                return super.createOutputStream(uri, options);
            }
        });
        EObject root = session.attachModel(rootId).root();
        EObject first = (EObject) ((List<?>) root.eGet(mm.branches)).get(0);
        mm.setName(first, "Edited");
        Partition partition = session.partitionOf(first);

        assertThrows(UncheckedIOException.class, session::save, "a failure before the commit is reported");
        assertTrue(partition.isDirty(), "and what the save was writing stays changed");
        assertEquals(stored, Files.readString(branch), "nothing stored has changed");
        session.save();
        assertEquals("Edited", branchName(base, rootId), "the next save writes it");
    }

    private Properties marker() throws IOException {
        Properties marker = new Properties();
        try (var in = Files.newInputStream(tmp.resolve(SidecarStore.MARKER))) {
            marker.load(in);
        }
        return marker;
    }

    /** A session whose writes fail when {@code which} says so, beneath the journal. */
    private DefaultPartitionManager failing(URI base, java.util.function.Predicate<String> which) {
        DefaultPartitionManager session = manager(base);
        session.resourceSet().getURIConverter().getURIHandlers().add(0, new FileURIHandlerImpl() {
            @Override
            public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
                if (which.test(uri.lastSegment())) {
                    throw new IOException("disk full");
                }
                return super.createOutputStream(uri, options);
            }
        });
        return session;
    }

    private void rename(DefaultPartitionManager session, String rootId, String name) {
        EObject root = session.attachModel(rootId).root();
        mm.setName((EObject) ((List<?>) root.eGet(mm.branches)).get(0), name);
    }

    @Test
    void aSavedStoreIsMarkedSoThatVersionsBeforeTheJournalRefuseIt() throws IOException {
        saved(URI.createFileURI(tmp.toString()));
        assertEquals(SidecarStore.JOURNALED_XMI, marker().getProperty("format"),
                "a format 2.0 to 2.3 do not know, so they cannot open the store and miss a journal");
    }

    @Test
    void aStoreAnEarlierVersionMarkedIsMarkedAgainByItsFirstSave() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = saved(base);
        Properties earlier = new Properties();
        earlier.setProperty("format", "xmi");
        earlier.setProperty("model", marker().getProperty("model"));
        try (var out = Files.newOutputStream(tmp.resolve(SidecarStore.MARKER))) {
            earlier.store(out, null);
        }

        DefaultPartitionManager session = manager(base);
        rename(session, rootId, "Edited");
        assertEquals("xmi", marker().getProperty("format"), "opening and editing change nothing");
        session.save();
        assertEquals(SidecarStore.JOURNALED_XMI, marker().getProperty("format"));
        assertEquals("Edited", branchName(base, rootId));
    }

    @Test
    void theMarkerIsInPlaceBeforeAJournalIsCommitted() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = saved(base);
        Files.delete(tmp.resolve(SidecarStore.MARKER));
        Path branch = branchFile(base, rootId);
        String stored = Files.readString(branch);

        DefaultPartitionManager session = failing(base, name -> name.endsWith(".journal"));
        rename(session, rootId, "Edited");
        assertThrows(UncheckedIOException.class, session::save, "the commit failed");
        assertEquals(SidecarStore.JOURNALED_XMI, marker().getProperty("format"), "but the marker was written first");
        assertEquals(stored, Files.readString(branch), "and nothing else is stored");
    }

    @Test
    void aMarkerThatCannotBeWrittenFailsTheSaveBeforeItsCommit() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = saved(base);
        Files.delete(tmp.resolve(SidecarStore.MARKER));
        Path branch = branchFile(base, rootId);
        String stored = Files.readString(branch);
        boolean[] fail = {true};

        DefaultPartitionManager session = failing(base, name -> fail[0] && name.equals(SidecarStore.MARKER));
        rename(session, rootId, "Edited");
        assertThrows(UncheckedIOException.class, session::save);
        assertEquals(stored, Files.readString(branch), "nothing stored has changed");
        assertFalse(Files.exists(tmp.resolve(SidecarStore.MARKER)));
        try (Stream<Path> left = Files.list(journalDirectory())) {
            assertEquals(List.of(), left.toList(), "no journal was committed, and what was staged is gone");
        }

        fail[0] = false;
        session.save();
        assertEquals(SidecarStore.JOURNALED_XMI, marker().getProperty("format"));
        assertEquals("Edited", branchName(base, rootId), "the next save writes it");
    }

    @Test
    void stagedFilesWithNoJournalAreDiscarded() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = saved(base);
        Files.createDirectories(journalDirectory());
        Files.writeString(journalDirectory().resolve("s2.0.staged"), "<partial/>");

        assertEquals("Original", branchName(base, rootId));
        assertTrue(Files.notExists(journalDirectory().resolve("s2.0.staged")));
    }
}
