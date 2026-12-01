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
 * Counts the files and bytes a resource set writes, through a {@code URIHandler} added at the front of
 * its {@code URIConverter} (docs/research/experiment-plan.md, "Measurement methods", I/O). Every mode's
 * writes pass through it: the monolith's save, the hand-split's, and Tessera's partitions and sidecars,
 * which Tessera writes through the same converter. Installed from outside, so no mode changes.
 */
final class IoCounter extends FileURIHandlerImpl {

    private long filesWritten;
    private long bytesWritten;

    /** Count {@code resourceSet}'s file writes from now on. */
    static IoCounter install(ResourceSet resourceSet) {
        IoCounter counter = new IoCounter();
        resourceSet.getURIConverter().getURIHandlers().add(0, counter);
        return counter;
    }

    @Override
    public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
        filesWritten++;
        return new FilterOutputStream(super.createOutputStream(uri, options)) {
            @Override
            public void write(int b) throws IOException {
                out.write(b);
                bytesWritten++;
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                out.write(b, off, len);
                bytesWritten += len;
            }
        };
    }

    /** Start counting afresh. */
    void reset() {
        filesWritten = 0;
        bytesWritten = 0;
    }

    long filesWritten() {
        return filesWritten;
    }

    long bytesWritten() {
        return bytesWritten;
    }
}
