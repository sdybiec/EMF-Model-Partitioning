#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Summarise a heap-breakdown run (docs/research/experiment-plan.md, workstream 4).

Reads a run's measurements.csv and prints, per mode, hub policy, objects per partition (s), R and
checkpoint, each term's median over forks at every model size and its slope over N: Theil-Sen over the
per-fork values of log(term) against log(N), with a percentile bootstrap 95% interval (forks resampled
within each size; the plan's Statistics section). Where the run has the partition-size factor (more
than one s at R = 0), it also fits each term, per mode, hub policy and checkpoint, as a + b*N + c*P
over the cells' medians (N objects, P branch partitions) and prints b, bytes per object, and c, bytes
per partition, each with a bootstrap interval. With one fork per cell every interval is a point.

    python3 tools/heap_breakdown_report.py RUN-DIR [--out DIR] [--access-mode plain|emf_transaction]

A run since the EMF Transaction arm measures both access modes; --access-mode keeps one of them, so that
a fit is not taken over both (H1b is judged under plain access). Without it every row is read, as before.

With --out it writes, into DIR:
    memory-decomposition.csv     every term per cell and size: median, quartiles, range, forks, and the
                                 cell's slope with its interval
    per-object-partition.csv     the a + b*N + c*P fits with their intervals
    heap-breakdown-<mode>.svg    one stacked-area figure per mode: the terms against N at s = 89, R = 0,
                                 one panel per hub policy and checkpoint
"""
import csv
import math
import random
import statistics
import sys
from collections import defaultdict
from pathlib import Path

TERMS = ["heap_used", "M_metadata", "M_resident", "M_resident.objects", "M_resident.stubs",
         "M_resident.evicted_subtree", "M_application", "M_residual", "dump_intern_pools", "stubs"]
FIT_TERMS = ["heap_used", "M_metadata", "M_resident", "M_resident.objects", "M_resident.stubs",
             "M_residual", "dump_intern_pools"]
CHECKPOINTS = ["cold", "touched", "evicted"]
RESAMPLES = 2000
SEED = 1


# --- statistics ----------------------------------------------------------------------------------

def quantile(sorted_values, p):
    """Linear-interpolated quantile of an already sorted list."""
    if not sorted_values:
        return float("nan")
    pos = (len(sorted_values) - 1) * p
    lo = math.floor(pos)
    hi = math.ceil(pos)
    return sorted_values[lo] + (sorted_values[hi] - sorted_values[lo]) * (pos - lo)


def theil_sen(points):
    """Theil-Sen slope: the median of the pairwise slopes between points at different x; None if none."""
    slopes = []
    for i in range(len(points)):
        for j in range(i + 1, len(points)):
            (x1, y1), (x2, y2) = points[i], points[j]
            if x1 != x2:
                slopes.append((y2 - y1) / (x2 - x1))
    return statistics.median(slopes) if slopes else None


def log_points(per_size):
    """(log N, log value) for every fork's value; None if any value is not positive."""
    pts = []
    for n, forks in per_size.items():
        for v in forks:
            if v <= 0:
                return None
            pts.append((math.log(n), math.log(v)))
    return pts


def slope_with_interval(per_size, rng):
    """Theil-Sen slope over per-fork values, and a percentile bootstrap 95% interval (forks resampled
    within each size). (None, None, None) if a value is not positive or there is one size."""
    if len(per_size) < 2:
        return None, None, None
    pts = log_points(per_size)
    if pts is None:
        return None, None, None
    estimate = theil_sen(pts)
    if all(len(forks) == 1 for forks in per_size.values()):
        return estimate, estimate, estimate
    boot = []
    for _ in range(RESAMPLES):
        resampled = {n: [rng.choice(forks) for _ in forks] for n, forks in per_size.items()}
        boot.append(theil_sen(log_points(resampled)))
    boot.sort()
    return estimate, quantile(boot, 0.025), quantile(boot, 0.975)


