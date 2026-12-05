// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.URIConverter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;
import com.humanfactor.emf.partitioning.store.InMemoryS3Api;
import com.humanfactor.emf.partitioning.store.S3PartitionStore;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * A merge deletes the merged partition's stored copy at the save, after the save has written the partition that took
 * in its content (docs/research/experiment-plan.md, finding 39). It deleted it at once: until the save, the store held
 * the content nowhere, so another session read the branch empty, and a crash in between lost it. Two-session
 * interleaving in the equivalence property found it.
 *
 * <p>The model: a library with branches A and B, a partition each, one book each.
 *
 * <p>Since 2.0 a split and a merge save (docs/adr/0012-split-and-merge-save.md). The unsaved cut these tests start
 * from is the one a split or a merge leaves when its own save fails; {@code promoteUnsaved} and {@code inlineUnsaved}
 * make it directly.
 */
class MergeDeleteTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void untilTheSaveTheStoredModelIsTheLastSavedOneWhole() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        Path file = fileOf(a);

        session.inlineUnsaved(a);
        assertEquals(null, session.partitionById(a.id()), "the merged partition is gone from the model");
        assertTrue(Files.exists(file), "its stored copy stays until the save");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
        EObject other = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals("A", mm.getName(book(other, 0)), "another session, or a reopen after a crash, reads it whole");

        session.save();
        assertFalse(Files.exists(file), "the save deleted it, after writing its content where it is now");
        EObject again = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals("A", mm.getName(book(again, 0)), "and the model reads back whole");
        assertEquals(2, partitionFiles(base), "the root's and B's partitions are left");
    }

    @Test
    void aSaveThatFailsBeforeItsWritesLeavesTheStoredModelWhole() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        session.inlineUnsaved(a);
        // The session goes no further: a crash before the save, or a save that failed at its first write.

        EObject reopened = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals("A", mm.getName(book(reopened, 0)), "the branch is not lost");
        assertEquals(1, mm.many(mm.many(mm.many(reopened, mm.branches).get(0), mm.shelves).get(0), mm.books).size());
    }

    @Test
    void thisSessionSeesNoStoredCopyOfThePartitionItMerged() throws Exception {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        URI uri = a.resource().getURI();
        URIConverter converter = session.resourceSet().getURIConverter();

        session.inlineUnsaved(a);
        assertFalse(converter.exists(uri, null), "to this session, the merged partition's copy does not exist");
        assertThrows(FileNotFoundException.class, () -> converter.createInputStream(uri, null),
                "and it cannot load it, through a reference that still names it");
        assertEquals("A", mm.getName(book(root, 0)), "its content is where the merge put it");
    }

    @Test
    void releasingTheModelKeepsTheStoredCopyOfAnUnsavedMerge() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        Path file = fileOf(a);
        session.inlineUnsaved(a);

        session.releaseModel(session.partitionById(rootId)); // drops the unsaved merge
        session.save();
        assertTrue(Files.exists(file), "the stored model still needs it");
        EObject again = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals("A", mm.getName(book(again, 0)));
    }

    @Test
    void deletingTheModelDeletesTheStoredCopyOfAnUnsavedMerge() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        session.inlineUnsaved(session.partitionOf(book(root, 0)));

        session.deleteModel(session.partitionById(rootId));
        assertEquals(0, partitionFiles(base), "no partition file is left, the merged one's included");
    }

    /**
     * A delete is one plan, made to every record, and to this model's only: two models share the store and its
     * sidecars, and the one deleted has a partition of each kind a delete takes out: loaded (its root), merged and
     * not yet saved (A, whose stored copy is left for the save), and known only from the catalog (B, never loaded).
     */
    @Test
    void deletingAModelTakesOutEachKindOfItsPartitionsAndLeavesAnotherModelWhole() {
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        String deletedRoot = persist(builder, base);
        String keptRoot = persist(builder, base, "kept.xmi");
        long keptFiles = partitionFiles(base) / 2;

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(deletedRoot).root();
        String modelId = ((DefaultPartition) session.partitionById(deletedRoot)).modelId();
        session.inlineUnsaved(session.partitionOf(book(root, 0)));
        assertTrue(session.catalog.partitionsOf(modelId).size() > session.membersOf(modelId).size(),
                "B is known only from the catalog");

        session.deleteModel(session.partitionById(deletedRoot));
        assertEquals(List.of(), session.membersOf(modelId), "none of its partitions is registered");
        assertEquals(keptFiles, partitionFiles(base), "only the other model's partitions are stored");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 100));

        DefaultPartitionManager fresh = LibraryManagers.branchFragmenting(base, mm);
        assertTrue(fresh.catalog.partitionsOf(modelId).isEmpty(), "the stored catalog has none of its partitions");
        EObject kept = fresh.attachModel(keptRoot).root();
        assertEquals(List.of("A", "B"), List.of(mm.getName(book(kept, 0)), mm.getName(book(kept, 1))));
        assertEquals(List.of(), PartitionInvariants.atRest(fresh, 100));
    }

    /**
     * Another session commits to the partition this session merged, which it can, as its stored copy is still there.
     * The save would delete that commit with the copy: it must conflict instead, as a write over it would, and write
     * and delete nothing.
     */
    @Test
    void aSaveConflictsWhenAnotherSessionChangedThePartitionItMerged() {
        URI base = URI.createURI("s3://tessera/models/lib");
        InMemoryS3Api bucket = new InMemoryS3Api("tessera");
        String rootId = persist(overStore(base, bucket), base);
        DefaultPartitionManager session = overStore(base, bucket);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        String aKey = a.resource().getURI().path().substring(1);
        String rootKey = session.partitionById(rootId).resource().getURI().path().substring(1);
        session.inlineUnsaved(a);

        DefaultPartitionManager other = overStore(base, bucket);
        EObject otherRoot = other.attachModel(rootId).root();
        mm.setName(book(otherRoot, 0), "edited elsewhere");
        other.save();
        byte[] committed = bucket.get(aKey);
        byte[] rootBefore = bucket.get(rootKey);

        assertThrows(ConflictException.class, session::save);
        assertArrayEquals(committed, bucket.get(aKey), "the other session's commit is still there");
        assertArrayEquals(rootBefore, bucket.get(rootKey), "and nothing was written");
        EObject reopened = overStore(base, bucket).attachModel(rootId).root();
        assertEquals("edited elsewhere", mm.getName(book(reopened, 0)));
    }

    /**
     * A merge, a split of the same object, which makes the same partition again, and its removal, all before the
     * save: the stored copy is still the one the merge saw, so the save deletes it without a conflict.
     */
    @Test
    void aPartitionMergedMadeAgainAndRemovedBeforeTheSaveIsDeletedWithoutAConflict() {
        URI base = URI.createURI("s3://tessera/models/lib");
        InMemoryS3Api bucket = new InMemoryS3Api("tessera");
        String rootId = persist(overStore(base, bucket), base);
        DefaultPartitionManager session = overStore(base, bucket);
        EObject root = session.attachModel(rootId).root();
        EObject branch = mm.many(root, mm.branches).get(0);
        Partition a = session.partitionOf(branch);
        String aKey = a.resource().getURI().path().substring(1);

        session.inlineUnsaved(a);
        assertEquals(a.id(), session.promoteUnsaved(branch).id(), "the same partition, made again");
        mm.many(root, mm.branches).remove(branch);
        session.save();

        assertFalse(bucket.head(aKey).isPresent(), "the save deleted its stored copy");
        EObject reopened = overStore(base, bucket).attachModel(rootId).root();
        assertEquals(1, mm.many(reopened, mm.branches).size(), "and the model reads back without the branch");
    }

    private String persist(URI base) {
        return persist(LibraryManagers.branchFragmenting(base, mm), base);
    }

    private String persist(DefaultPartitionManager builder, URI base) {
        return persist(builder, base, "monolith.xmi");
    }

    private String persist(DefaultPartitionManager builder, URI base, String monolith) {
        Resource mono = builder.resourceSet().createResource(base.appendSegment(monolith));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < 2; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            EObject book = mm.create(mm.book);
            mm.setName(book, String.valueOf((char) ('A' + i)));
            mm.add(shelf, mm.books, book);
        }
        mono.getContents().add(library);
        String rootId = builder.partition(mono).id();
        builder.save();
        return rootId;
    }

    private DefaultPartitionManager overStore(URI base, InMemoryS3Api bucket) {
        DefaultPartitionManager manager = LibraryManagers.branchFragmenting(base, mm);
        manager.installStore(new S3PartitionStore(bucket));
        return manager;
    }

    private EObject book(EObject root, int branch) {
        EObject shelf = mm.many(mm.many(root, mm.branches).get(branch), mm.shelves).get(0);
        return mm.many(shelf, mm.books).get(0);
    }

    private static Path fileOf(Partition partition) {
        return Path.of(partition.resource().getURI().toFileString());
    }

    /** The partition files under {@code base}, matched by path element, so that it holds with any separator. */
    private static long partitionFiles(URI base) {
        Path root = Path.of(base.toFileString());
        try (var files = Files.walk(root)) {
            return files.filter(path -> path.getFileName().toString().endsWith(".xmi")
                    && inPartitionsDirectory(root.relativize(path))).count();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static boolean inPartitionsDirectory(Path relative) {
        for (Path element : relative) {
            if (element.toString().equals("partitions")) {
                return true;
            }
        }
        return false;
    }
}
