// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.URIHandler;

/**
 * Passes a request from one of Tessera's URI handlers to the next, and stops a loop. Tessera's save journal and
 * pending-delete guard put themselves first among the converter's handlers and pass what they don't serve to the
 * first other handler that can. An application handler that passes requests on the same way, to the first handler
 * other than itself, passes them back: each picks the other until the stack overflows. This turns that loop into
 * an error that names the handler and says what to change (§13.3).
 */
final class HandlerChain {

    /** A request one of the calls below is passing on, on this thread: the handler and the URI. */
    private static final ThreadLocal<Set<List<Object>>> PASSING = ThreadLocal.withInitial(HashSet::new);

    /** A request passed on to {@code next}. */
    @FunctionalInterface
    interface Call<T, X extends Exception> {
        T to(URIHandler next) throws X;
    }

    private HandlerChain() {
    }

    /**
     * Pass {@code uri}'s request from {@code from} to {@code next}. Fails with an {@link IllegalStateException}
     * if the request comes back to {@code from} for the same URI while it is being passed on.
     */
    static <T, X extends Exception> T pass(URIHandler from, URI uri, URIHandler next, Call<T, X> call) throws X {
        List<Object> request = List.of(new Identity(from), uri);
        Set<List<Object>> passing = PASSING.get();
        if (!passing.add(request)) {
            throw new IllegalStateException("URI handler loop on " + uri + ": " + next.getClass().getName()
                    + " passed the request back to Tessera's " + from.getClass().getSimpleName() + ". A URI handler"
                    + " that passes requests on must pass them to the handlers after itself in"
                    + " URIConverter.getURIHandlers(), not to the first handler other than itself: Tessera puts its"
                    + " own handlers first, and they pass on to the handlers after them.");
        }
        try {
            return call.to(next);
        } finally {
            passing.remove(request);
        }
    }

    /** A handler compared by identity, whatever its {@code equals}. */
    private record Identity(Object handler) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Identity identity && identity.handler == handler;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(handler);
        }
    }
}
