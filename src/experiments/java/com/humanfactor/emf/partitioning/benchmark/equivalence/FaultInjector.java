// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;

import com.humanfactor.emf.partitioning.store.S3Api;

/**
 * Fails one of Tessera's storage writes on demand: the equivalence property's {@code FAULT} operation arms it for
 * the n-th write or delete from then on, whichever operation makes it (a save, the save that ends an operation to
 * evict, a merge deleting a partition). Every write Tessera makes goes through one of two places, so the injector
 * sits in both:
 * <ul>
 *   <li>on files, the resource set's URI converter, for partition files and sidecar shards alike: a failed write
 *       is <em>torn</em>, half its bytes reach the file before it fails, as when a disk fills or a process is
 *       killed mid-write;</li>
 *   <li>on the object store, the S3 API: a failed PUT writes nothing, as S3's writes are atomic.</li>
 * </ul>
 * A failed delete deletes nothing. The failure is an {@link InjectedFault}, an {@code IOException}, as a real one
 * is; whatever wraps it on the way out, {@link #causedBy} finds it. The injector fires once, then disarms.
 */
final class FaultInjector {

    /** An injected storage failure. */
    static final class InjectedFault extends IOException {
        private static final long serialVersionUID = 1L;

        InjectedFault(String what) {
            super("injected failure: " + what);
        }
    }

    /** Writes and deletes left until the armed one, which fails; 0 when disarmed. */
    private int countdown;
    private long seen;

    /** Fail the {@code nth} write or delete from now (1 is the next). */
    void arm(int nth) {
        if (nth < 1) {
            throw new IllegalArgumentException("nth must be at least 1: " + nth);
        }
        countdown = nth;
    }

    void disarm() {
        countdown = 0;
    }

    /** Every write and delete so far, armed or not: how many storage operations something made. */
    long seen() {
        return seen;
    }

    /** Count one write or delete: whether it is the one to fail. Disarms once it fires. */
    private boolean failsNow() {
        seen++;
        if (countdown == 0) {
            return false;
        }
        countdown--;
        return countdown == 0;
    }

    /** Whether {@code thrown}, or anything that caused it, is an injected failure. */
    static boolean causedBy(Throwable thrown) {
        for (Throwable t = thrown; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof InjectedFault) {
                return true;
            }
        }
        return false;
    }

    /** A file URI handler that writes and deletes as EMF's does, but fails the armed one. Put it first. */
    FileURIHandlerImpl fileHandler() {
        return new FileURIHandlerImpl() {
            @Override
            public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
                OutputStream file = super.createOutputStream(uri, options);
                if (!failsNow()) {
                    return file;
                }
                return new ByteArrayOutputStream() {
                    private boolean closed;

                    @Override
                    public void close() throws IOException {
                        if (closed) {
                            return;
                        }
                        closed = true;
                        byte[] all = toByteArray();
                        try (file) {
                            file.write(all, 0, all.length / 2); // torn: the first half reaches the file
                        }
                        throw new InjectedFault("torn write of " + uri);
                    }
                };
            }

            @Override
            public void delete(URI uri, Map<?, ?> options) throws IOException {
                if (failsNow()) {
                    throw new InjectedFault("delete of " + uri);
                }
                super.delete(uri, options);
            }
        };
    }

    /** {@code delegate}, but a failed PUT or DELETE changes nothing. */
    S3Api s3(S3Api delegate) {
        return new S3Api() {
            @Override
            public String bucket() {
                return delegate.bucket();
            }

            @Override
            public Optional<String> head(String key) {
                return delegate.head(key);
            }

            @Override
            public byte[] get(String key) {
                return delegate.get(key);
            }

            @Override
            public String put(String key, byte[] content, Precondition precondition) {
                if (failsNow()) {
                    throw new UncheckedIOException(new InjectedFault("PUT " + key));
                }
                return delegate.put(key, content, precondition);
            }

            @Override
            public void delete(String key) {
                if (failsNow()) {
                    throw new UncheckedIOException(new InjectedFault("DELETE " + key));
                }
                delegate.delete(key);
            }

            @Override
            public List<String> list(String prefix) {
                return delegate.list(prefix);
            }
        };
    }
}
