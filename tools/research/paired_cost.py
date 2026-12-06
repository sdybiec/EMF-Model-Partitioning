#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Paired comparison of two arms of one run, cell by cell, and of their slopes over model size.

Reads the raw output of a run in which every cell ran under two values of one column, side by side, as
the runner's repeated --implementation dynamic --implementation generated gives them
(docs/research/results/raw/<run-id>/), and writes docs/research/results/derived/<run-id>/<column>-cost.md
and <column>-cost.csv; with --other, <column>-<other>-cost.md and .csv, so one run can be paired several ways.

    python3 tools/research/paired_cost.py docs/research/results/raw/<run-id> \\
        --by implementation --baseline dynamic --other generated

A cell's variant is a column too: --by variant --baseline "" --other xmi_sidecars pairs Tessera's sidecars in XMI
against .properties (ADR 0017), which have no variant; an empty arm is shown as "none".

For each cell, in every mode, and each metric of its experiment:

- a fork's value is the median of its measured iterations, because iterations inside one JVM are not
  independent samples; each side's value is the median over its forks;
- the ratio is the other arm over the baseline, with a 95% percentile bootstrap interval that resamples
  each side's forks (10,000 resamples, seeded per cell); a side with one fork has no interval, and a
  baseline of 0, such as a save that writes no sidecar, no ratio.

Then, per experiment, metric, mode and access mode, the ratios pooled over cells: their geometric mean, with a
bootstrap interval that resamples every cell's forks, or the cells where a side has one fork (2,000 resamples).

And the slopes: for each series of cells that differ only in model size, the Theil-Sen slope of log value
against log size under each arm, with a bootstrap interval over forks within each size. These are the
experiment plan's primary outcomes when the run is restricted to their cells (H1: Tessera's retained heap
in the read mix; H2: the save time in update and save; H3: against partition size, at one N, the cells
differ in size per partition, not N, and the slope is not reported).

