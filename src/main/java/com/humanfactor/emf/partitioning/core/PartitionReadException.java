// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.io.IOException;
import java.io.UncheckedIOException;

import org.eclipse.emf.common.util.URI;

/**
 * A partition's stored copy could not be read: its file, or its object in the store, failed to open or to parse.
 *
 * <p>EMF hides such a failure where it happens most: a lazy load, when navigation resolves a proxy, gives back the
 * unresolved proxy, and an edit made through it changes nothing that is saved. So Tessera reports it at the close of
 * the operation in which it happened ({@link DefaultPartitionManager#operation}), and a manager call reports one of
 * its own at once. A read outside any operation is reported as the next one opens.
 *
 * <p>Nothing of Tessera's changed: the partition is as if it had not been loaded, and the next access reads it
 * again. Retry the operation, re-navigating from a live root. Under EMF Transaction, the command in which the read
 * failed is rolled back, and the {@code RollbackException} is suppressed in this one. Under plain access, an edit is
 * not atomic: what the operation made before the read stands, as in plain EMF.
 */
public class PartitionReadException extends UncheckedIOException {

    private static final long serialVersionUID = 1L;

    private final transient URI partitionUri;

    /** That the partition stored at {@code partitionUri} could not be read, for {@code cause}. */
    public PartitionReadException(URI partitionUri, IOException cause) {
        super("partition " + partitionUri + " could not be read: what navigated to it saw an unresolved proxy in its"
                + " place, and an edit made through that proxy is lost. Nothing else changed, and the next access"
                + " reads it again: retry the operation, re-navigating from a live root", cause);
        this.partitionUri = partitionUri;
    }

    /** Where the partition that could not be read is stored. */
    public URI partitionUri() {
        return partitionUri;
    }
}