def solve3(m, v):
    """Solve the 3x3 system m x = v by Cramer's rule; None if singular."""
    def det(a):
        return (a[0][0] * (a[1][1] * a[2][2] - a[1][2] * a[2][1])
                - a[0][1] * (a[1][0] * a[2][2] - a[1][2] * a[2][0])
                + a[0][2] * (a[1][0] * a[2][1] - a[1][1] * a[2][0]))
    d = det(m)
    if abs(d) < 1e-9 * max(abs(x) for r in m for x in r) ** 3:
        return None
    out = []
    for i in range(3):
        mi = [[v[r] if c == i else m[r][c] for c in range(3)] for r in range(3)]
        out.append(det(mi) / d)
    return out


def fit_abc(pts):
    """Least squares of y = a + b*N + c*P over (N, P, y); (a, b, c) or None. Scaled for conditioning."""
    m = [[0.0] * 3 for _ in range(3)]
    v = [0.0] * 3
    for n, p, y in pts:
        x = (1.0, n / 1e6, p / 1e4)
        for i in range(3):
            v[i] += x[i] * y
            for j in range(3):
                m[i][j] += x[i] * x[j]
    coef = solve3(m, v)
    return None if coef is None else (coef[0], coef[1] / 1e6, coef[2] / 1e4)


# --- reading -------------------------------------------------------------------------------------

def read(run, access_mode=None):
    """(mode, hub, s, R, metric, N) -> [value per fork], of one access mode if `access_mode` is given."""
    values = defaultdict(list)
    with open(f"{run}/measurements.csv", newline="") as f:
        for row in csv.DictReader(f):
            if row["experiment"] != "heap-breakdown":
                continue
            if access_mode is not None and row.get("access_mode", "plain") != access_mode:
                continue
            key = (row["mode"], row["hub_policy"], row["objects_per_partition"], row["application_held"],
                   row["metric"], int(row["model_size_objects"]))
            values[key].append(float(row["value"]))
    return values


# --- tables --------------------------------------------------------------------------------------

def report(values, rng):
    """Print the per-cell tables; return the memory-decomposition rows."""
    cells = sorted({k[:4] for k in values}, key=lambda c: (c[0], c[1], int(c[2]), int(c[3])))
    rows = []
    for mode, hub, s, r in cells:
        cell = (mode, hub, s, r)
        sizes = sorted({k[5] for k in values if k[:4] == cell})
        print(f"\n{mode}, {hub}, s = {s}, R = {r}")
        runtime = [statistics.median(values[cell + ("M_runtime", n)]) for n in sizes]
        print("  M_runtime".ljust(44) + "".join(f"{v / 2**20:>12.2f}" for v in runtime) + "  MiB")
        for at in CHECKPOINTS:
            print(f"  @{at}".ljust(44) + "".join(f"{n:>12,}" for n in sizes) + "   slope [95% interval]")
            kinds = sorted({k[4][:-len(at) - 1] for k in values if k[:4] == cell
                            and k[4].startswith("M_metadata.") and k[4].endswith("@" + at)})
            for term in TERMS + kinds:
                metric = f"{term}@{at}"
                per_size = {n: values[cell + (metric, n)] for n in sizes if cell + (metric, n) in values}
                if not per_size:
                    continue
                b, lo, hi = slope_with_interval(per_size, rng)
                for n in sizes:
                    forks = sorted(per_size.get(n, []))
                    if forks:
                        rows.append([mode, hub, s, r, at, term, n, len(forks), statistics.median(forks),
                                     quantile(forks, 0.25), quantile(forks, 0.75), forks[0], forks[-1],
                                     fmt3(b), fmt3(lo), fmt3(hi)])
                med = [statistics.median(per_size[n]) if n in per_size else 0.0 for n in sizes]
                if term in kinds and max(med) < 4096:
                    continue  # metadata kinds under 4 KiB at every size: in the CSV only
                unit = "" if term == "stubs" else " MiB"
                shown = med if term == "stubs" else [v / 2**20 for v in med]
                fmt = "{:>12,.0f}" if term == "stubs" else "{:>12.3f}"
                interval = f"   {b:5.2f} [{lo:5.2f}, {hi:5.2f}]" if b is not None else "      -"
                print(f"    {term}{unit}".ljust(44) + "".join(fmt.format(v) for v in shown) + interval)
        for once in ("M_runtime", "branch_partitions", "pass_branches"):
            for n in sizes:
                forks = sorted(values.get(cell + (once, n), []))
                if forks:
                    rows.append([mode, hub, s, r, "", once, n, len(forks), statistics.median(forks),
                                 quantile(forks, 0.25), quantile(forks, 0.75), forks[0], forks[-1], "", "", ""])
    return rows


