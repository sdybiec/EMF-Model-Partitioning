// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import javax.management.ListenerNotFoundException;
import javax.management.Notification;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;

import com.sun.management.GarbageCollectionNotificationInfo;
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
 *   <li><b>Peak heap.</b> A {@link PeakHeap} window listens to every collector's notifications, each of
 *       which reports the heap's occupancy just before that collection. The peak is the largest of
 *       those, and of the heap used at the window's start and end: the highest occupancy observed. It
 *       is a lower bound on the true peak (allocation between samples is not seen) and in practice
 *       close to it, since a collection starts when the heap fills. The plan's GC-log method samples
 *       the same thing.</li>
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

    /**
     * The peak heap occupancy over a window: open it straight before the operation, {@link #close} it
     * straight after. Collections the window's own settle readings trigger fall outside it, since a
     * memory window takes its settled readings before {@link #open} and after {@link #close}.
     */
    public static final class PeakHeap implements NotificationListener {

        private final List<NotificationEmitter> emitters = new ArrayList<>();
        private final AtomicLong peak = new AtomicLong();
        private final AtomicLong notified = new AtomicLong();
        private final long collectionsAtOpen;
        private long collectionsAtClose = -1;

        private PeakHeap() {
            for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
                if (bean instanceof NotificationEmitter emitter) {
                    emitter.addNotificationListener(this, null, null);
                    emitters.add(emitter);
                }
            }
            collectionsAtOpen = totalCollections();
            peak.set(ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
        }

        public static PeakHeap open() {
            return new PeakHeap();
        }

        @Override
        public void handleNotification(Notification notification, Object handback) {
            if (!GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(notification.getType())) {
                return;
            }
            GarbageCollectionNotificationInfo info = GarbageCollectionNotificationInfo
                    .from((CompositeData) notification.getUserData());
            long before = 0;
            for (Map.Entry<String, MemoryUsage> pool : info.getGcInfo().getMemoryUsageBeforeGc().entrySet()) {
                if (isHeapPool(pool.getKey())) {
                    before += pool.getValue().getUsed();
                }
            }
            peak.accumulateAndGet(before, Math::max);
            notified.incrementAndGet();
        }

        /**
         * Stop listening and return the peak, in bytes. Notifications arrive on a JVM service thread, so
         * this first waits (up to a second) for those of every collection counted in the window.
         */
        public long close() {
            if (collectionsAtClose < 0) {
                collectionsAtClose = totalCollections();
                peak.accumulateAndGet(ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(), Math::max);
                long deadline = System.nanoTime() + 1_000_000_000L;
                while (notified.get() < collectionsAtClose - collectionsAtOpen && System.nanoTime() < deadline) {
                    Thread.onSpinWait();
                }
                for (NotificationEmitter emitter : emitters) {
                    try {
                        emitter.removeNotificationListener(this);
                    } catch (ListenerNotFoundException ignored) {
                        // already gone
                    }
                }
            }
            return peak.get();
        }

        private static long totalCollections() {
            long total = 0;
            for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
                total += Math.max(0, bean.getCollectionCount());
            }
            return total;
        }

        private static boolean isHeapPool(String name) {
            for (var pool : ManagementFactory.getMemoryPoolMXBeans()) {
                if (pool.getName().equals(name)) {
                    return pool.getType() == java.lang.management.MemoryType.HEAP;
                }
            }
            return false;
        }
    }

    /** Process memory from the OS, where exposed. */
    public record ProcessMemory(OptionalLong rssBytes, OptionalLong peakRssBytes) {
    }

    /**
     * Set in a minimum-heap probe fork ({@link MinHeapSearch}): there {@link #settledHeap} reads the heap once and
     * collects nothing, so the GC time the probe measures is the workload's own, not its readings'.
     */
    public static final String PROBE_PROPERTY = "benchmark.minHeapProbe";

    /**
     * The settled heap. In a minimum-heap probe fork ({@link #PROBE_PROPERTY}), whose readings are not recorded,
     * a single unsettled reading instead.
     */
    public static HeapReading settledHeap() {
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        if (Boolean.getBoolean(PROBE_PROPERTY)) {
            return new HeapReading(memory.getHeapMemoryUsage().getUsed(), 0, false);
        }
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
