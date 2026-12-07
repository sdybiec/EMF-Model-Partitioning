// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The minimum heap of one configuration (docs/research/experiment-plan.md, "Measurement methods"): the smallest
 * {@code -Xmx} at which its workload completes, with GC time at most {@value #GC_TIME_LIMIT} of its wall time. It is
 * found by bisection between a floor and a ceiling, 32 MiB and 16 GiB by default, to a resolution of
 * {@value #RESOLUTION_MB} MiB or {@value #RESOLUTION_FRACTION} of the heap, whichever is larger. A probe is a heap
 * size tried in a number of forks, three in the plan's runs; it succeeds only if every fork completes, so the search
 * stops a probe at its first fork that does not.
 *
 * <p>The bisection is geometric: each probe is at the geometric mean of the heaps known to fail and to succeed, as
 * the range spans more than two decades. The ends are tried only when the search reaches them: the ceiling, when
 * every probe failed, so that a workload that does not fit in it is reported as such; and the floor, when every
 * probe succeeded, so that a workload that fits in it is reported at the floor, an upper bound.
 */
public final class MinHeapSearch {

    /** The plan's floor, in MiB. */
    public static final long FLOOR_MB = 32;
    /** The plan's ceiling, in MiB: 16 GiB. */
    public static final long CEILING_MB = 16L * 1024;
    /** The search stops when the heaps known to fail and to succeed are at most this far apart, in MiB, ... */
    public static final long RESOLUTION_MB = 8;
    /** ... or this share of the heap known to succeed, whichever is larger. */
    public static final double RESOLUTION_FRACTION = 0.05;
    /** A fork completes only if its collectors' pause time is at most this share of its workload's wall time. */
    public static final double GC_TIME_LIMIT = 0.25;

    private MinHeapSearch() {
    }

    /**
     * One fork of one probe: whether it exited normally, and the share of its workload's wall time its pause
     * collectors took (NaN when it did not exit normally, so nothing was measured).
     */
    public record ProbeFork(long xmxMb, int fork, boolean exited, double gcTimeFraction, double wallSeconds,
                            int exitCode, String errorClass) {

        /** The plan's test: the workload ran to its end, and GC took at most {@value #GC_TIME_LIMIT} of its time. */
        public boolean completed() {
            return exited && gcTimeFraction <= GC_TIME_LIMIT;
        }
    }

    /** Runs fork {@code fork} of the workload at a heap of {@code xmxMb} MiB. */
    @FunctionalInterface
    public interface Prober {
        ProbeFork run(long xmxMb, int fork) throws IOException, InterruptedException;
    }

    /**
     * What the search found: the minimum heap in MiB, or {@code null} if not even the ceiling completed; whether it
     * is the floor, which the workload completed at, so that its true minimum is at most that; and every fork run,
     * in order.
     */
    public record Result(Long minHeapMb, boolean atFloor, List<ProbeFork> forks) {
    }

    /** Whether heaps known to fail at {@code fails} MiB and to succeed at {@code succeeds} MiB are close enough. */
    static boolean resolved(long fails, long succeeds) {
        return succeeds - fails <= Math.max(RESOLUTION_MB, (long) Math.floor(RESOLUTION_FRACTION * succeeds));
    }

    public static Result search(long floorMb, long ceilingMb, int forksPerProbe, Prober prober)
            throws IOException, InterruptedException {
        if (floorMb < 1 || ceilingMb <= floorMb || forksPerProbe < 1) {
            throw new IllegalArgumentException("need 1 <= floor < ceiling and at least one fork a probe: " + floorMb
                    + ", " + ceilingMb + ", " + forksPerProbe);
        }
        List<ProbeFork> forks = new ArrayList<>();
        long fails = floorMb;     // known to fail once a probe failed there; until then, the untried floor
        long succeeds = ceilingMb; // likewise known to succeed, or the untried ceiling
        boolean failSeen = false;
        boolean successSeen = false;
        while (!resolved(fails, succeeds)) {
            long mid = Math.round(Math.sqrt((double) fails * succeeds));
            mid = Math.min(succeeds - 1, Math.max(fails + 1, mid));
            if (probe(mid, forksPerProbe, prober, forks)) {
                succeeds = mid;
                successSeen = true;
            } else {
                fails = mid;
                failSeen = true;
            }
        }
        if (!successSeen && !probe(ceilingMb, forksPerProbe, prober, forks)) {
            return new Result(null, false, forks);
        }
        if (!failSeen && probe(floorMb, forksPerProbe, prober, forks)) {
            return new Result(floorMb, true, forks);
        }
        return new Result(succeeds, false, forks);
    }

    /** Try {@code xmxMb} in up to {@code forksPerProbe} forks, stopping at the first that does not complete. */
    private static boolean probe(long xmxMb, int forksPerProbe, Prober prober, List<ProbeFork> forks)
            throws IOException, InterruptedException {
        for (int fork = 1; fork <= forksPerProbe; fork++) {
            ProbeFork result = prober.run(xmxMb, fork);
            forks.add(result);
            if (!result.completed()) {
                return false;
            }
        }
        return true;
    }
}
