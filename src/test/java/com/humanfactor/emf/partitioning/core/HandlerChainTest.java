// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.URIConverter;
import org.eclipse.emf.ecore.resource.URIHandler;
import org.eclipse.emf.ecore.resource.impl.URIHandlerImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * An application's URI handler beside Tessera's (§13.3). Tessera's save journal and pending-delete guard put
 * themselves first and pass what they don't serve to the first other handler that can. An application handler that
 * passes requests on to the first handler other than itself sends them back, and the two used to call each other
 * until the stack overflowed; Bindery's handler for reading older documents did. Now the loop is an error that names
 * the handler, and a handler that passes on to the handlers after itself works.
 */
class HandlerChainTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void aHandlerThatPassesBackToTheJournalFailsWithAnErrorNamingIt() {
        DefaultPartitionManager manager = savedModel();
        URIConverter converter = manager.resourceSet().getURIConverter();
        converter.getURIHandlers().add(0, new PassesToFirstOther(converter));
        manager.journal.begin(); // the journal goes first, as in a save
        URI root = rootFile(manager);
        IllegalStateException loop = assertThrows(IllegalStateException.class, () -> converter.exists(root, Map.of()));
        assertTrue(loop.getMessage().contains(PassesToFirstOther.class.getName()), loop.getMessage());
        assertTrue(loop.getMessage().contains("handlers after itself"), loop.getMessage());
    }

    @Test
    void aHandlerThatPassesToTheHandlersAfterItselfReadsThroughTheJournal() throws IOException {
        DefaultPartitionManager manager = savedModel();
        URIConverter converter = manager.resourceSet().getURIConverter();
        PassesToNext handler = new PassesToNext(converter);
        converter.getURIHandlers().add(0, handler);
        manager.journal.begin();
        URI root = rootFile(manager);
        assertTrue(converter.exists(root, Map.of()));
        try (InputStream in = converter.createInputStream(root)) {
            assertTrue(in.readAllBytes().length > 0);
        }
        assertEquals(2, handler.passed, "exists and the read went through the application's handler once each");
    }

    private DefaultPartitionManager savedModel() {
        DefaultPartitionManager manager = new DefaultPartitionManager(URI.createFileURI(tmp.toString()));
        manager.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        manager.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        Resource mono = manager.resourceSet().createResource(URI.createFileURI(tmp.toString()).appendSegment("m.xmi"));
        EObject library = mm.create(mm.library);
        mm.add(library, mm.branches, mm.create(mm.branch));
        mono.getContents().add(library);
        rootId = manager.partition(mono).id();
        manager.save();
        return manager;
    }

    private String rootId;

    private URI rootFile(DefaultPartitionManager manager) {
        return new DefaultPartitionUriResolver(URI.createFileURI(tmp.toString())).partitionResourceUri(rootId);
    }

    /** Passes every request to the first handler other than itself: the idiom that loops. */
    private static final class PassesToFirstOther extends URIHandlerImpl {
        private final URIConverter converter;

        PassesToFirstOther(URIConverter converter) {
            this.converter = converter;
        }

        @Override
        public boolean canHandle(URI uri) {
            return uri.isFile();
        }

        private URIHandler next(URI uri) {
            for (URIHandler handler : converter.getURIHandlers()) {
                if (handler != this && handler.canHandle(uri)) {
                    return handler;
                }
            }
            throw new IllegalStateException("no handler for " + uri);
        }

        @Override
        public boolean exists(URI uri, Map<?, ?> options) {
            return next(uri).exists(uri, options);
        }
    }

    /** Passes every request to the first handler after itself that can serve it. */
    private static final class PassesToNext extends URIHandlerImpl {
        private final URIConverter converter;
        int passed;

        PassesToNext(URIConverter converter) {
            this.converter = converter;
        }

        @Override
        public boolean canHandle(URI uri) {
            return uri.isFile();
        }

        private URIHandler next(URI uri) {
            List<URIHandler> handlers = converter.getURIHandlers();
            for (int i = handlers.indexOf(this) + 1; i < handlers.size(); i++) {
                if (handlers.get(i).canHandle(uri)) {
                    passed++;
                    return handlers.get(i);
                }
            }
            throw new IllegalStateException("no handler for " + uri);
        }

        @Override
        public boolean exists(URI uri, Map<?, ?> options) {
            return next(uri).exists(uri, options);
        }

        @Override
        public InputStream createInputStream(URI uri, Map<?, ?> options) throws IOException {
            return next(uri).createInputStream(uri, options);
        }
    }
}
