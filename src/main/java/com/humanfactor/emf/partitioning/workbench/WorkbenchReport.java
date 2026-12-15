// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workbench;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.humanfactor.emf.partitioning.core.StoreInspection;

/**
 * Renders the workbench's results as plain text, for a terminal, or as one self-contained HTML page with no scripts
 * or external resources, to keep or share.
 *
 * @since 2.3.0
 */
public final class WorkbenchReport {

    /** How many of the largest partitions a store report lists. */
    static final int LARGEST = 10;

    private WorkbenchReport() {
    }

    // ---------------------------------------------------------------- store inspection

    /**
     * A store's inspection as text.
     *
     * @param report the inspection
     * @return the text, ending with a newline
     */
    public static String text(StoreInspection.Report report) {
        StringBuilder out = new StringBuilder();
        out.append("Store ").append(report.directory()).append('\n');
        out.append("  sidecar format  ").append(report.format() == null ? "(no marker)" : report.format())
                .append('\n');
        out.append("  partitions      ").append(report.partitions().size()).append(", ")
                .append(bytes(report.partitionBytes())).append('\n');
        out.append("  objects         ").append(report.objects()).append(" (from the location index)\n");
        out.append("  sidecars        ").append(bytes(report.sidecarBytes())).append('\n');
        out.append('\n').append("Models\n");
        for (StoreInspection.ModelInfo model : report.models()) {
            out.append(String.format(Locale.ROOT, "  %-40s %6d partitions %10s %10d objects%n", model.id(),
                    model.partitions(), bytes(model.bytes()), model.objects()));
        }
        out.append('\n').append("Sidecars\n");
        for (StoreInspection.SidecarInfo sidecar : report.sidecars()) {
            out.append(String.format(Locale.ROOT, "  %-20s %4d shard files %10s %8d entries%n", sidecar.name(),
                    sidecar.shardFiles(), bytes(sidecar.bytes()), sidecar.entries()));
        }
        out.append('\n').append("Partition sizes (objects)\n");
        int[] sizes = objectCounts(report);
        if (sizes.length > 0) {
            out.append(String.format(Locale.ROOT, "  min %d  median %d  p90 %d  max %d%n", sizes[0],
                    rank(sizes, 50), rank(sizes, 90), sizes[sizes.length - 1]));
        } else {
            out.append("  (no location entries)\n");
        }
        out.append('\n').append("Largest partitions\n");
        for (StoreInspection.PartitionInfo partition : largest(report)) {
            out.append(String.format(Locale.ROOT, "  %-40s %10s %8s objects%n", partition.id(),
                    bytes(partition.bytes()), partition.objects() < 0 ? "?" : partition.objects()));
        }
        out.append('\n').append("Findings\n");
        if (report.findings().isEmpty()) {
            out.append("  none: the files and the sidecars agree\n");
        }
        for (String finding : report.findings()) {
            out.append("  - ").append(finding).append('\n');
        }
        return out.toString();
    }

