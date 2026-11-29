// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.LongAdder;

/**
 * An {@link S3Api} decorator that meters requests by type (spec §13.5-5). Object stores are
 * request-priced, so counting HEAD/GET/PUT/DELETE/LIST reveals how partition granularity drives
 * request count and therefore cost — the economic side of the "coarser aggregates" argument
 * (§13.5-1). Used by the request-cost benchmark and usable as a live meter around any backend.
 */
public final class CountingS3Api implements S3Api {

    private final S3Api delegate;
    private final LongAdder heads = new LongAdder();
    private final LongAdder gets = new LongAdder();
    private final LongAdder puts = new LongAdder();
    private final LongAdder deletes = new LongAdder();
    private final LongAdder lists = new LongAdder();

    public CountingS3Api(S3Api delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public String bucket() {
        return delegate.bucket();
    }

    @Override
    public Optional<String> head(String key) {
        heads.increment();
        return delegate.head(key);
    }

    @Override
    public byte[] get(String key) {
        gets.increment();
        return delegate.get(key);
    }

    @Override
    public String put(String key, byte[] content, Precondition precondition) {
        puts.increment();
        return delegate.put(key, content, precondition);
    }

    @Override
    public void delete(String key) {
        deletes.increment();
        delegate.delete(key);
    }

    @Override
    public List<String> list(String prefix) {
        lists.increment();
        return delegate.list(prefix);
    }

    public long heads() {
        return heads.sum();
    }

    public long gets() {
        return gets.sum();
    }

    public long puts() {
        return puts.sum();
    }

    public long deletes() {
        return deletes.sum();
    }

    public long lists() {
        return lists.sum();
    }

    public long total() {
        return heads() + gets() + puts() + deletes() + lists();
    }

    /** Zero all counters (e.g. between benchmark phases). */
    public void reset() {
        heads.reset();
        gets.reset();
        puts.reset();
        deletes.reset();
        lists.reset();
    }
}
