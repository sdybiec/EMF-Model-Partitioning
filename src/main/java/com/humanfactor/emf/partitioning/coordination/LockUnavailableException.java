// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.coordination;

/**
 * Thrown when a lease cannot be acquired within the wait budget, or when a held lease is found
 * to have been lost (expired or stolen after its TTL) on renew (spec §13.5-2).
 */
public class LockUnavailableException extends RuntimeException {

    public LockUnavailableException(String message) {
        super(message);
    }
}
