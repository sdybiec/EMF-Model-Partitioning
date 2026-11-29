// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workload;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;
import java.util.IdentityHashMap;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.observability.PartitioningStatistics;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * A concurrent, multi-host workload driver over a partitioned {@link ExtendedLibraryMetamodel
 * extended-library} model (spec §12): it runs a weighted mix of realistic library operations —
 * catalog reads, cross-partition traversals, and checkout/return/re-catalog writes — from many
 * worker threads across one or more managers (hosts) sharing a store, reporting per-operation
 * latency percentiles, throughput, cross-host conflicts, and the framework's own statistics.
 *
 * <p>Access is <b>skewed</b> (hot branches) so caching, eviction, and fairness behave realistically,
 * and each worker is seeded for reproducibility.
 */
public final class WorkloadDriver {

    /** Realistic library operations, from cheap point reads to multi-partition writes. */
    public enum OpType { POINT_READ, BROWSE, TRAVERSE, QUERY, CHECKOUT, RETURN, RECATALOG }

    /**
     * @param mix          relative weights per operation (need not sum to anything)
     * @param threads      worker threads
     * @param opsPerThread operations each worker performs
     * @param seed         base seed (each worker derives its own)
     * @param hotBranchSkew power-law exponent for branch selection (1 = uniform, higher = hotter)
     */
    public record Workload(Map<OpType, Integer> mix, int threads, int opsPerThread, long seed, double hotBranchSkew) {

        /** A read-heavy mix (≈80% reads / 20% writes) — a typical catalog workload. */
        public static Workload readHeavy(int threads, int opsPerThread, long seed) {
            Map<OpType, Integer> mix = new EnumMap<>(OpType.class);
            mix.put(OpType.POINT_READ, 35);
            mix.put(OpType.BROWSE, 20);
            mix.put(OpType.TRAVERSE, 15);
            mix.put(OpType.QUERY, 10);
            mix.put(OpType.CHECKOUT, 10);
            mix.put(OpType.RETURN, 7);
            mix.put(OpType.RECATALOG, 3);
            return new Workload(mix, threads, opsPerThread, seed, 1.6);
        }
    }

    public record OpStats(long count, long errors, double meanMicros, long p50Micros, long p95Micros, long p99Micros) {
    }

    public record Result(Map<OpType, OpStats> byOp, long totalOps, long conflicts, long errors,
                        double throughputPerSec, long wallMillis, PartitioningStatistics statistics) {
    }

    private final ExtendedLibraryMetamodel mm;
    private final PartitionUriResolver resolver;
    private final List<DefaultPartitionManager> hosts;
    private final List<String> branchIds;
    /**
     * One lock per host. A {@link DefaultPartitionManager} wraps a single EMF {@link
     * org.eclipse.emf.ecore.resource.ResourceSet}, whose {@code EList}s are not safe for concurrent
     * structural mutation — like a database connection, a manager is a single-threaded-access
     * resource. Threads sharing a host therefore serialize on it; parallelism (and real cross-host
     * CAS contention) comes from adding <b>hosts</b>, each with its own manager over the same store.
     */
    private final Map<DefaultPartitionManager, ReentrantLock> hostLocks;

    /**
     * @param hosts     one manager per host, all over the same store (size 1 = single host)
     * @param branchIds the branch (sub-library) partition ids — the workload's target set
     */
    public WorkloadDriver(ExtendedLibraryMetamodel mm, URI base, List<DefaultPartitionManager> hosts,
                          List<String> branchIds) {
        this.mm = mm;
        this.resolver = new DefaultPartitionUriResolver(base);
        this.hosts = List.copyOf(hosts);
        this.branchIds = List.copyOf(branchIds);
        this.hostLocks = new IdentityHashMap<>();
        for (DefaultPartitionManager host : this.hosts) {
            hostLocks.put(host, new ReentrantLock());
        }
    }