def fmt3(x):
    return "" if x is None else f"{x:.3f}"


def fits(values, rng):
    """Print and return the a + b*N + c*P fits, with bootstrap intervals for b and c."""
    groups = sorted({(k[0], k[1]) for k in values if k[3] == "0"})
    out = []
    printed = False
    for mode, hub in groups:
        cells = sorted({(k[2], k[5]) for k in values if k[:2] == (mode, hub) and k[3] == "0"})
        if len({s for s, _ in cells}) < 2:
            continue
        if not printed:
            print("\nPer object and per partition: term = a + b*N + c*P over the R = 0 cells (medians),"
                  " 95% bootstrap intervals")
            printed = True
        print(f"\n{mode}, {hub}: {len(cells)} cells".ljust(44) + "b B/object [interval]      c B/partition [interval]")
        for at in CHECKPOINTS:
            for term in FIT_TERMS:
                data = []
                for s, n in cells:
                    key = (mode, hub, s, "0", f"{term}@{at}", n)
                    pkey = (mode, hub, s, "0", "branch_partitions", n)
                    if key in values and pkey in values:
                        data.append((n, statistics.median(values[pkey]), values[key]))
                if len(data) < 4:
                    continue
                coef = fit_abc([(n, p, statistics.median(forks)) for n, p, forks in data])
                if coef is None:
                    continue
                # How well a + b*N + c*P describes the cells: the largest share of a cell's median it leaves
                # unexplained (H1b's adequacy test, docs/research/experiment-plan.md).
                residual = max(abs(statistics.median(forks) - (coef[0] + coef[1] * n + coef[2] * p))
                               / abs(statistics.median(forks)) for n, p, forks in data if statistics.median(forks))
                if all(len(forks) == 1 for _, _, forks in data):
                    blo = bhi = coef[1]
                    clo = chi = coef[2]
                else:
                    bs, cs = [], []
                    for _ in range(RESAMPLES):
                        sample = [(n, p, statistics.median([rng.choice(forks) for _ in forks]))
                                  for n, p, forks in data]
                        c = fit_abc(sample)
                        if c is not None:
                            bs.append(c[1])
                            cs.append(c[2])
                    bs.sort()
                    cs.sort()
                    blo, bhi, clo, chi = quantile(bs, 0.025), quantile(bs, 0.975), quantile(cs, 0.025), quantile(cs, 0.975)
                print(f"  {term}@{at}".ljust(44) + f"{coef[1]:7.1f} [{blo:7.1f}, {bhi:7.1f}]   "
                      f"{coef[2]:9.1f} [{clo:9.1f}, {chi:9.1f}]   residual <= {residual:.1%}")
                out.append([mode, hub, at, term, len(data), f"{coef[0]:.0f}", f"{coef[1]:.2f}", f"{blo:.2f}",
                            f"{bhi:.2f}", f"{coef[2]:.1f}", f"{clo:.1f}", f"{chi:.1f}", f"{residual:.4f}"])
    return out


# --- figures -------------------------------------------------------------------------------------

# Stacked bottom to top. Colours: the validated categorical order (slots 1-7), CVD-safe for adjacent
# pairs, so for neighbouring layers of a stack; the dark column is the same hues stepped for the dark
# surface.
LAYERS = [
    ("M_runtime", "Runtime", "#257de0", "#338ced"),
    ("M_metadata", "Metadata", "#f47230", "#e76624"),
    ("M_resident.objects", "Resident objects", "#00b894", "#00a888"),
    ("M_resident.stubs", "Proxy stubs", "#f2a600", "#d28e05"),
    ("M_resident.evicted_subtree", "Evicted trees", "#ee7fac", "#e24d8b"),
    ("M_application", "Application-held", "#008a17", "#0aac23"),
    ("M_residual", "Residual", "#6a4ce2", "#9887ef"),
]


