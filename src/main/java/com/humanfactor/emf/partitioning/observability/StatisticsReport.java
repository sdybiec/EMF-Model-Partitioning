// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.observability;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders a {@link PartitioningStatistics} snapshot as a developer/administrator
 * report (spec §12): a global summary, largest/hottest partition rankings, and
 * advisory tuning hints. Text and HTML output; no dependencies.
 */
public final class StatisticsReport {

    private StatisticsReport() {
    }

    /** Plain-text report suitable for logs or a CLI. */
    public static String text(PartitioningStatistics stats) {
        StringBuilder sb = new StringBuilder();
        sb.append("Tessera partitioning statistics\n");
        sb.append("  partitions:     ").append(stats.partitionCount())
                .append("  (resident ").append(stats.residentCount()).append(")\n");
        sb.append("  total on disk:  ").append(stats.totalFileBytes()).append(" bytes\n");
        sb.append(String.format("  cache hit ratio: %.1f%%  (%d resolves, %d reloads)%n",
                stats.cacheHitRatio() * 100, stats.resolves(), stats.resolveMisses()));
        sb.append("  saves:          ").append(stats.saves()).append("\n");
        sb.append("  lifecycle:      +").append(stats.partitionsCreated())
                .append(" / -").append(stats.partitionsDeleted()).append(" partitions\n");

        sb.append("\n  largest partitions:\n");
        for (PartitionStat p : stats.largestPartitions(5)) {
            sb.append(String.format("    %-38s %,10d bytes  %s%n",
                    p.id(), p.fileBytes(), p.loaded() ? "resident" : "proxy"));
        }
        sb.append("\n  hottest partitions:\n");
        for (PartitionStat p : stats.hottestPartitions(5)) {
            sb.append(String.format("    %-38s %,8d accesses%n", p.id(), p.accessCount()));
        }

        List<String> advice = advise(stats);
        sb.append("\n  advice:\n");
        if (advice.isEmpty()) {
            sb.append("    - nothing notable; partitioning looks balanced.\n");
        } else {
            advice.forEach(a -> sb.append("    - ").append(a).append("\n"));
        }
        return sb.toString();
    }

    /**
     * Advisory tuning hints derived from the snapshot. Recommendations only — the
     * administrator/{@code GranularityController} decides whether to act (§14).
     */
    public static List<String> advise(PartitioningStatistics stats) {
        List<String> advice = new ArrayList<>();

        if (stats.resolves() > 20 && stats.cacheHitRatio() < 0.7) {
            advice.add(String.format(
                    "low cache hit ratio (%.0f%%): raise the eviction budget or use coarser partitions",
                    stats.cacheHitRatio() * 100));
        }

        long median = medianFileBytes(stats.partitions());
        for (PartitionStat p : stats.largestPartitions(3)) {
            if (median > 0 && p.fileBytes() > 8 * median && p.accessCount() > 0) {
                advice.add("partition " + p.id() + " is much larger than typical and is accessed"
                        + " — consider splitting it (§14)");
            }
        }

        long tinyCold = stats.partitions().stream()
                .filter(p -> p.fileBytes() >= 0 && median > 0 && p.fileBytes() < median / 8 && p.accessCount() == 0)
                .count();
        if (tinyCold >= 3) {
            advice.add(tinyCold + " tiny, un-accessed partitions — consider merging them into their parents (§14)");
        }
        return advice;
    }

    private static long medianFileBytes(List<PartitionStat> partitions) {
        long[] sizes = partitions.stream().mapToLong(PartitionStat::fileBytes).filter(b -> b >= 0).sorted().toArray();
        return sizes.length == 0 ? 0 : sizes[sizes.length / 2];
    }

    /** Minimal self-contained HTML report (safe to write to a file). */
    public static String html(PartitioningStatistics stats) {
        StringBuilder sb = new StringBuilder();
        sb.append("<h1>Tessera partitioning statistics</h1>\n<ul>\n");
        sb.append("<li>partitions: ").append(stats.partitionCount())
                .append(" (resident ").append(stats.residentCount()).append(")</li>\n");
        sb.append(String.format("<li>cache hit ratio: %.1f%%</li>%n", stats.cacheHitRatio() * 100));
        sb.append("<li>total on disk: ").append(stats.totalFileBytes()).append(" bytes</li>\n");
        sb.append("</ul>\n<table border=\"1\" cellpadding=\"4\">\n");
        sb.append("<tr><th>partition</th><th>bytes</th><th>resident</th><th>dirty</th>"
                + "<th>version</th><th>accesses</th></tr>\n");
        for (PartitionStat p : stats.partitions()) {
            sb.append(String.format(
                    "<tr><td>%s</td><td>%d</td><td>%s</td><td>%s</td><td>%d</td><td>%d</td></tr>%n",
                    p.id(), p.fileBytes(), p.loaded(), p.dirty(), p.version(), p.accessCount()));
        }
        sb.append("</table>\n");
        for (String a : advise(stats)) {
            sb.append("<p><strong>advice:</strong> ").append(a).append("</p>\n");
        }
        return sb.toString();
    }
}
