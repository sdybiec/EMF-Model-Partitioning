// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;

/**
 * Memory readings for a measurement fork (docs/research/README.md, "Memory method").
 *
 * <ul>
 *   <li><b>Settled heap.</b> {@code System.gc()}, a short pause, then heap used from {@link MemoryMXBean},
 *       repeated until two consecutive readings each differ from the previous one by at most 1% or
 *       256 KiB (whichever is larger), up to {@value #MAX_ROUNDS} rounds. The rounds taken and whether
 *       it settled are part of the reading and are recorded as metrics.</li>
 *   <li><b>GC activity.</b> Collection counts and accumulated times from every
 *       {@link GarbageCollectorMXBean}, split into pause collectors and concurrent-cycle collectors
 *       (a name containing "Concurrent" or "Cycles", e.g. G1's {@code G1 Concurrent GC}). Take a
 *       snapshot before and after a window and subtract.</li>
 *   <li><b>Process RSS.</b> {@code VmRSS} and {@code VmHWM} from {@code /proc/self/status} where the OS
 *       exposes it (Linux); empty elsewhere.</li>
 * </ul>
 */
public final class MemoryProbe {

    static final int MAX_ROUNDS = 10;
    private static final long MIN_TOLERANCE_BYTES = 256L * 1024;
    private static final long SETTLE_PAUSE_MILLIS = 50;
    private static final Path PROC_STATUS = Path.of("/proc/self/status");

    private MemoryProbe() {
    }

    /** Heap used after GC has settled, with how it got there. */
    public record HeapReading(long usedBytes, int rounds, boolean settled) {
    }

    /** Cumulative GC counters at one instant; subtract two snapshots for a window. */
    public record GcSnapshot(long pauseCount, long pauseMillis, long concurrentCount, long concurrentMillis) {

        public GcSnapshot minus(GcSnapshot earlier) {
            return new GcSnapshot(pauseCount - earlier.pauseCount, pauseMillis - earlier.pauseMillis,
                    concurrentCount - earlier.concurrentCount, concurrentMillis - earlier.concurrentMillis);
        }
    }

    /** Process memory from the OS, where exposed. */
    public record ProcessMemory(OptionalLong rssBytes, OptionalLong peakRssBytes) {
    }

    public static HeapReading settledHeap() {
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        long previous = -1;
        int stableReadings = 0;
        for (int round = 1; round <= MAX_ROUNDS; round++) {
            System.gc();
            pause();
            long used = memory.getHeapMemoryUsage().getUsed();
            if (previous >= 0 && Math.abs(used - previous) <= Math.max(previous / 100, MIN_TOLERANCE_BYTES)) {
                stableReadings++;
                if (stableReadings >= 2) {
                    return new HeapReading(used, round, true);
                }
            } else {
                stableReadings = 0;
            }
            previous = used;
        }
        return new HeapReading(previous, MAX_ROUNDS, false);
    }

    public static GcSnapshot gcSnapshot() {
        long pauseCount = 0;
        long pauseMillis = 0;
        long concurrentCount = 0;
        long concurrentMillis = 0;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            long count = Math.max(0, bean.getCollectionCount());
            long millis = Math.max(0, bean.getCollectionTime());
            if (isConcurrent(bean.getName())) {
                concurrentCount += count;
                concurrentMillis += millis;
            } else {
                pauseCount += count;
                pauseMillis += millis;
            }
        }
        return new GcSnapshot(pauseCount, pauseMillis, concurrentCount, concurrentMillis);
    }

    /** The collector names this JVM reports, with their classification, for environment.json. */
    public static List<String> collectorNames() {
        List<String> names = new ArrayList<>();
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            names.add(bean.getName() + (isConcurrent(bean.getName()) ? " (concurrent)" : " (pause)"));
        }
        return names;
    }

    public static ProcessMemory processMemory() {
        if (!Files.isReadable(PROC_STATUS)) {
            return new ProcessMemory(OptionalLong.empty(), OptionalLong.empty());
        }
        try {
            OptionalLong rss = OptionalLong.empty();
            OptionalLong peak = OptionalLong.empty();
            for (String line : Files.readAllLines(PROC_STATUS)) {
                if (line.startsWith("VmRSS:")) {
                    rss = kibibytes(line);
                } else if (line.startsWith("VmHWM:")) {
                    peak = kibibytes(line);
                }
            }
            return new ProcessMemory(rss, peak);
        } catch (IOException | RuntimeException e) {
            return new ProcessMemory(OptionalLong.empty(), OptionalLong.empty());
        }
    }

    /** Whether process RSS is available on this OS (for environment.json). */
    public static boolean processMemoryAvailable() {
        return processMemory().rssBytes().isPresent();
    }

    static boolean isConcurrent(String collectorName) {
        String name = collectorName.toLowerCase(Locale.ROOT);
        return name.contains("concurrent") || name.contains("cycles");
    }

    private static OptionalLong kibibytes(String line) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length >= 3 && parts[2].equalsIgnoreCase("kB")) {
            return OptionalLong.of(Long.parseLong(parts[1]) * 1024);
        }
        return OptionalLong.empty();
    }

    private static void pause() {
        try {
            Thread.sleep(SETTLE_PAUSE_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