def figure(values, mode, out_path):
    """One stacked-area SVG for `mode`: terms against N (log scale) at s = 89, R = 0, one panel per hub
    policy (rows) and checkpoint (columns). A negative residual is drawn as 0 (noted in the caption)."""
    hubs = sorted({k[1] for k in values if k[0] == mode and k[2] == "89" and k[3] == "0"})
    if not hubs:
        return False
    pw, ph = 300, 210  # panel plot area
    ml, mt, gap_x, gap_y = 64, 84, 40, 70
    width = ml + len(CHECKPOINTS) * pw + (len(CHECKPOINTS) - 1) * gap_x + 170
    height = mt + len(hubs) * ph + (len(hubs) - 1) * gap_y + 70
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}" width="{width}" '
             f'height="{height}" role="img" aria-labelledby="t d" font-family="system-ui, sans-serif">',
             "<style>",
             ":root{--surface:#ffffff;--ink:#191919;--ink2:#666666;--grid:#e7e7e7}",
             "".join(f".l{i}{{fill:{light}}}" for i, (_, _, light, _) in enumerate(LAYERS)),
             "@media (prefers-color-scheme: dark){:root{--surface:#191919;--ink:#efefef;--ink2:#9c9c9c;"
             "--grid:#303030}" + "".join(f".l{i}{{fill:{dark}}}" for i, (_, _, _, dark) in enumerate(LAYERS)) + "}"]
    parts += ["text{fill:var(--ink)} .s{fill:var(--ink2);font-size:11px} .g{stroke:var(--grid);stroke-width:1}",
              ".band{stroke:var(--surface);stroke-width:1.5;stroke-linejoin:round}",
              "</style>",
              f'<rect width="{width}" height="{height}" fill="var(--surface)"/>',
              f'<title id="t">Heap terms against model size, {mode}</title>',
              f'<desc id="d">Stacked areas of the heap terms (MiB) against model size N on a log scale, '
              f'89 objects a partition, R = 0, per hub policy and checkpoint.</desc>',
              f'<text x="{ml}" y="24" font-size="16" font-weight="600">Heap by term against model size: '
              f'{mode}</text>',
              f'<text x="{ml}" y="42" class="s">MiB, stacked; N on a log scale; 89 objects a partition, R = 0;'
              f' medians over forks</text>']
    for row, hub in enumerate(hubs):
        cell = (mode, hub, "89", "0")
        sizes = sorted({k[5] for k in values if k[:4] == cell})
        if len(sizes) < 2:
            continue
        stacks = {}
        for at in CHECKPOINTS:
            for n in sizes:
                layer_values = []
                for metric, _, _, _ in LAYERS:
                    key = cell + ((metric if metric == "M_runtime" else f"{metric}@{at}"), n)
                    v = statistics.median(values[key]) if key in values else 0.0
                    layer_values.append(max(v, 0.0) / 2**20)
                stacks[(at, n)] = layer_values
        ymax = max(sum(v) for v in stacks.values())
        ymax = nice_ceiling(ymax)
        lx0, lx1 = math.log10(sizes[0]), math.log10(sizes[-1])
        for col, at in enumerate(CHECKPOINTS):
            x0 = ml + col * (pw + gap_x)
            y0 = mt + row * (ph + gap_y)

            def px(n):
                return x0 + (math.log10(n) - lx0) / (lx1 - lx0) * pw

            def py(v):
                return y0 + ph - v / ymax * ph
            for t in range(5):
                gy = y0 + ph - t / 4 * ph
                parts.append(f'<line class="g" x1="{x0}" x2="{x0 + pw}" y1="{gy:.1f}" y2="{gy:.1f}"/>')
                if col == 0:
                    parts.append(f'<text class="s" x="{x0 - 6}" y="{gy + 4:.1f}" text-anchor="end">'
                                 f'{ymax * t / 4:g}</text>')
            base = [0.0] * len(sizes)
            for i, (metric, label, _, _) in enumerate(LAYERS):
                top = [base[j] + stacks[(at, n)][i] for j, n in enumerate(sizes)]
                if max(t - b for t, b in zip(top, base)) <= 0:
                    base = top
                    continue
                path = " ".join(f"{px(n):.1f},{py(top[j]):.1f}" for j, n in enumerate(sizes))
                back = " ".join(f"{px(n):.1f},{py(base[j]):.1f}" for j, n in reversed(list(enumerate(sizes))))
                tip = "; ".join(f"N={n:,}: {stacks[(at, n)][i]:.2f} MiB" for n in sizes)
                parts.append(f'<polygon class="l{i} band" points="{path} {back}"><title>{label} ({at}, {hub}): '
                             f'{tip}</title></polygon>')
                base = top
            for n in sizes:
                parts.append(f'<text class="s" x="{px(n):.1f}" y="{y0 + ph + 16}" text-anchor="middle">'
                             f'{short(n)}</text>')
            parts.append(f'<text x="{x0}" y="{y0 - 10}" font-size="13" font-weight="600">{hub}, {at}</text>')
    # legend, top to bottom in stack order (top layer first)
    lx = ml + len(CHECKPOINTS) * pw + (len(CHECKPOINTS) - 1) * gap_x + 24
    for k, (i, (_, label, _, _)) in enumerate(reversed(list(enumerate(LAYERS)))):
        ly = mt + 6 + k * 22
        parts.append(f'<rect class="l{i}" x="{lx}" y="{ly}" width="14" height="14" rx="3"/>')
        parts.append(f'<text x="{lx + 20}" y="{ly + 12}" font-size="12">{label}</text>')
    parts.append(f'<text class="s" x="{ml}" y="{height - 14}">A negative residual is drawn as 0. '
                 f'Runtime is the settled heap before the model opens.</text>')
    parts.append("</svg>")
    Path(out_path).write_text("\n".join(p for p in parts if p != "") + "\n")
    return True