    /**
     * A store's inspection as an HTML page.
     *
     * @param report the inspection
     * @return the page
     */
    public static String html(StoreInspection.Report report) {
        StringBuilder body = new StringBuilder();
        body.append("<h1>Store inspection</h1><p class=\"sub\">").append(esc(report.directory().toString()))
                .append("</p>");
        body.append("<div class=\"tiles\">")
                .append(tile("Partitions", String.valueOf(report.partitions().size())))
                .append(tile("Objects", String.valueOf(report.objects())))
                .append(tile("Partition files", bytes(report.partitionBytes())))
                .append(tile("Sidecars", bytes(report.sidecarBytes())))
                .append(tile("Format", report.format() == null ? "no marker" : report.format()))
                .append("</div>");
        body.append("<h2>Findings</h2>");
        if (report.findings().isEmpty()) {
            body.append("<p class=\"ok\">None: the files and the sidecars agree.</p>");
        } else {
            body.append("<ul class=\"findings\">");
            report.findings().forEach(f -> body.append("<li>").append(esc(f)).append("</li>"));
            body.append("</ul>");
        }
        body.append("<h2>Models</h2><table><thead><tr><th>Model</th><th class=\"n\">Partitions</th>")
                .append("<th class=\"n\">Bytes</th><th class=\"n\">Objects</th></tr></thead><tbody>");
        for (StoreInspection.ModelInfo model : report.models()) {
            body.append("<tr><td>").append(esc(model.id())).append("</td><td class=\"n\">")
                    .append(model.partitions()).append("</td><td class=\"n\">").append(bytes(model.bytes()))
                    .append("</td><td class=\"n\">").append(model.objects()).append("</td></tr>");
        }
        body.append("</tbody></table>");
        body.append("<h2>Sidecars</h2><table><thead><tr><th>Sidecar</th><th class=\"n\">Shard files</th>")
                .append("<th class=\"n\">Bytes</th><th class=\"n\">Entries</th></tr></thead><tbody>");
        for (StoreInspection.SidecarInfo sidecar : report.sidecars()) {
            body.append("<tr><td>").append(esc(sidecar.name())).append("</td><td class=\"n\">")
                    .append(sidecar.shardFiles()).append("</td><td class=\"n\">").append(bytes(sidecar.bytes()))
                    .append("</td><td class=\"n\">").append(sidecar.entries()).append("</td></tr>");
        }
        body.append("</tbody></table>");
        int[] sizes = objectCounts(report);
        body.append("<h2>Partition sizes</h2>").append(histogram(sizes, "objects in a partition"));
        body.append("<h2>Largest partitions</h2><table><thead><tr><th>Partition</th><th class=\"n\">Bytes</th>")
                .append("<th class=\"n\">Objects</th></tr></thead><tbody>");
        for (StoreInspection.PartitionInfo partition : largest(report)) {
            body.append("<tr><td>").append(esc(partition.id())).append("</td><td class=\"n\">")
                    .append(bytes(partition.bytes())).append("</td><td class=\"n\">")
                    .append(partition.objects() < 0 ? "?" : String.valueOf(partition.objects()))
                    .append("</td></tr>");
        }
        body.append("</tbody></table>");
        return page("Store inspection", body.toString());
    }

    // ---------------------------------------------------------------- structure profile

    /**
     * Candidate profiles as text, one block each, followed by a comparison table.
     *
     * @param profiles the profiles
     * @return the text, ending with a newline
     */
    public static String text(List<StructureProfiler.Profile> profiles) {
        StringBuilder out = new StringBuilder();
        for (StructureProfiler.Profile p : profiles) {
            out.append("Candidate ").append(p.name()).append(": ").append(String.join(", ", p.fragmenting()))
                    .append('\n');
            out.append(String.format(Locale.ROOT,
                    "  %d partitions, %d objects; size min %d, median %d, p90 %d, max %d, mean %.1f%n",
                    p.partitions(), p.objects(), p.percentile(0), p.percentile(50), p.percentile(90),
                    p.percentile(100), p.mean()));
            out.append(String.format(Locale.ROOT, "  %d cross-references, %d cross a boundary (%.1f%%)%s%n",
                    p.references(), p.crossing(), p.crossingShare() * 100,
                    p.outside() > 0 ? ", " + p.outside() + " leave the model" : ""));
            for (String flag : p.flags()) {
                out.append("  ! ").append(flag).append('\n');
            }
            out.append('\n');
        }
        if (profiles.size() > 1) {
            out.append(String.format(Locale.ROOT, "%-16s %10s %8s %8s %10s%n", "candidate", "partitions", "median",
                    "max", "crossing"));
            for (StructureProfiler.Profile p : profiles) {
                out.append(String.format(Locale.ROOT, "%-16s %10d %8d %8d %9.1f%%%n", p.name(), p.partitions(),
                        p.percentile(50), p.percentile(100), p.crossingShare() * 100));
            }
        }
        return out.toString();
    }

    /**
     * Candidate profiles as an HTML page.
     *
     * @param profiles the profiles
     * @return the page
     */
    public static String html(List<StructureProfiler.Profile> profiles) {
        StringBuilder body = new StringBuilder("<h1>Partitioning profile</h1>");
        body.append("<p class=\"sub\">How the model would split under each candidate. Thresholds are a starting ")
                .append("point; measure your own workload before choosing.</p>");
        body.append("<table><thead><tr><th>Candidate</th><th>Fragmenting references</th>")
                .append("<th class=\"n\">Partitions</th><th class=\"n\">Median</th><th class=\"n\">p90</th>")
                .append("<th class=\"n\">Max</th><th class=\"n\">Crossing</th></tr></thead><tbody>");
        for (StructureProfiler.Profile p : profiles) {
            body.append("<tr><td>").append(esc(p.name())).append("</td><td>")
                    .append(esc(String.join(", ", p.fragmenting()))).append("</td><td class=\"n\">")
                    .append(p.partitions()).append("</td><td class=\"n\">").append(p.percentile(50))
                    .append("</td><td class=\"n\">").append(p.percentile(90)).append("</td><td class=\"n\">")
                    .append(p.percentile(100)).append("</td><td class=\"n\">")
                    .append(String.format(Locale.ROOT, "%.1f%%", p.crossingShare() * 100)).append("</td></tr>");
        }
        body.append("</tbody></table>");
        for (StructureProfiler.Profile p : profiles) {
            body.append("<h2>").append(esc(p.name())).append("</h2>");
            List<String> flags = p.flags();
            if (!flags.isEmpty()) {
                body.append("<ul class=\"findings\">");
                flags.forEach(f -> body.append("<li>").append(esc(f)).append("</li>"));
                body.append("</ul>");
            }
            body.append(histogram(p.sizes(), "objects in a partition"));
        }
        return page("Partitioning profile", body.toString());
    }

