#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""The whitepaper's figures, drawn from the confirmatory runs.

Reads the same run directories as tools/research/confirmatory_report.py, with its readers and statistics
(a fork's value is the median of its measured iterations; a cell's value is the median over forks), and
writes three static SVG figures into --out:

    fig-heap-vs-size.svg        H1: retained heap in the read mix (W = 8, B = 64) against N, three modes
    fig-save-vs-size.svg        H2: save time for one attribute edit (k = 1, cold open) against N, three modes
    fig-overhead-by-size.svg    Tessera / hand-split at 10^6 by partition size: p95 read latency and persist time

Every figure is plain access, hub policy SHARDED, the equal heap, locality medium and dynamic objects, as
the whitepaper's headline numbers are. Each mode keeps one color in every figure (Tessera blue, hand-split
orange, monolith aqua) and is also named on the plot, so no figure depends on color alone.

Standard library only:
    python3 tools/research/whitepaper_figures.py RUN-DIR... --out docs/research/figures
"""
import random
import statistics
import sys
from math import log10
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import confirmatory_report as cr  # noqa: E402  (the report's readers and statistics)

SEED = 1
COLOR = {"tessera": "#257de0", "hand-split": "#f47230", "monolith": "#00b894"}  # palette slots 1, 2, 3
NAME = {"tessera": "Tessera", "hand-split": "Hand-split", "monolith": "Monolith"}
INK, INK_2, GRID, AXIS, SURFACE = "#191919", "#666666", "#e6e6e6", "#b3b3b3", "#ffffff"
FONT = "font-family=\"-apple-system, 'Segoe UI', Helvetica, Arial, sans-serif\""


# --- a small SVG writer ----------------------------------------------------------------------------

class Svg:
    def __init__(self, width, height, title):
        self.width, self.height = width, height
        self.parts = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}" width="{width}" '
                      f'height="{height}" role="img" aria-label="{esc(title)}" {FONT}>',
                      f'<title>{esc(title)}</title>',
                      f'<rect width="{width}" height="{height}" fill="{SURFACE}"/>']

    def add(self, s):
        self.parts.append(s)

    def text(self, x, y, s, size=13, fill=INK, anchor="start", weight="400"):
        self.add(f'<text x="{x:.1f}" y="{y:.1f}" font-size="{size}" fill="{fill}" text-anchor="{anchor}" '
                 f'font-weight="{weight}">{esc(s)}</text>')

    def line(self, x1, y1, x2, y2, stroke, width=1.0, dash=None):
        d = f' stroke-dasharray="{dash}"' if dash else ""
        self.add(f'<line x1="{x1:.1f}" y1="{y1:.1f}" x2="{x2:.1f}" y2="{y2:.1f}" stroke="{stroke}" '
                 f'stroke-width="{width}"{d}/>')

    def polyline(self, pts, stroke):
        p = " ".join(f"{x:.1f},{y:.1f}" for x, y in pts)
        self.add(f'<polyline points="{p}" fill="none" stroke="{stroke}" stroke-width="2" '
                 f'stroke-linejoin="round" stroke-linecap="round"/>')

    def dot(self, x, y, fill, r=4.5):
        self.add(f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r}" fill="{fill}" stroke="{SURFACE}" stroke-width="2"/>')

    def write(self, path):
        path.write_text("\n".join(self.parts + ["</svg>"]) + "\n")


def esc(s):
    return str(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;")


def log_scale(lo, hi, a, b):
    """Map [lo, hi] on a log scale to pixels [a, b]."""
    return lambda v: a + (log10(v) - log10(lo)) / (log10(hi) - log10(lo)) * (b - a)


def spread(labels, gap):
    """Nudge end labels apart vertically: labels is [(y, ...)]; returns the new y values, in input order."""
    order = sorted(range(len(labels)), key=lambda i: labels[i][0])
    ys = [labels[i][0] for i in order]
    for i in range(1, len(ys)):
        ys[i] = max(ys[i], ys[i - 1] + gap)
    out = [0.0] * len(labels)
    for i, y in zip(order, ys):
        out[i] = y
    return out


def fmt_n(n):
    return f"{n:,}"


# --- the two scaling figures -----------------------------------------------------------------------

def scaling_figure(path, title, subtitle, series, unit_fmt, y_ticks, y_lo, y_hi, y_title):
    """Log-log lines of median against N, one per mode, labeled at their right ends."""
    W, H = 720, 440
    left, right, top, bottom = 76, 560, 92, 380
    svg = Svg(W, H, title)
    svg.text(24, 32, title, size=16, weight="600")
    svg.text(24, 54, subtitle, size=12.5, fill=INK_2)
    x = log_scale(7_000, 1_400_000, left, right)
    y = log_scale(y_lo, y_hi, bottom, top)
    for t in y_ticks:
        svg.line(left, y(t), right, y(t), GRID)
        svg.text(left - 8, y(t) + 4, unit_fmt(t), size=11.5, fill=INK_2, anchor="end")
    for t in (10_000, 100_000, 1_000_000):
        svg.line(x(t), bottom, x(t), bottom + 5, AXIS)
        svg.text(x(t), bottom + 20, fmt_n(t), size=11.5, fill=INK_2, anchor="middle")
    svg.line(left, bottom, right, bottom, AXIS)
    svg.text((left + right) / 2, bottom + 44, "Objects in the model (log scale)", size=12, fill=INK_2,
             anchor="middle")
    svg.add(f'<text transform="translate(22 {(top + bottom) / 2:.1f}) rotate(-90)" font-size="12" fill="{INK_2}" '
            f'text-anchor="middle">{esc(y_title)}</text>')
    ends = []
    for mode, points in series.items():
        pts = [(x(n), y(v)) for n, v in sorted(points.items())]
        svg.polyline(pts, COLOR[mode])
        for px, py in pts:
            svg.dot(px, py, COLOR[mode])
        n_last = max(points)
        ends.append((pts[-1][1], mode, points[n_last]))
    for (yy, mode, v), ly in zip(ends, spread(ends, 18)):
        svg.text(right + 14, ly + 4, f"{NAME[mode]}  {unit_fmt(v, end=True)}", size=12.5, fill=INK, weight="600")
        svg.line(right + 6, yy, right + 11, ly, AXIS)
    svg.write(path)


def mib(v, end=False):
    m = v / 2**20
    if end:
        return f"{m:.1f} MiB" if m < 100 else f"{m:,.0f} MiB"
    return f"{m:g} MiB"


def ms(v, end=False):
    m = v / 1e6
    if end:
        return f"{m:.1f} ms" if m < 100 else f"{m:,.0f} ms"
    return f"{m:g} ms"


def heap_vs_size(runs, out):
    run = cr.Run(cr.find(runs, "read-mix", "access_mode=plain", "hub=sharded"), {"heap_retained_delta"})
    series = {}
    for mode in cr.MODES:
        where = dict(experiment="read-mix", mode=mode, working_set="8", hub_policy="sharded", access_mode="plain",
                     heap_series="equal", locality="medium", implementation="dynamic")
        if mode != "monolith":
            where["eviction_budget"] = "64"
        per_size = run.forks("heap_retained_delta", **where)
        series[mode] = {n: statistics.median(v) for n, v in per_size.items()}
    ticks = [0.25 * 2**20, 2**20, 10 * 2**20, 100 * 2**20, 1000 * 2**20]
    scaling_figure(out / "fig-heap-vs-size.svg",
                   "Partitioning cuts the heap 29\u201338\u00d7 at 10\u2076 objects, but it still grows with the model",
                   "Retained heap in the read mix, 8 hot branches; split modes keep 64 partitions resident. "
                   "Plain access, SHARDED.",
                   series, mib, ticks, 0.2 * 2**20, 1200 * 2**20, "Retained heap (log scale)")
    return series


def save_vs_size(runs, out):
    run = cr.Run(cr.find(runs, "update-save", "change=A,S", "p.changes=1", "p.session=cold_open"), {"save_time"})
    series = {}
    for mode in cr.MODES:
        where = dict(experiment="update-save", mode=mode, hub_policy="sharded", access_mode="plain",
                     heap_series="equal", locality="medium", implementation="dynamic", change_kind="A",
                     changes="1", session="cold_open")
        per_size = run.forks("save_time", **where)
        series[mode] = {n: statistics.median(v) for n, v in per_size.items()}
    ticks = [1e6, 10e6, 100e6, 1000e6]
    scaling_figure(out / "fig-save-vs-size.svg",
                   "Saving one change: the monolith rewrites everything, the split modes do not",
                   "Save time after one attribute edit in one branch, in a session that opened the model cold. "
                   "Plain access, SHARDED.",
                   series, ms, ticks, 0.7e6, 3000e6, "Save time (log scale)")
    return series


# --- the overhead figure ---------------------------------------------------------------------------

def overhead_by_size(runs, out, rng):
    run = cr.Run(cr.find(runs, "partition-size-sweep"), {"read_latency_p95", "persist_time"})
    cells = {}
    for (key, metric), forks in run.cells.items():
        cell = dict(zip(cr.KEY, key))
        n = int(cell["model_size_objects"])
        if (cell["mode"] not in ("tessera", "hand-split") or cell["hub_policy"] != "sharded"
                or cell["access_mode"] != "plain" or cell["locality"] != "medium"
                or not 500_000 <= n <= cr.N_MAX):
            continue
        vals = [statistics.median(v) for v in forks.values()]
        cells[(metric, cell["mode"], int(cell["objects_per_partition"]))] = vals
    sizes = sorted({s for (_, _, s) in cells})
    ratios = {}
    for metric in ("read_latency_p95", "persist_time"):
        for s in sizes:
            ratios[(metric, s)] = cr.ratio_ci(cells[(metric, "tessera", s)], cells[(metric, "hand-split", s)], rng)

    title = "Tessera's overhead over a hand-written split is largest at fine partitions"
    W, H = 720, 436
    svg = Svg(W, H, title)
    svg.text(24, 32, title, size=16, weight="600")
    svg.text(24, 54, "Tessera \u00f7 hand-split at 10\u2076 objects, median with 95% interval. Plain access, "
             "SHARDED, equal byte budget.", size=12.5, fill=INK_2)
    top, bottom = 104, 340
    y = log_scale(0.8, 10, bottom, top)
    panels = [("read_latency_p95", "p95 read latency", 76, 352), ("persist_time", "Persist the whole model", 424, 700)]
    for metric, label, left, right in panels:
        svg.text(left, top - 18, label, size=13, weight="600")
        for t in (1, 2, 5, 10):
            svg.line(left, y(t), right, y(t), GRID)
            svg.text(left - 8, y(t) + 4, f"{t}\u00d7", size=11.5, fill=INK_2, anchor="end")
        svg.line(left, y(1), right, y(1), AXIS, width=1.25)
        svg.line(left, y(1.25), right, y(1.25), AXIS, dash="4 4")
        step = (right - left) / len(sizes)
        for i, s in enumerate(sizes):
            cx = left + step * (i + 0.5)
            r, lo, hi = ratios[(metric, s)]
            svg.line(cx, y(lo), cx, y(hi), COLOR["tessera"], width=2)
            svg.dot(cx, y(r), COLOR["tessera"], r=5.5)
            svg.text(cx + 12, y(r) + 4, f"{r:.2f}\u00d7", size=12.5, weight="600")
            svg.text(cx, bottom + 20, fmt_n(s), size=11.5, fill=INK_2, anchor="middle")
        svg.line(left, bottom, right, bottom, AXIS)
        svg.text((left + right) / 2, bottom + 42, "Objects in a partition", size=12, fill=INK_2, anchor="middle")
    svg.text(24, H - 30, "Solid line: the same as the hand-split. Dashed line: 25% over it, where the plan makes "
             "Tessera's overhead", size=11, fill=INK_2)
    svg.text(24, H - 14, "a headline finding. Most intervals are narrower than their dot.", size=11, fill=INK_2)
    svg.write(out / "fig-overhead-by-size.svg")
    return ratios


def main(argv):
    out = Path(argv[argv.index("--out") + 1])
    runs = [Path(a) for a in argv[1:] if Path(a).is_dir() and (Path(a) / "environment.json").exists()]
    out.mkdir(parents=True, exist_ok=True)
    rng = random.Random(SEED)
    heap = heap_vs_size(runs, out)
    save = save_vs_size(runs, out)
    over = overhead_by_size(runs, out, rng)
    for name, series, unit in (("heap", heap, 2**20), ("save", save, 1e6)):
        for mode, pts in series.items():
            print(name, mode, {n: round(v / unit, 2) for n, v in sorted(pts.items())})
    for k, v in sorted(over.items()):
        print("overhead", k, tuple(round(x, 2) for x in v))
    print(f"wrote three figures to {out}")


if __name__ == "__main__":
    main(sys.argv)