def nice_ceiling(v):
    if v <= 0:
        return 1
    exp = 10 ** math.floor(math.log10(v))
    for step in (1, 2, 2.5, 5, 10):
        if step * exp >= v:
            return step * exp
    return 10 * exp


def short(n):
    for div, suffix in ((1_000_000, "M"), (1_000, "k")):
        if n >= div:
            return f"{n / div:g}{suffix}" if n % div == 0 else f"{n / div:.1f}{suffix}".replace(".0" + suffix, suffix)
    return str(n)


# --- main ----------------------------------------------------------------------------------------

def main(argv):
    run = argv[1]
    out = Path(argv[argv.index("--out") + 1]) if "--out" in argv else None
    access_mode = argv[argv.index("--access-mode") + 1] if "--access-mode" in argv else None
    values = read(run, access_mode)
    rows = report(values, random.Random(SEED))
    fit_rows = fits(values, random.Random(SEED))
    if out is None:
        return
    out.mkdir(parents=True, exist_ok=True)
    with open(out / "memory-decomposition.csv", "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["mode", "hub_policy", "objects_per_partition", "application_held", "checkpoint", "term",
                    "model_size_objects", "forks", "median", "q25", "q75", "min", "max",
                    "slope", "slope_lo95", "slope_hi95"])
        w.writerows(rows)
    with open(out / "per-object-partition.csv", "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["mode", "hub_policy", "checkpoint", "term", "cells", "a_bytes", "b_bytes_per_object",
                    "b_lo95", "b_hi95", "c_bytes_per_partition", "c_lo95", "c_hi95", "max_residual_share"])
        w.writerows(fit_rows)
    for mode in sorted({k[0] for k in values}):
        figure(values, mode, out / f"heap-breakdown-{mode}.svg")


if __name__ == "__main__":
    main(sys.argv)