    // ---------------------------------------------------------------- twin

    /** How far a statistic may stray from what is expected before the comparison marks it. */
    static final double TOLERANCE = 0.15;

    /** How far, in containment levels, a mean reach may stray before the comparison marks it. */
    static final double DEPTH_TOLERANCE = 0.25;

    /**
     * A twin compared with its original, as text: each statistic side by side, with counts expected to grow by the
     * scale and means expected to stay the same; then, for each candidate, how the two would partition.
     *
     * @param original the original's statistics
     * @param twin     the twin's statistics
     * @param scale    the scale the twin was generated at
     * @param seed     the seed it was generated with
     * @param profiles for each candidate, the original's profile and the twin's
     * @return the text, ending with a newline
     */
    public static String twinText(ModelStatistics original, ModelStatistics twin, double scale, long seed,
            List<StructureProfiler.Profile[]> profiles) {
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "Twin at scale %s, seed %d: %d objects from an original of %d%n%n",
                trim(scale), seed, twin.objects(), original.objects()));
        Map<String, Double> a = original.summary();
        Map<String, Double> b = twin.summary();
        java.util.TreeSet<String> keys = new java.util.TreeSet<>(a.keySet());
        keys.addAll(b.keySet());
        int width = Math.max(30, keys.stream().mapToInt(String::length).max().orElse(0));
        out.append(String.format(Locale.ROOT, "%-" + width + "s %12s %12s %9s %9s%n", "statistic", "original", "twin",
                "ratio", "expected"));
        int off = 0;
        for (String key : keys) {
            double x = a.getOrDefault(key, 0.0);
            double y = b.getOrDefault(key, 0.0);
            double expected = original.expectedRatio(key, scale);
            double ratio = x == 0 ? (y == 0 ? expected : Double.POSITIVE_INFINITY) : y / x;
            boolean flagged = key.endsWith("mean depth")
                    ? Math.abs(y - x) > DEPTH_TOLERANCE // a depth near 0 makes a ratio meaningless
                    : Math.abs(ratio / expected - 1) > TOLERANCE;
            off += flagged ? 1 : 0;
            out.append(String.format(Locale.ROOT, "%-" + width + "s %12s %12s %9s %9s%s%n", key, number(x),
                    number(y), Double.isInfinite(ratio) ? "-" : String.format(Locale.ROOT, "%.2f", ratio),
                    trim(expected), flagged ? "  !" : ""));
        }
        out.append(off == 0 ? "\nEvery statistic is within tolerance of what was expected.\n"
                : "\n" + off + " statistic(s) marked ! differ from what was expected by more than 15% (mean depths:"
                        + " by more than " + DEPTH_TOLERANCE + " levels).\n");
        if (original.outside > 0) {
            out.append(original.outside)
                    .append(" cross-reference(s) of the original leave the model; the twin has none.\n");
        }
        for (StructureProfiler.Profile[] pair : profiles) {
            StructureProfiler.Profile o = pair[0];
            StructureProfiler.Profile t = pair[1];
            out.append('\n').append("Candidate ").append(o.name()).append(": ")
                    .append(String.join(", ", o.fragmenting())).append('\n');
            out.append(String.format(Locale.ROOT, "  %-26s %10s %10s%n", "", "original", "twin"));
            out.append(String.format(Locale.ROOT, "  %-26s %10d %10d%n", "partitions", o.partitions(),
                    t.partitions()));
            out.append(String.format(Locale.ROOT, "  %-26s %10d %10d%n", "median size", o.percentile(50),
                    t.percentile(50)));
            out.append(String.format(Locale.ROOT, "  %-26s %10d %10d%n", "p90 size", o.percentile(90),
                    t.percentile(90)));
            out.append(String.format(Locale.ROOT, "  %-26s %9.1f%% %9.1f%%%n", "crossing references",
                    o.crossingShare() * 100, t.crossingShare() * 100));
        }
        return out.toString();
    }

    private static String number(double value) {
        return value == Math.rint(value) && Math.abs(value) < 1e15 ? String.valueOf((long) value)
                : String.format(Locale.ROOT, "%.2f", value);
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    // ---------------------------------------------------------------- bench

    /**
     * Bench results as text: one table a workload, a row for each candidate and budget, each metric the median of
     * the repeats with their range.
     *
     * @param cells   the results
     * @param repeats how many times each was run
     * @return the text, ending with a newline
     */
    public static String benchText(List<WorkloadBench.Cell> cells, int repeats) {
        StringBuilder out = new StringBuilder();
        out.append("Each value is the median of ").append(repeats).append(repeats == 1 ? " run" : " runs")
                .append(repeats > 1 ? ", with the lowest and highest in brackets" : "")
                .append(". Results hold for this machine.\n");
        for (String workload : WorkloadBench.WORKLOADS) {
            List<WorkloadBench.Cell> rows = cells.stream().filter(c -> c.workload().equals(workload)).toList();
            if (rows.isEmpty()) {
                continue;
            }
            java.util.LinkedHashSet<String> metrics = new java.util.LinkedHashSet<>();
            rows.forEach(r -> metrics.addAll(r.metrics().keySet()));
            out.append('\n').append("Workload ").append(workload).append('\n');
            StringBuilder header = new StringBuilder(String.format(Locale.ROOT, "  %-14s %-7s", "candidate",
                    "budget"));
            for (String metric : metrics) {
                header.append(String.format(Locale.ROOT, " %22s", metric));
            }
            out.append(header).append('\n');
            for (WorkloadBench.Cell row : rows) {
                out.append(String.format(Locale.ROOT, "  %-14s %-7s", row.candidate(),
                        WorkloadBench.budgetLabel(row.budget())));
                for (String metric : metrics) {
                    double[] values = row.metrics().get(metric);
                    String cell = "-";
                    if (values != null) {
                        double min = Arrays.stream(values).min().orElse(Double.NaN);
                        double max = Arrays.stream(values).max().orElse(Double.NaN);
                        cell = WorkloadBench.format(row.median(metric)) + (values.length > 1
                                ? " [" + WorkloadBench.format(min) + ", " + WorkloadBench.format(max) + "]" : "");
                    }
                    out.append(String.format(Locale.ROOT, " %22s", cell));
                }
                out.append('\n');
            }
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- helpers

    private static int[] objectCounts(StoreInspection.Report report) {
        return report.partitions().stream().mapToInt(StoreInspection.PartitionInfo::objects).filter(n -> n >= 0)
                .sorted().toArray();
    }

    private static List<StoreInspection.PartitionInfo> largest(StoreInspection.Report report) {
        return report.partitions().stream()
                .sorted((a, b) -> Long.compare(b.bytes(), a.bytes())).limit(LARGEST).toList();
    }

    private static int rank(int[] sorted, double p) {
        int rank = (int) Math.ceil(p / 100.0 * sorted.length);
        return sorted[Math.max(0, Math.min(sorted.length - 1, rank - 1))];
    }

    /** A byte count, in B, KiB or MiB. */
    static String bytes(long n) {
        if (n < 1024) {
            return n + " B";
        }
        if (n < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KiB", n / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MiB", n / (1024.0 * 1024));
    }

    /** Partition sizes in power-of-two bins, drawn as an inline SVG bar chart with a table beside it. */
    static String histogram(int[] sizes, String what) {
        if (sizes.length == 0) {
            return "<p>No sizes recorded.</p>";
        }
        int maxBin = 32 - Integer.numberOfLeadingZeros(Math.max(1, sizes[sizes.length - 1]));
        int[] bins = new int[maxBin + 1];
        for (int size : sizes) {
            bins[size <= 0 ? 0 : 32 - Integer.numberOfLeadingZeros(size)]++;
        }
        int peak = Arrays.stream(bins).max().orElse(1);
        int barW = 36;
        int gap = 2;
        int chartH = 140;
        int width = Math.max(280, bins.length * (barW + gap));
        StringBuilder svg = new StringBuilder();
        svg.append("<figure><svg role=\"img\" aria-label=\"Histogram of ").append(esc(what))
                .append("\" viewBox=\"0 0 ").append(width).append(' ').append(chartH + 20)
                .append("\" width=\"").append(width).append("\">");
        svg.append("<line class=\"axis\" x1=\"0\" y1=\"").append(chartH).append("\" x2=\"").append(width)
                .append("\" y2=\"").append(chartH).append("\"/>");
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < bins.length; i++) {
            String range = i == 0 ? "0" : (1 << (i - 1)) + "–" + ((1 << i) - 1);
            int h = bins[i] == 0 ? 0 : Math.max(2, (int) Math.round((double) bins[i] / peak * (chartH - 18)));
            int x = i * (barW + gap);
            if (h > 0) {
                svg.append("<path class=\"bar\" d=\"M").append(x).append(' ').append(chartH).append("V")
                        .append(chartH - h + 4).append("q0 -4 4 -4h").append(barW - 8).append("q4 0 4 4V")
                        .append(chartH).append("Z\"><title>").append(range).append(" ").append(esc(what))
                        .append(": ").append(bins[i]).append(" partitions</title></path>");
                svg.append("<text class=\"val\" x=\"").append(x + barW / 2).append("\" y=\"")
                        .append(chartH - h - 4).append("\">").append(bins[i]).append("</text>");
            }
            svg.append("<text class=\"tick\" x=\"").append(x + barW / 2).append("\" y=\"").append(chartH + 14)
                    .append("\">").append(i == 0 ? "0" : String.valueOf(1 << (i - 1))).append("</text>");
            if (bins[i] > 0) {
                rows.append("<tr><td>").append(range).append("</td><td class=\"n\">").append(bins[i])
                        .append("</td></tr>");
            }
        }
        svg.append("</svg><figcaption>").append(esc(what))
                .append(": each bar starts at the number under it</figcaption>");
        svg.append("<details><summary>Table</summary><table><thead><tr><th>Objects</th>")
                .append("<th class=\"n\">Partitions</th></tr></thead><tbody>").append(rows)
                .append("</tbody></table></details></figure>");
        return svg.toString();
    }

    private static String tile(String label, String value) {
        return "<div class=\"tile\"><div class=\"label\">" + esc(label) + "</div><div class=\"value\">" + esc(value)
                + "</div></div>";
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String page(String title, String body) {
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>" + esc(title)
                + " - Tessera Workbench</title><style>" + CSS + "</style></head><body><main>" + body
                + "<footer>Tessera Workbench</footer></main></body></html>\n";
    }

    private static final String CSS = """
            :root{--bg:#fbfaf7;--fg:#1f1e1c;--muted:#6b6862;--line:#dedad2;--bar:#3b6fb6;--warn:#9a5b00;--ok:#2f7a3f}
            @media (prefers-color-scheme:dark){:root{--bg:#1b1a18;--fg:#ecebe7;--muted:#a19d95;--line:#3a3833;\
            --bar:#7aa7e6;--warn:#e0a54a;--ok:#7cc48a}}
            *{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);\
            font:15px/1.5 system-ui,-apple-system,Segoe UI,sans-serif}
            main{max-width:960px;margin:0 auto;padding:24px 16px}h1{margin:0 0 4px;font-size:1.6em}\
            h2{margin:32px 0 8px;font-size:1.15em}.sub{color:var(--muted);margin:0 0 16px;overflow-wrap:anywhere}
            .tiles{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:12px}
            .tile{border:1px solid var(--line);border-radius:8px;padding:10px 12px}\
            .label{color:var(--muted);font-size:.85em}.value{font-size:1.3em;font-variant-numeric:tabular-nums}
            table{border-collapse:collapse;width:100%;display:block;overflow-x:auto}\
            th,td{padding:4px 10px;border-bottom:1px solid var(--line);text-align:left;white-space:nowrap}
            .n{text-align:right;font-variant-numeric:tabular-nums;white-space:nowrap}
            .findings li{color:var(--warn)}.ok{color:var(--ok)}
            figure{margin:8px 0;overflow-x:auto}svg{max-width:100%;height:auto}.bar{fill:var(--bar)}\
            .axis{stroke:var(--line)}.val,.tick{fill:var(--muted);font-size:11px;text-anchor:middle}\
            figcaption{color:var(--muted);font-size:.8em}
            details{margin-top:8px}footer{margin-top:40px;color:var(--muted);font-size:.85em}
            """;
}
