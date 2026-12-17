// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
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
 * A failed delete deletes nothing. It can fail a read instead ({@code FAULT_READ}, {@link #armRead}): the n-th read of
 * a partition file or a sidecar shard, as stored, throws before any byte is read. The failure is an
 * {@link InjectedFault}, an {@code IOException}, as a real one
 * is; whatever wraps it on the way out, {@link #causedBy} finds it. The injector fires once, then disarms.
 */
final class FaultInjector {

    /** An injected storage failure. */
    static class InjectedFault extends IOException {
        private static final long serialVersionUID = 1L;

        InjectedFault(String what) {
            super("injected failure: " + what);
        }
    }

    /**
     * An injected read failure ({@code FAULT_READ}): a partition's or a sidecar shard's bytes could not be read, as
     * when a disk or the network fails. Nothing is written.
     */
    static final class InjectedReadFault extends InjectedFault {
        private static final long serialVersionUID = 1L;

        InjectedReadFault(String what) {
            super(what);
        }
    }

    /** Writes and deletes left until the armed one, which fails; 0 when disarmed. */
    private int countdown;
    private long seen;
    /** Reads left until the armed one, which fails; 0 when disarmed. */
    private int readCountdown;
    /** While the harness observes ({@link #unobserved}): reads and writes neither count nor fail. */
    private boolean observing;
    private long readsSeen;
    private long readsFailed;
    private long writesFailed;

    /** Run after each of Tessera's writes and deletes that succeeds ({@link #afterEachWrite}); {@code null}: none. */
    private Runnable afterWrite;

    /**
     * Run {@code hook} after each write and delete of Tessera's that succeeds, once its bytes are stored: the point a
     * crash could stop at. Not after the harness's own ({@link #unobserved}), nor after the one that fails. The hook
     * runs unobserved, so what it reads neither counts nor fails. {@code null} removes it.
     */
    void afterEachWrite(Runnable hook) {
        afterWrite = hook;
    }

    /** A write or delete has succeeded: run the hook. */
    private void written() {
        if (afterWrite != null && !observing) {
            unobserved(() -> {
                afterWrite.run();
                return null;
            });
        }
    }

    /** Fail the {@code nth} write or delete from now (1 is the next). */
    void arm(int nth) {
        if (nth < 1) {
            throw new IllegalArgumentException("nth must be at least 1: " + nth);
        }
        countdown = nth;
    }

    void disarm() {
        countdown = 0;
        readCountdown = 0;
    }

    /** Fail the {@code nth} read from now (1 is the next): of a partition file or a sidecar shard, as stored. */
    void armRead(int nth) {
        if (nth < 1) {
            throw new IllegalArgumentException("nth must be at least 1: " + nth);
        }
        readCountdown = nth;
    }

    void disarmRead() {
        readCountdown = 0;
    }

    /**
     * Run the harness's own reads of Tessera's state: they neither count nor fail, and what is armed stays armed for
     * Tessera's next operation. An observer's read is not what a fault is aimed at: an invariant check that reads a
     * sidecar shard a trim dropped would otherwise take the failure meant for the operation after it.
     */
    <T> T unobserved(java.util.function.Supplier<T> body) {
        boolean was = observing;
        observing = true;
        try {
            return body.get();
        } finally {
            observing = was;
        }
    }

    /** Every read so far, armed or not. */
    long readsSeen() {
        return readsSeen;
    }

    /** Count one read: whether it is the one to fail. Disarms once it fires. */
    private boolean readFailsNow() {
        if (observing) {
            return false;
        }
        readsSeen++;
        if (readCountdown == 0) {
            return false;
        }
        readCountdown--;
        if (readCountdown == 0) {
            readsFailed++;
            return true;
        }
        return false;
    }

    /** The reads failed so far. */
    long readsFailed() {
        return readsFailed;
    }

    /** The writes and deletes failed so far. */
    long writesFailed() {
        return writesFailed;
    }

    /** Every write and delete so far, armed or not: how many storage operations something made. */
    long seen() {
        return seen;
    }

    /** Count one write or delete: whether it is the one to fail. Disarms once it fires. */
    private boolean failsNow() {
        if (observing) {
            return false;
        }
        seen++;
        if (countdown == 0) {
            return false;
        }
        countdown--;
        if (countdown == 0) {
            writesFailed++;
            return true;
        }
        return false;
    }

    /** Whether {@code thrown}, or anything that caused it, is an injected read failure. */
    static boolean causedByRead(Throwable thrown) {
        for (Throwable t = thrown; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof InjectedReadFault) {
                return true;
            }
        }
        return false;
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

    /** A file URI handler that reads, writes and deletes as EMF's does, but fails the armed one. Put it first. */
    FileURIHandlerImpl fileHandler() {
        return new FileURIHandlerImpl() {
            @Override
            public InputStream createInputStream(URI uri, Map<?, ?> options) throws IOException {
                if (readFailsNow()) {
                    throw new InjectedReadFault("read of " + uri);
                }
                return super.createInputStream(uri, options);
            }

            @Override
            public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
                OutputStream file = super.createOutputStream(uri, options);
                if (!failsNow()) {
                    return new java.io.FilterOutputStream(file) {
                        private boolean closed;

                        @Override
                        public void write(byte[] b, int off, int len) throws IOException {
                            out.write(b, off, len);
                        }

                        @Override
                        public void close() throws IOException {
                            if (closed) {
                                return;
                            }
                            closed = true;
                            super.close();
                            written(); // the file is whole now
                        }
                    };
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
                written();
            }
        };
    }

    /** {@code delegate}, but a failed PUT or DELETE changes nothing, and a failed GET reads nothing. */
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
                if (readFailsNow()) {
                    throw new UncheckedIOException(new InjectedReadFault("GET " + key));
                }
                return delegate.get(key);
            }

            @Override
            public String put(String key, byte[] content, Precondition precondition) {
                if (failsNow()) {
                    throw new UncheckedIOException(new InjectedFault("PUT " + key));
                }
                String etag = delegate.put(key, content, precondition);
                written();
                return etag;
            }

            @Override
            public void delete(String key) {
                if (failsNow()) {
                    throw new UncheckedIOException(new InjectedFault("DELETE " + key));
                }
                delegate.delete(key);
                written();
            }

            @Override
            public List<String> list(String prefix) {
                return delegate.list(prefix);
            }
        };
    }
}
