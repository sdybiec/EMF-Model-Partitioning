// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;

/**
 * Counts the files and bytes a resource set writes, and the files it deletes, through a
 * {@code URIHandler} added at the front of its {@code URIConverter} (docs/research/experiment-plan.md,
 * "Measurement methods", I/O). Every mode's writes pass through it: the monolith's save, the
 * hand-split's, and Tessera's partitions and sidecars (the partition catalog and the reverse-reference
 * index shards), which Tessera writes and deletes through the same converter. Installed from outside,
 * so no mode changes.
 *
 * <p>Writes are split by kind: <em>model files</em> ({@code .xmi}, the only files the monolith and the
 * hand-split write) and <em>sidecar files</em> (everything else: Tessera's catalog and index shards).
 * Tessera's local configuration writes no manifest: its manifest commit is not wired into
 * {@code DefaultPartitionManager}, so there is none to count.
 */
final class IoCounter extends FileURIHandlerImpl {

    private long filesWritten;
    private long bytesWritten;
    private long sidecarFilesWritten;
    private long sidecarBytesWritten;
    private long filesDeleted;

    /** Count {@code resourceSet}'s file writes and deletes from now on. */
    static IoCounter install(ResourceSet resourceSet) {
        IoCounter counter = new IoCounter();
        resourceSet.getURIConverter().getURIHandlers().add(0, counter);
        return counter;
    }

    @Override
    public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
        boolean sidecar = !"xmi".equals(uri.fileExtension());
        filesWritten++;
        if (sidecar) {
            sidecarFilesWritten++;
        }
        return new FilterOutputStream(super.createOutputStream(uri, options)) {
            @Override
            public void write(int b) throws IOException {
                out.write(b);
                count(1);
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                out.write(b, off, len);
                count(len);
            }

            private void count(long bytes) {
                bytesWritten += bytes;
                if (sidecar) {
                    sidecarBytesWritten += bytes;
                }
            }
        };
    }

    @Override
    public void delete(URI uri, Map<?, ?> options) throws IOException {
        super.delete(uri, options);
        filesDeleted++;
    }

    /** Start counting afresh. */
    void reset() {
        filesWritten = 0;
        bytesWritten = 0;
        sidecarFilesWritten = 0;
        sidecarBytesWritten = 0;
        filesDeleted = 0;
    }

    /** Files written, of every kind. */
    long filesWritten() {
        return filesWritten;
    }

    /** Bytes written, of every kind. */
    long bytesWritten() {
        return bytesWritten;
    }

    /** Files written that are not model files: Tessera's sidecars. */
    long sidecarFilesWritten() {
        return sidecarFilesWritten;
    }

    long sidecarBytesWritten() {
        return sidecarBytesWritten;
    }

    long filesDeleted() {
        return filesDeleted;
    }
}