Standard library only.
"""

import argparse
import csv
import math
import random
import statistics
import zlib
from collections import defaultdict
from pathlib import Path

METRICS = {
    "cold-start": [("open_first_access_time", "time"), ("heap_retained_delta", "memory")],
    "cold-random-read": [("open_read_time", "time"), ("heap_retained_delta", "memory")],
    "read-mix": [("op_time_p95", "time"), ("read_mix_time", "time"), ("heap_retained_delta", "memory")],
    "update-save": [("save_time", "time"), ("update_save_time", "time"), ("bytes_written", "bytes"),
                    ("files_written", "count"), ("sidecar_bytes_written", "bytes"), ("sidecar_files_written", "count")],
    "partition-size-sweep": [("persist_time", "time"), ("read_latency_p95", "time"),
                             ("heap_retained_delta", "memory")],
    "eviction-budget": [("read_time", "time"), ("heap_used_after", "memory")],
}
NOT_CELL = {"fork", "iteration", "metric", "value", "unit"}
SIZE = "model_size_objects"
RESAMPLES = 10_000
POOLED_RESAMPLES = 2_000
SLOPE_RESAMPLES = 2_000


def median(values):
    return statistics.median(values)


def quantile(sorted_values, p):
    pos = (len(sorted_values) - 1) * p
    lo, hi = math.floor(pos), math.ceil(pos)
    return sorted_values[lo] + (sorted_values[hi] - sorted_values[lo]) * (pos - lo)


def load(run, by):
    """(cell, arm, metric) -> per-fork medians, and the cell columns in order."""
    per_fork = defaultdict(list)
    with open(run / "measurements.csv", newline="") as f:
        reader = csv.DictReader(f)
        columns = [c for c in reader.fieldnames if c not in NOT_CELL and c != by]
        for row in reader:
            metrics = dict(METRICS.get(row["experiment"], []))
            if row["metric"] not in metrics:
                continue
            cell = tuple(row[c] for c in columns)
            per_fork[(cell, row[by], row["metric"], row["fork"])].append(float(row["value"]))
    forks = defaultdict(list)
    for (cell, arm, metric, _), values in per_fork.items():
        forks[(cell, arm, metric)].append(median(values))
    return forks, columns


def bootstrap_ratio(other, base, seed):
    if len(other) < 2 or len(base) < 2:
        return float("nan"), float("nan")
    rng = random.Random(seed)
    ratios = sorted(median([rng.choice(other) for _ in other]) / m
                    for m in (median([rng.choice(base) for _ in base]) for _ in range(RESAMPLES)) if m)
    if not ratios:  # a baseline of zero, e.g. no sidecar bytes written: a ratio has no meaning
        return float("nan"), float("nan")
    return quantile(ratios, 0.025), quantile(ratios, 0.975)


def pooled(cells, forks, metric, arms, seed):
    base, other = arms

    def log_ratio(c, pick):
        return math.log(median(pick(forks[(c, other, metric)])) / median(pick(forks[(c, base, metric)])))

    rng = random.Random(seed)
    estimate = math.exp(statistics.mean(log_ratio(c, lambda v: v) for c in cells))
    if all(len(forks[(c, arm, metric)]) >= 2 for c in cells for arm in arms):
        draws = [math.exp(statistics.mean(log_ratio(c, lambda v: [rng.choice(v) for _ in v]) for c in cells))
                 for _ in range(POOLED_RESAMPLES)]
        over = "forks"
    else:
        logs = [log_ratio(c, lambda v: v) for c in cells]
        draws = [math.exp(statistics.mean(rng.choice(logs) for _ in logs)) for _ in range(POOLED_RESAMPLES)]
        over = "cells"
    draws.sort()
    return estimate, quantile(draws, 0.025), quantile(draws, 0.975), over


def theil_sen(points):
    slopes = [(y2 - y1) / (x2 - x1) for i, (x1, y1) in enumerate(points) for (x2, y2) in points[i + 1:] if x1 != x2]
    return statistics.median(slopes) if slopes else None


def slope(per_size, seed):
    """Theil-Sen slope of log value on log size, with a bootstrap interval over forks; None if it cannot be had."""
    if len(per_size) < 2 or any(v <= 0 for forks in per_size.values() for v in forks):
        return None

    def points(sample):
        return [(math.log(n), math.log(v)) for n, forks in sample.items() for v in forks]

    estimate = theil_sen(points(per_size))
    if all(len(forks) == 1 for forks in per_size.values()):
        return estimate, float("nan"), float("nan")
    rng = random.Random(seed)
    draws = sorted(theil_sen(points({n: [rng.choice(f) for _ in f] for n, f in per_size.items()}))
                   for _ in range(SLOPE_RESAMPLES))
    return estimate, quantile(draws, 0.025), quantile(draws, 0.975)


def fmt(value, kind):
    if kind == "memory":
        return f"{value / 1024:,.0f} KiB"
    if kind == "bytes":
        return f"{value:,.0f} B"
    if kind == "count":
        return f"{value:,.1f}"
    return f"{value / 1e6:,.2f} ms"


def ratio_cell(row):
    """The ratio and its interval; none where the baseline is 0, a save that writes no sidecar."""
    if math.isnan(row["ratio"]):
        return "– (baseline 0)"
    return f"{row['ratio']:.3f} {interval(row['ratio_low'], row['ratio_high'])}"


def interval(low, high):
    return "(one fork)" if math.isnan(low) else f"({low:.3f}–{high:.3f})"


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("run", type=Path, help="docs/research/results/raw/<run-id>")
    parser.add_argument("--by", default="implementation", help="the column that tells the arms apart")
    parser.add_argument("--baseline", default="dynamic", help="the arm the other is divided by")
    parser.add_argument("--other", help="the other arm (default: generated); named in the output files when given")
    args = parser.parse_args()
    arms = (args.baseline, args.other or "generated")
    stem = f"{args.by}-cost" if args.other is None else f"{args.by}-{args.other}-cost"
    shown = tuple(arm or "none" for arm in arms)
    forks, columns = load(args.run, args.by)
    col = {c: i for i, c in enumerate(columns)}
    cells = sorted({key[0] for key in forks})
    kinds = {m: k for metrics in METRICS.values() for m, k in metrics}

    def label(cell, experiment_cells):
        varying = [c for c in columns if c not in ("experiment", "mode", "access_mode", SIZE)
                   and len({other[col[c]] for other in experiment_cells}) > 1]
        return ", ".join(f"{c} {cell[col[c]]}" for c in varying if cell[col[c]]) or "–"

    rows = []
    for cell in cells:
        experiment = cell[col["experiment"]]
        for metric, kind in METRICS[experiment]:
            base, other = forks.get((cell, arms[0], metric)), forks.get((cell, arms[1], metric))
            if not base or not other:
                continue
            b, o = median(base), median(other)
            low, high = bootstrap_ratio(other, base, zlib.crc32(repr((cell, metric)).encode()))
            rows.append({**{c: cell[col[c]] for c in columns}, "metric": metric, "kind": kind,
                         "forks_" + arms[0]: len(base), "forks_" + arms[1]: len(other),
                         arms[0]: b, arms[1]: o, "ratio": o / b if b else float("nan"),
                         "ratio_low": low, "ratio_high": high, "difference": o - b})
    if not rows:
        raise SystemExit(f"no cell ran under both {arms[0]} and {arms[1]} of {args.by}")
    out = args.run.parent.parent / "derived" / args.run.name
    out.mkdir(parents=True, exist_ok=True)
    with open(out / f"{stem}.csv", "w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)

    lines = ["<!-- SPDX-License-Identifier: EPL-2.0 -->", "",
             f"# {args.by}: {shown[1]} against {shown[0]}, run `{args.run.name}`", "",
             f"Each cell ran under both, side by side. A side's value is the median over forks of each fork's "
             f"median; the ratio is {shown[1]} over {shown[0]}, with a 95% bootstrap interval. Written by "
             f"`tools/research/paired_cost.py`.", ""]
    experiments = sorted({r["experiment"] for r in rows})
    for experiment in experiments:
        for metric, kind in METRICS[experiment]:
            selected = [r for r in rows if r["experiment"] == experiment and r["metric"] == metric]
            if not selected:
                continue
            lines += [f"## {experiment}: `{metric}`", "",
                      f"| Mode | Access | Objects | Cell | Forks | {shown[0]} | {shown[1]} | ratio (95% CI) |",
                      "|---|---|--:|---|--:|--:|--:|--:|"]
            for r in selected:
                cell = tuple(r[c] for c in columns)
                # Labelled by what differs between this mode's cells only.
                experiment_cells = [c for c in cells if c[col["experiment"]] == experiment
                                    and c[col["mode"]] == r["mode"]]
                lines.append(f"| {r['mode']}{' (' + r['heap_series'] + ' heap)' if r['mode'] == 'monolith' else ''} "
                             f"| {r['access_mode']} | {int(r[SIZE]):,} | {label(cell, experiment_cells)} | "
                             f"{r['forks_' + arms[0]]} + {r['forks_' + arms[1]]} | {fmt(r[arms[0]], kind)} | "
                             f"{fmt(r[arms[1]], kind)} | {ratio_cell(r)} |")
            lines.append("")

    lines += ["## Pooled over cells", "",
              "The geometric mean of the cells' ratios, with a 95% bootstrap interval over every cell's forks, or "
              "over the cells where a side has one fork. A cell whose value is 0 under either arm (a save that "
              "writes no sidecar) has no ratio, and is left out.", "",
              "| Experiment | Metric | Mode | Access | Cells | ratio (95% CI) | Resampled |", "|---|---|---|---|--:|--:|---|"]
    for experiment in experiments:
        for metric, _ in METRICS[experiment]:
            groups = defaultdict(list)
            for c in cells:
                if c[col["experiment"]] == experiment and all((c, arm, metric) in forks for arm in arms) \
                        and all(median(forks[(c, arm, metric)]) > 0 for arm in arms):
                    groups[(c[col["mode"]], c[col["access_mode"]])].append(c)
            for (mode, access), group in sorted(groups.items()):
                est, low, high, over = pooled(group, forks, metric, arms,
                                              zlib.crc32(repr((experiment, metric, mode, access)).encode()))
                lines.append(f"| {experiment} | `{metric}` | {mode} | {access} | {len(group)} | "
                             f"{est:.3f} ({low:.3f}–{high:.3f}) | {over} |")
    lines.append("")

    slope_lines = []
    for experiment in experiments:
        for metric, _ in METRICS[experiment]:
            series = defaultdict(lambda: defaultdict(dict))
            for c in cells:
                if c[col["experiment"]] != experiment:
                    continue
                key = tuple(v for i, v in enumerate(c) if columns[i] != SIZE)
                for arm in arms:
                    if (c, arm, metric) in forks:
                        series[key][arm][int(c[col[SIZE]])] = forks[(c, arm, metric)]
            for key, by_arm in sorted(series.items()):
                if any(len(by_arm.get(arm, {})) < 2 for arm in arms):
                    continue
                named = dict(zip([c for c in columns if c != SIZE], key))
                fitted = [slope(by_arm[arm], zlib.crc32(repr((key, arm, metric)).encode())) for arm in arms]
                if None in fitted:
                    continue
                varying = ", ".join(f"{c} {named[c]}" for c in ("hub_policy", "working_set", "eviction_budget",
                                                                "change_kind", "heap_series") if named.get(c))
                slope_lines.append(
                    f"| {experiment} | `{metric}` | {named['mode']} | {named['access_mode']} | {varying} | "
                    + " | ".join(f"{s:.3f} {interval(lo, hi)}" for s, lo, hi in fitted)
                    + f" | {fitted[1][0] - fitted[0][0]:+.3f} |")
    if slope_lines:
        lines += ["## Slopes over model size", "",
                  "Theil–Sen slope of log value against log model size, per series of cells that differ only in "
                  "size, under each arm, with a 95% bootstrap interval over forks within each size.", "",
                  f"| Experiment | Metric | Mode | Access | Series | {shown[0]} | {shown[1]} | difference |",
                  "|---|---|---|---|---|--:|--:|--:|"] + slope_lines + [""]
    (out / f"{stem}.md").write_text("\n".join(lines))
    print(out / f"{stem}.md")


if __name__ == "__main__":
    main()
