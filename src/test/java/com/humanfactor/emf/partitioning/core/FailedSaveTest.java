// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.store.InMemoryS3Api;
import com.humanfactor.emf.partitioning.store.S3Api;
import com.humanfactor.emf.partitioning.store.S3PartitionStore;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * A save whose write fails in place, after its journal is committed (ADR 0018), stands: it returns, the session reads
 * what it saved, and the next save, or the next open, finishes the writes. Before 2.4.0 these failures were reported,
 * and the partitions kept dirty, which is what the tests asserted; a failure before the commit still is
 * ({@link SaveJournalTest}).
 *
 * <p>Before the journal: a save whose write fails leaves the partition dirty (spec §6.3, §13.5). EMF marks a resource saved once it has
 * serialized it, before its output stream is closed or its bytes reach the store, so a write that failed after
 * that looked saved: the next save skipped the partition, eviction could unload it, and its changes were lost, or
 * a half-written file read back. The equivalence property's injected storage failures found it.
 *
 * <p>The model: branches A and B, a partition each, one book each.
 *
 * <p>Since 2.0 a split and a merge save (docs/adr/0012-split-and-merge-save.md). The unsaved cut these tests start
 * from is the one a split or a merge leaves when its own save fails; {@code promoteUnsaved} and {@code inlineUnsaved}
 * make it directly.
 */
class FailedSaveTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void aFileWriteThatFailsAtItsCloseLeavesThePartitionDirtyAndTheNextSaveWritesIt() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(LibraryManagers.branchFragmenting(base, mm), base);

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        boolean[] fail = {true};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, new FileURIHandlerImpl() {
            @Override
            public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
                OutputStream file = super.createOutputStream(uri, options);
                if (!fail[0] || !uri.toString().contains("/partitions/")) {
                    return file;
                }
                fail[0] = false;
                return new ByteArrayOutputStream() {
                    @Override
                    public void close() throws IOException {
                        byte[] all = toByteArray();
                        try (file) {
                            file.write(all, 0, all.length / 2); // torn
                        }
                        throw new IOException("disk full");
                    }
                };
            }
        });
        EObject root = session.attachModel(rootId).root();
        mm.setName(book(root, 0), "edited");
        Partition a = session.partitionOf(book(root, 0));

        session.save(); // committed: the torn write in place is finished later
        assertFalse(a.isDirty(), "the save stands");
        assertEquals("edited", mm.getName(book(LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root(), 0)),
                "an open finishes the save, and reads it whole");
        session.save();
    }

    /**
     * A book is split into a partition of its own, and the save tears the new partition's file; the book is merged
     * back. The partition was never saved whole, but its torn file is there, and the next save must delete it: a
     * merge of a partition never saved queues no delete of a copy that was never written (finding 46), and the torn
     * file was left behind. Found by the exhaustive sequences with the refresh operation, which the finding-46 fix
     * came with.
     */
    @Test
    void aTornFileOfAPartitionNeverSavedWholeIsDeletedWhenThePartitionIs() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(LibraryManagers.branchFragmenting(base, mm), base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        String[] tear = {null};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, new FileURIHandlerImpl() {
            @Override
            public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
                OutputStream file = super.createOutputStream(uri, options);
                if (tear[0] == null || !uri.lastSegment().equals(tear[0])) {
                    return file;
                }
                tear[0] = null;
                return new ByteArrayOutputStream() {
                    @Override
                    public void close() throws IOException {
                        byte[] all = toByteArray();
                        try (file) {
                            file.write(all, 0, all.length / 2); // torn
                        }
                        throw new IOException("disk full");
                    }
                };
            }
        });
        EObject root = session.attachModel(rootId).root();
        Partition made = session.promoteUnsaved(book(root, 0));
        Path madeFile = Path.of(made.resource().getURI().toFileString());
        tear[0] = made.resource().getURI().lastSegment();
        session.save(); // committed: the torn write in place is finished by the next save
        assertTrue(Files.exists(madeFile), "the failed write left a torn file");

        session.inlineUnsaved(made);
        session.save();
        assertFalse(Files.exists(madeFile), "the save deleted the torn file with the partition");
        assertEquals(List.of(), PartitionInvariants.saved(session, 5));
        assertEquals("A", mm.getName(book(LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root(), 0)));
    }

    @Test
    void aStorePutThatFailsLeavesThePartitionDirtySoEvictionKeepsItAndTheNextSaveWritesIt() {
        boolean[] fail = {false};
        InMemoryS3Api bucket = new InMemoryS3Api("tessera");
        S3Api s3 = new S3Api() { // the bucket, but a PUT can fail
            @Override
            public String bucket() {
                return bucket.bucket();
            }

            @Override
            public Optional<String> head(String key) {
                return bucket.head(key);
            }

            @Override
            public byte[] get(String key) {
                return bucket.get(key);
            }

            @Override
            public String put(String key, byte[] content, Precondition precondition) {
                if (fail[0] && key.contains("/partitions/")) {
                    fail[0] = false;
                    throw new UncheckedIOException(new IOException("connection reset"));
                }
                return bucket.put(key, content, precondition);
            }

            @Override
            public void delete(String key) {
                bucket.delete(key);
            }

            @Override
            public List<String> list(String prefix) {
                return bucket.list(prefix);
            }
        };
        URI base = URI.createURI("s3://tessera/models/lib");
        String rootId = persist(overStore(base, s3), base);

        DefaultPartitionManager session = overStore(base, s3);
        com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager eviction =
                new com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        mm.setName(book(root, 0), "edited");
        Partition a = session.partitionOf(book(root, 0));

        fail[0] = true;
        session.save(); // committed: the failed PUT is made by the next save
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertEquals("edited", mm.getName(book(root, 0)), "evicted or not, the session reads what it saved");

        session.save();
        assertEquals("edited", mm.getName(book(overStore(base, s3).attachModel(rootId).root(), 0)),
                "the next save wrote it");
    }

    /**
     * A merge deletes the merged partition from the model, and its stored copy at the save, after the writes. When
     * that delete fails, the save has written everything else: the partition stays gone, the stored model reads back
     * whole, and the next save deletes the stored copy.
     */
    @Test
    void aMergeWhoseDeleteFailsAtTheSaveLeavesNoPartitionBehindAndTheNextSaveDeletesItsFile() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(LibraryManagers.branchFragmenting(base, mm), base);

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        boolean[] fail = {true};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, failingDeletes(fail, true));
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        Path file = Path.of(a.resource().getURI().toFileString());

        session.inlineUnsaved(a);
        assertEquals(null, session.partitionById(a.id()), "the merged partition is gone from the model");
        session.save(); // committed: the failed delete is made by the next save
        assertTrue(java.nio.file.Files.exists(file), "its stored copy is still there");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));

        session.save();
        assertTrue(!java.nio.file.Files.exists(file), "the next save deleted it");
        EObject again = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals("A", mm.getName(book(again, 0)), "and the model reads back whole");
    }

    /**
     * A save deletes every partition a removal took out of the model. When the first delete fails, the others are
     * still deleted: stopping left them registered, detached from their model with no removal pending.
     */
    @Test
    void aSaveWhoseFirstDeleteFailsStillDeletesTheOtherRemovedPartitions() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(LibraryManagers.branchFragmenting(base, mm), base);

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        boolean[] fail = {false};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, failingDeletes(fail, true));
        EObject root = session.attachModel(rootId).root();
        EObject branch = mm.many(root, mm.branches).get(0);
        Partition book = session.promoteUnsaved(book(root, 0)); // a partition nested in branch A's
        Partition a = session.partitionOf(branch);
        mm.many(root, mm.branches).remove(branch);

        fail[0] = true;
        session.save(); // committed: the failed delete is made by the next save
        assertEquals(null, session.partitionById(a.id()), "branch A's partition is gone from the model");
        assertEquals(null, session.partitionById(book.id()), "and so is the book's, deleted after the failure");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));

        session.save();
        assertTrue(!java.nio.file.Files.exists(Path.of(a.resource().getURI().toFileString())),
                "the next save deleted branch A's file");
        EObject again = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals(1, mm.many(again, mm.branches).size(), "and the model reads back without branch A");
    }

    /**
     * Deleting a partition empties its sidecar shards, whose files the save deletes. A delete that failed was
     * swallowed, and the file kept the partition's entries: the catalog read back still listed it.
     */
    @Test
    void anEmptiedSidecarShardWhoseDeleteFailsIsDeletedByTheNextSave() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(LibraryManagers.branchFragmenting(base, mm), base);

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        boolean[] fail = {false};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, failingDeletes(fail, false));
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        session.inlineUnsaved(a); // empties A's catalog shard; the save deletes it, and A's partition file

        fail[0] = true;
        session.save(); // committed: the failed shard delete is made by the next save
        session.save();

        PartitionCatalog catalog = new PartitionCatalog(
                new org.eclipse.emf.ecore.resource.impl.ExtensibleURIConverterImpl(), base);
        assertEquals(null, catalog.modelIdOf(a.id()), "the catalog read back no longer lists the merged partition");
    }

    /**
     * A merge leaves the merged partition's stored copy for the save, on the object store, and then the same object
     * is split again, which makes the same partition. The save must delete the stale copy before writing the new one:
     * the store writes a new partition only where it has no copy, and the save conflicted with the stale one. When
     * that delete fails, the save writes nothing, and the next one does it all.
     */
    @Test
    void aPartitionMadeAgainAfterAMergeIsSavedOverTheStaleCopy() {
        boolean[] fail = {false};
        InMemoryS3Api bucket = new InMemoryS3Api("tessera");
        S3Api s3 = new S3Api() { // the bucket, but a DELETE can fail
            @Override
            public String bucket() {
                return bucket.bucket();
            }

            @Override
            public Optional<String> head(String key) {
                return bucket.head(key);
            }

            @Override
            public byte[] get(String key) {
                return bucket.get(key);
            }

            @Override
            public String put(String key, byte[] content, Precondition precondition) {
                return bucket.put(key, content, precondition);
            }

            @Override
            public void delete(String key) {
                if (fail[0] && key.contains("/partitions/")) {
                    fail[0] = false;
                    throw new UncheckedIOException(new IOException("connection reset"));
                }
                bucket.delete(key);
            }

            @Override
            public List<String> list(String prefix) {
                return bucket.list(prefix);
            }
        };
        URI base = URI.createURI("s3://tessera/models/lib");
        String rootId = persist(overStore(base, s3), base);

        DefaultPartitionManager session = overStore(base, s3);
        EObject root = session.attachModel(rootId).root();
        EObject branch = mm.many(root, mm.branches).get(0);
        Partition a = session.partitionOf(branch);
        session.inlineUnsaved(a);
        Partition again = session.promoteUnsaved(branch);
        assertEquals(a.id(), again.id(), "the same partition, made again");

        fail[0] = true;
        session.save(); // committed: the failed delete, and the writes after it, are made by the next save or open
        assertEquals("A", mm.getName(book(overStore(base, s3).attachModel(rootId).root(), 0)),
                "an open finishes the save, and reads the model whole");
        session.save();
        assertEquals("A", mm.getName(book(overStore(base, s3).attachModel(rootId).root(), 0)),
                "the model reads back whole");
    }

    /** A file handler whose next delete fails while {@code fail} is set: of a partition file, or of a sidecar file. */
    private static FileURIHandlerImpl failingDeletes(boolean[] fail, boolean partitions) {
        return new FileURIHandlerImpl() {
            @Override
            public void delete(URI uri, Map<?, ?> options) throws IOException {
                if (fail[0] && uri.toString().contains("/partitions/") == partitions) {
                    fail[0] = false;
                    throw new IOException("permission denied");
                }
                super.delete(uri, options);
            }
        };
    }

    private String persist(DefaultPartitionManager builder, URI base) {
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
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

    private DefaultPartitionManager overStore(URI base, S3Api s3) {
        DefaultPartitionManager m = LibraryManagers.branchFragmenting(base, mm);
        m.installStore(new S3PartitionStore(s3));
        return m;
    }

    private EObject book(EObject root, int branch) {
        List<EObject> branches = mm.many(root, mm.branches);
        return mm.many(mm.many(branches.get(branch), mm.shelves).get(0), mm.books).get(0);
    }
}
