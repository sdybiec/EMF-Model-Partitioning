// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.coordination;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * An in-memory {@link LeaseLockService} (spec §13.5-2) whose state lives in a shared map. Two
 * instances sharing one map but with different {@code owner} ids model two <b>hosts</b>
 * contending for the same locks. The clock is injectable so TTL expiry and lock-stealing are
 * testable deterministically. Used for tests and single-JVM coordination; a real deployment uses
 * a coordination service or {@link ObjectStoreLeaseLockService}.
 */
public final class InMemoryLeaseLockService implements LeaseLockService {

    /** One lock's current holder. */
    record Held(String owner, String token, long expiryMillis) {
    }

    private final ConcurrentMap<String, Held> store;
    private final String owner;
    private final LongSupplier clockMillis;
    private final AtomicLong tokens = new AtomicLong();

    /** A standalone service with its own store and the system clock. */
    public InMemoryLeaseLockService(String owner) {
        this(new ConcurrentHashMap<>(), owner, System::currentTimeMillis);
    }

    /**
     * @param store       shared coordination state (share it between services to model many hosts)
     * @param owner       this host's identity
     * @param clockMillis current time in millis (injectable for testing)
     */
    public InMemoryLeaseLockService(ConcurrentMap<String, Held> store, String owner, LongSupplier clockMillis) {
        this.store = Objects.requireNonNull(store, "store");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
    }

    @Override
    public Lease acquire(String key, Duration ttl, Duration wait) {
        long ttlMillis = ttl.toMillis();
        long deadline = clockMillis.getAsLong() + wait.toMillis();
        while (true) {
            long now = clockMillis.getAsLong();
            Held current = store.get(key);
            if (current == null || current.expiryMillis() <= now) { // free or expired → try to take it
                Held mine = new Held(owner, owner + "-" + tokens.incrementAndGet(), now + ttlMillis);
                boolean won = current == null
                        ? store.putIfAbsent(key, mine) == null
                        : store.replace(key, current, mine);
                if (won) {
                    return new InMemoryLease(key, mine);
                }
            }
            if (clockMillis.getAsLong() >= deadline) {
                throw new LockUnavailableException("lease unavailable for " + key
                        + " (held by " + (current == null ? "?" : current.owner()) + ")");
            }
            sleepBriefly();
        }
    }

    private static void sleepBriefly() {
        try {
            Thread.sleep(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockUnavailableException("interrupted while waiting for a lease");
        }
    }

    private final class InMemoryLease implements Lease {

        private final String key;
        private volatile Held held;

        InMemoryLease(String key, Held held) {
            this.key = key;
            this.held = held;
        }

        @Override
        public String key() {
            return key;
        }

        @Override
        public void renew(Duration ttl) {
            Held current = store.get(key);
            if (current == null || !current.token().equals(held.token())) {
                throw new LockUnavailableException("lease lost for " + key + " (expired or stolen)");
            }
            Held extended = new Held(owner, held.token(), clockMillis.getAsLong() + ttl.toMillis());
            if (!store.replace(key, current, extended)) {
                throw new LockUnavailableException("lease lost for " + key + " (concurrent change)");
            }
            held = extended;
        }

        @Override
        public boolean isValid() {
            Held current = store.get(key);
            return current != null && current.token().equals(held.token())
                    && current.expiryMillis() > clockMillis.getAsLong();
        }

        @Override
        public void close() {
            store.remove(key, held); // removes only if still our exact holder (no-op if stolen/renewed-away)
        }
    }
}
