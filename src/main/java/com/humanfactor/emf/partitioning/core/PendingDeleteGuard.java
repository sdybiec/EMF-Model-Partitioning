// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.URIConverter;
import org.eclipse.emf.ecore.resource.URIHandler;

/**
 * Hides the stored copies of deleted partitions from this session until the save deletes them (see
 * {@link PartitionPersistence}). A merge deletes a partition, but its stored copy stays until the save has written the
 * partition that took in its content: the stored model stays whole for other sessions, and for a reopen after a crash.
 * This session must not load that copy meanwhile, through a reference that still names it: to the session it no longer
 * exists. Installed first among the resource set's handlers, ahead of a store's; for any other URI, and for writes and
 * deletes of these, the next handler that can handle the URI does the work.
 */
final class PendingDeleteGuard implements URIHandler {

    private final URIConverter converter;
    private final Set<URI> pending;

    PendingDeleteGuard(URIConverter converter, Set<URI> pending) {
        this.converter = converter;
        this.pending = pending;
    }

    /** Put this guard first among the converter's handlers, where a store installed since may have put its own. */
    void ensureFirst() {
        var handlers = converter.getURIHandlers();
        if (handlers.isEmpty() || handlers.get(0) != this) {
            handlers.remove(this);
            handlers.add(0, this);
        }
    }

    @Override
    public boolean canHandle(URI uri) {
        return pending.contains(uri);
    }

    @Override
    public boolean exists(URI uri, Map<?, ?> options) {
        return false;
    }

    @Override
    public InputStream createInputStream(URI uri, Map<?, ?> options) throws IOException {
        throw new FileNotFoundException(uri + " belongs to a deleted partition; the next save deletes it");
    }

    @Override
    public Map<String, ?> contentDescription(URI uri, Map<?, ?> options) {
        return Map.of();
    }

    @Override
    public Map<String, ?> getAttributes(URI uri, Map<?, ?> options) {
        return Map.of();
    }

    @Override
    public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
        return HandlerChain.pass(this, uri, next(uri), h -> h.createOutputStream(uri, options));
    }

    @Override
    public void delete(URI uri, Map<?, ?> options) throws IOException {
        HandlerChain.pass(this, uri, next(uri), h -> {
            h.delete(uri, options);
            return null;
        });
    }

    @Override
    public void setAttributes(URI uri, Map<String, ?> attributes, Map<?, ?> options) throws IOException {
        HandlerChain.pass(this, uri, next(uri), h -> {
            h.setAttributes(uri, attributes, options);
            return null;
        });
    }

    private URIHandler next(URI uri) {
        for (URIHandler handler : converter.getURIHandlers()) {
            if (handler != this && handler.canHandle(uri)) {
                return handler;
            }
        }
        throw new IllegalStateException("no URI handler for " + uri);
    }
}
