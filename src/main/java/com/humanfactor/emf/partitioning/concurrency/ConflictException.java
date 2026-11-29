// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.concurrency;

/**
 * Thrown when an optimistic save detects that a partition's on-disk version no
 * longer matches the version that was read (spec §10.2). The caller reconciles
 * and retries.
 */
public class ConflictException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ConflictException(String message) {
        super(message);
    }
}