    public Result run(Workload workload) {
        OpType[] roulette = roulette(workload.mix());
        Map<OpType, List<Long>> latencies = new ConcurrentHashMap<>();
        for (OpType op : OpType.values()) {
            latencies.put(op, new CopyOnWriteArrayList<>());
        }
        Map<OpType, LongAdder> errors = new ConcurrentHashMap<>();
        OpType[] values = OpType.values();
        for (OpType op : values) {
            errors.put(op, new LongAdder());
        }
        LongAdder conflicts = new LongAdder();

        long start = System.nanoTime();
        CountDownLatch done = new CountDownLatch(workload.threads());
        for (int t = 0; t < workload.threads(); t++) {
            DefaultPartitionManager host = hosts.get(t % hosts.size());
            Random rng = new Random(workload.seed() * 31 + t);
            new Thread(() -> {
                try {
                    for (int i = 0; i < workload.opsPerThread(); i++) {
                        OpType op = roulette[rng.nextInt(roulette.length)];
                        long opStart = System.nanoTime();
                        ReentrantLock lock = hostLocks.get(host);
                        try {
                            lock.lock(); // a single manager is a single-threaded-access resource
                            try {
                                execute(op, host, rng, workload.hotBranchSkew());
                            } finally {
                                lock.unlock();
                            }
                        } catch (ConflictException conflict) {
                            conflicts.increment(); // a cross-host CAS lost — expected under contention
                        } catch (RuntimeException error) {
                            errors.get(op).increment();
                        }
                        latencies.get(op).add((System.nanoTime() - opStart) / 1_000L); // micros
                    }
                } finally {
                    done.countDown();
                }
            }).start();
        }
        try {
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        long wallMillis = (System.nanoTime() - start) / 1_000_000L;

        Map<OpType, OpStats> byOp = new EnumMap<>(OpType.class);
        long totalOps = 0;
        long totalErrors = 0;
        for (OpType op : values) {
            List<Long> samples = latencies.get(op);
            long errs = errors.get(op).sum();
            byOp.put(op, statsOf(samples, errs));
            totalOps += samples.size();
            totalErrors += errs;
        }
        double throughput = wallMillis == 0 ? 0 : totalOps * 1000.0 / wallMillis;
        return new Result(byOp, totalOps, conflicts.sum(), totalErrors, throughput, wallMillis,
                hosts.get(0).statistics());
    }

    // --- operations ---------------------------------------------------------

    private void execute(OpType op, DefaultPartitionManager host, Random rng, double skew) {
        switch (op) {
            case POINT_READ -> {
                EObject branch = branch(host, rng, skew);
                List<EObject> books = mm.many(branch, mm.books);
                if (!books.isEmpty()) {
                    read(pick(books, rng, skew), mm.bookTitle);
                }
            }
            case BROWSE -> {
                EObject branch = branch(host, rng, skew);
                for (EObject book : mm.many(branch, mm.books)) {
                    read(book, mm.bookTitle);
                }
            }
            case TRAVERSE -> {
                EObject branch = branch(host, rng, skew);
                List<EObject> books = mm.many(branch, mm.books);
                if (!books.isEmpty()) {
                    EObject author = (EObject) mm.get(pick(books, rng, skew), mm.bookAuthor); // cross-partition
                    for (EObject other : mm.many(author, mm.writerBooks)) {
                        read(other, mm.bookTitle);
                    }
                }
            }
            case QUERY -> {
                EObject branch = branch(host, rng, skew);
                List<EObject> loans = mm.many(branch, mm.loans);
                if (!loans.isEmpty()) {
                    EObject item = (EObject) mm.get(pick(loans, rng, skew), mm.loanItem); // cross-partition item
                    read((EObject) mm.get(item, mm.bookAuthor), mm.writerName);
                }
            }
            case CHECKOUT -> withRetry(host, () -> {
                EObject branch = branch(host, rng, skew);
                List<EObject> books = mm.many(branch, mm.books);
                List<EObject> borrowers = mm.many(branch, mm.borrowers);
                if (books.isEmpty() || borrowers.isEmpty()) {
                    return;
                }
                EObject loan = mm.create(mm.loan);
                long now = 1_800_000_000_000L + rng.nextInt(1_000_000) * 1000L;
                mm.set(loan, mm.loanCheckoutDate, now);
                mm.set(loan, mm.loanDueDate, now + 21L * 24 * 3600 * 1000);
                mm.set(loan, mm.loanReturned, Boolean.FALSE);
                mm.set(loan, mm.loanItem, pick(books, rng, skew));
                mm.set(loan, mm.loanBorrower, pick(borrowers, rng, skew));
                mm.add(branch, mm.loans, loan);
                host.save();
            });
            case RETURN -> withRetry(host, () -> {
                EObject branch = branch(host, rng, skew);
                for (EObject loan : mm.many(branch, mm.loans)) {
                    if (Boolean.FALSE.equals(mm.get(loan, mm.loanReturned))) {
                        mm.set(loan, mm.loanReturned, Boolean.TRUE);
                        host.save();
                        return;
                    }
                }
            });
            case RECATALOG -> withRetry(host, () -> {
                EObject branch = branch(host, rng, skew);
                List<EObject> books = mm.many(branch, mm.books);
                List<EObject> writers = mm.many(branch, mm.writers);
                if (books.isEmpty() || writers.isEmpty()) {
                    return;
                }
                mm.set(pick(books, rng, skew), mm.bookAuthor, pick(writers, rng, skew)); // cross-ref update
                host.save();
            });
        }
    }

    private void withRetry(DefaultPartitionManager host, Runnable op) {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                op.run();
                return;
            } catch (ConflictException conflict) {
                if (attempt == 2) {
                    throw conflict; // give up — counted as a conflict by the caller
                }
                // else re-read fresh state and retry (the op re-resolves at its start)
            }
        }
    }

    private EObject branch(DefaultPartitionManager host, Random rng, double skew) {
        String branchId = branchIds.get((int) (branchIds.size() * Math.pow(rng.nextDouble(), skew)) % branchIds.size());
        return host.resolve(resolver.proxyUri(branchId, branchId));
    }

    private void read(EObject object, org.eclipse.emf.ecore.EAttribute attribute) {
        if (object != null) {
            Object value = mm.get(object, attribute);
            if (value != null && value.hashCode() == Integer.MIN_VALUE) {
                throw new IllegalStateException("unreachable"); // keep the read from being optimized away
            }
        }
    }

    private static EObject pick(List<EObject> list, Random rng, double skew) {
        int index = (int) (list.size() * Math.pow(rng.nextDouble(), skew));
        return list.get(Math.min(index, list.size() - 1));
    }

    private static OpType[] roulette(Map<OpType, Integer> mix) {
        List<OpType> slots = new ArrayList<>();
        mix.forEach((op, weight) -> {
            for (int i = 0; i < weight; i++) {
                slots.add(op);
            }
        });
        if (slots.isEmpty()) {
            throw new IllegalArgumentException("empty workload mix");
        }
        return slots.toArray(OpType[]::new);
    }

    private static OpStats statsOf(List<Long> samples, long errors) {
        if (samples.isEmpty()) {
            return new OpStats(0, errors, 0, 0, 0, 0);
        }
        long[] sorted = samples.stream().mapToLong(Long::longValue).sorted().toArray();
        double mean = samples.stream().mapToLong(Long::longValue).average().orElse(0);
        return new OpStats(sorted.length, errors, mean,
                percentile(sorted, 0.50), percentile(sorted, 0.95), percentile(sorted, 0.99));
    }

    private static long percentile(long[] sorted, double p) {
        return sorted[Math.min(sorted.length - 1, (int) Math.ceil(p * sorted.length) - 1)];
    }
}
