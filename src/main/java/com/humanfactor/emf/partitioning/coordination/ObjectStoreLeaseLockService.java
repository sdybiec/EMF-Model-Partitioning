// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.coordination;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;
import com.humanfactor.emf.partitioning.store.S3Api;

/**
 * A {@link LeaseLockService} built on the object store itself (spec §13.5-2), using conditional
 * PUT as the coordination primitive — no separate etcd/ZooKeeper/Redis. A lock is one object
 * holding {@code owner / token / expiry}; acquiring a free lock is a create-only PUT
 * ({@code If-None-Match: *}), stealing an expired one is an {@code If-Match} PUT on its ETag, and
 * releasing deletes it. The TTL frees a crashed holder's lock.
 *
 * <p>Because it relies on wall-clock TTLs, hosts should have roughly synchronized clocks (the
 * clock is injectable for testing). For heavy lock traffic a dedicated coordination service is
 * cheaper; this is the zero-extra-infrastructure option that reuses the S3 backend.
 */
public final class ObjectStoreLeaseLockService implements LeaseLockService {

    private final S3Api s3;
    private final String prefix;
    private final String owner;
    private final LongSupplier clockMillis;

    public ObjectStoreLeaseLockService(S3Api s3, String prefix, String owner) {
        this(s3, prefix, owner, System::currentTimeMillis);
    }

    public ObjectStoreLeaseLockService(S3Api s3, String prefix, String owner, LongSupplier clockMillis) {
        this.s3 = Objects.requireNonNull(s3, "s3");
        this.prefix = Objects.requireNonNull(prefix, "prefix").replaceAll("/+$", "") + "/";
        this.owner = Objects.requireNonNull(owner, "owner");
        this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
    }

    @Override
    public Lease acquire(String key, Duration ttl, Duration wait) {
        String lockKey = prefix + key;
        long ttlMillis = ttl.toMillis();
        long deadline = clockMillis.getAsLong() + wait.toMillis();
        while (true) {
            long now = clockMillis.getAsLong();
            Optional<String> etag = s3.head(lockKey);
            if (etag.isEmpty()) {
                String token = owner + "-" + UUID.randomUUID();
                try {
                    String newEtag = s3.put(lockKey, encode(token, now + ttlMillis), S3Api.Precondition.absent());
                    return new StoreLease(lockKey, token, newEtag);
                } catch (ConflictException raced) {
                    // another host created it first — fall through and retry
                }
            } else if (expiryOf(lockKey) <= now) { // expired → steal it with an If-Match CAS
                String token = owner + "-" + UUID.randomUUID();
                try {
                    String newEtag = s3.put(lockKey, encode(token, now + ttlMillis), S3Api.Precondition.ifMatch(etag.get()));
                    return new StoreLease(lockKey, token, newEtag);
                } catch (ConflictException raced) {
                    // another host stole it first — retry
                }
            }
            if (clockMillis.getAsLong() >= deadline) {
                throw new LockUnavailableException("lease unavailable for " + key);
            }
            sleepBriefly();
        }
    }

    private long expiryOf(String lockKey) {
        try {
            return Long.parseLong(new String(s3.get(lockKey), StandardCharsets.UTF_8).split("\n", -1)[2]);
        } catch (RuntimeException gone) {
            return 0; // vanished or unreadable → treat as expired/free
        }
    }

    private byte[] encode(String token, long expiryMillis) {
        return (owner + "\n" + token + "\n" + expiryMillis).getBytes(StandardCharsets.UTF_8);
    }

    private String tokenOf(String lockKey) {
        try {
            return new String(s3.get(lockKey), StandardCharsets.UTF_8).split("\n", -1)[1];
        } catch (RuntimeException gone) {
            return null;
        }
    }

    private static void sleepBriefly() {
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockUnavailableException("interrupted while waiting for a lease");
        }
    }

    private final class StoreLease implements Lease {

        private final String lockKey;
        private final String token;
        private volatile String etag;

        StoreLease(String lockKey, String token, String etag) {
            this.lockKey = lockKey;
            this.token = token;
            this.etag = etag;
        }

        @Override
        public String key() {
            return lockKey.substring(prefix.length());
        }

        @Override
        public void renew(Duration ttl) {
            long expiry = clockMillis.getAsLong() + ttl.toMillis();
            try {
                etag = s3.put(lockKey, encode(token, expiry), S3Api.Precondition.ifMatch(etag));
            } catch (ConflictException lost) {
                throw new LockUnavailableException("lease lost for " + key() + " (expired or stolen)");
            }
        }

        @Override
        public boolean isValid() {
            return token.equals(tokenOf(lockKey)) && expiryOf(lockKey) > clockMillis.getAsLong();
        }

        @Override
        public void close() {
            if (token.equals(tokenOf(lockKey))) { // only delete a lock we still hold
                s3.delete(lockKey);
            }
        }
    }
}
