// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * A partition that cannot be read (docs/research/experiment-plan.md, finding 48). EMF hides it: it marks the
 * resource loaded and empty, and its proxy resolution gives back the proxy, so navigation goes on through it and
 * nothing reads the partition again. Tessera reports it, as a {@link PartitionReadException}, as the operation in
 * which it happened closes, and puts the partition back to unloaded, so that the operation can be made again.
 *
 * <p>The model: a library with branches A and B, a partition each, one book each.
 */
class PartitionReadFailureTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;
    private DefaultPartitionManager session;
    private EObject root;
    private final AtomicBoolean failNextPartitionRead = new AtomicBoolean();

    @BeforeEach
    void persistModel() {
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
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
        rootId = builder.partition(mono).id();
        builder.save();

        session = failingReads(LibraryManagers.branchFragmenting(base, mm));
        root = session.attachModel(rootId).root();
    }

    /** {@code manager}, with its next partition read failing once {@link #failNextPartitionRead} is set. */
    private DefaultPartitionManager failingReads(DefaultPartitionManager manager) {
        manager.resourceSet().getURIConverter().getURIHandlers().add(0, new FileURIHandlerImpl() {
            @Override
            public InputStream createInputStream(URI uri, Map<?, ?> options) throws IOException {
                if (uri.lastSegment().endsWith(".xmi") && failNextPartitionRead.getAndSet(false)) {
                    throw new IOException("injected: the read of " + uri.lastSegment() + " failed");
                }
                return super.createInputStream(uri, options);
            }
        });
        return manager;
    }

    @Test
    void aLazyLoadThatFailsIsReportedAsTheOperationCloses() {
        failNextPartitionRead.set(true);
        EObject[] branch = new EObject[1];
        PartitionReadException reported = assertThrows(PartitionReadException.class, () -> {
            try (DefaultEvictionManager.Operation operation = session.operation()) {
                branch[0] = mm.many(root, mm.branches).get(0); // EMF swallows the failure: a proxy comes back
            }
        });

        assertTrue(branch[0].eIsProxy(), "navigation met an unresolved proxy");
        URI proxied = ((InternalEObject) branch[0]).eProxyURI().trimFragment();
        assertEquals(proxied.lastSegment(), reported.partitionUri().lastSegment(), "the report names the partition");
        assertTrue(reported.getCause() instanceof IOException, "and carries the failure");
        Resource resource = session.resourceSet().getResource(proxied, false);
        assertFalse(resource != null && resource.isLoaded(), "the partition is back to unloaded, not loaded empty");
    }

    @Test
    void theOperationSucceedsWhenItIsMadeAgain() {
        failNextPartitionRead.set(true);
        assertThrows(PartitionReadException.class, () -> {
            try (DefaultEvictionManager.Operation operation = session.operation()) {
                mm.many(root, mm.branches).get(0);
            }
        });

        try (DefaultEvictionManager.Operation operation = session.operation()) {
            EObject shelf = mm.many(mm.many(root, mm.branches).get(0), mm.shelves).get(0);
            assertEquals("A", mm.getName(mm.many(shelf, mm.books).get(0)));
        }
        assertEquals("B", mm.getName(mm.many(mm.many(mm.many(root, mm.branches).get(1), mm.shelves).get(0),
                mm.books).get(0)), "and nothing else is affected");
    }

    /**
     * Book A is a partition of its own; in a later session branch A is read, the book still a proxy in it, and the
     * branch removed. The save loads the book's partition to delete it with the branch's, and that read fails: the
     * save fails, and the next one must still delete both. It deleted neither: the save had taken the removal from
     * maintenance before the read failed, and lost it, so the two partitions stayed, detached from their model
     * (finding 62, found by the confirmatory equivalence gate).
     */
    @Test
    void aSaveWhoseReadOfARemovedNestedPartitionFailsKeepsTheRemovalForTheNextSave() {
        String bookPartition;
        String branchPartition;
        try (DefaultEvictionManager.Operation operation = session.operation()) {
            EObject branch = mm.many(root, mm.branches).get(0);
            branchPartition = session.partitionOf(branch).id();
            bookPartition = session.promoteToPartition(mm.many(mm.many(branch, mm.shelves).get(0), mm.books).get(0)).id();
        }
        DefaultPartitionManager later = failingReads(LibraryManagers.branchFragmenting(base, mm));
        EObject laterRoot = later.attachModel(rootId).root();
        try (DefaultEvictionManager.Operation operation = later.operation()) {
            EObject branch = mm.many(laterRoot, mm.branches).get(0); // its book: a proxy
            mm.many(laterRoot, mm.branches).remove(branch);
        }

        failNextPartitionRead.set(true);
        assertThrows(RuntimeException.class, later::save, "the save could not read the book's partition");
        assertEquals(java.util.List.of(), PartitionInvariants.atRest(later, 5), "the removal is still pending");
        later.save();

        assertEquals(1, mm.many(LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root(), mm.branches)
                .size(), "the branch is gone");
        assertFalse(java.nio.file.Files.exists(partitionFile(branchPartition)), "and its partition");
        assertFalse(java.nio.file.Files.exists(partitionFile(bookPartition)), "and its book's");
    }

    private Path partitionFile(String id) {
        return Path.of(new com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver(base)
                .partitionResourceUri(id).toFileString());
    }

    @Test
    void aFailureMetOutsideAnyOperationIsReportedByTheNextOne() {
        failNextPartitionRead.set(true);
        EObject branch = mm.many(root, mm.branches).get(0);
        assertTrue(branch.eIsProxy(), "navigation met an unresolved proxy, and no operation was open to report it");

        assertThrows(PartitionReadException.class, session::operation, "the next operation reports it as it opens");
        try (DefaultEvictionManager.Operation operation = session.operation()) {
            assertFalse(mm.many(root, mm.branches).get(0).eIsProxy(), "and the one after reads the partition");
        }
    }
}
