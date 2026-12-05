#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Bookkeeping cost report: ADR 0015's EMF bookkeeping against today's maps, cell by cell.

Reads the raw output of a run made with the runner's --bookkeeping map --bookkeeping emf
(docs/research/results/raw/<run-id>/), and writes docs/research/results/derived/<run-id>/
bookkeeping-cost.md and bookkeeping-cost.csv.

A Tessera cell under the EMF model has the variant emf_bookkeeping; its twin under the maps has none.
For each pair and metric:

- a fork's value is the median of its measured iterations (one, for the cold scenarios), because
  iterations inside one JVM are not independent samples;
- each side's value is the median over its forks (type 7);
- the ratio is EMF over maps, with a 95% interval from a seeded percentile bootstrap that resamples
  each side's forks independently (10,000 resamples); for memory the difference is given as well.

Then, per metric and access mode, the ratios pooled over cells: their geometric mean, with a 95% interval from
the same bootstrap applied to every cell at once (2,000 resamples).

Standard library only:  python3 tools/research/bookkeeping_cost.py docs/research/results/raw/<run-id>
"""

import csv
import math
import random
import statistics
import sys
import zlib
from collections import defaultdict
from pathlib import Path

METRICS = {
    "cold-start": [("open_first_access_time", "time"), ("heap_retained_delta", "memory")],
    "update-save": [("update_save_time", "time"), ("save_time", "time")],  # the scenario records no heap
}
EMF = "emf_bookkeeping"
RESAMPLES = 10_000
POOLED_RESAMPLES = 2_000


def median(values):
    return statistics.median(values)


def bootstrap_ratio(emf, maps, seed):
    rng = random.Random(seed)
    ratios = []
    for _ in range(RESAMPLES):
        e = median([rng.choice(emf) for _ in emf])
        m = median([rng.choice(maps) for _ in maps])
        if m != 0:
            ratios.append(e / m)
    ratios.sort()
    return ratios[int(0.025 * len(ratios))], ratios[int(0.975 * len(ratios)) - 1]


def pooled(cells, forks, metric, seed):
    def mean_log_ratio(pick):
        return statistics.mean(math.log(median(pick(forks[(c, "emf", metric)])) / median(pick(forks[(c, "map", metric)])))
                               for c in cells)
    rng = random.Random(seed)
    estimate = math.exp(mean_log_ratio(lambda v: v))
    resampled = sorted(math.exp(mean_log_ratio(lambda v: [rng.choice(v) for _ in v])) for _ in range(POOLED_RESAMPLES))
    return estimate, resampled[int(0.025 * POOLED_RESAMPLES)], resampled[int(0.975 * POOLED_RESAMPLES) - 1]


def load(run):
    per_fork = defaultdict(list)  # (cell, side, metric, fork) -> iteration values
    with open(run / "measurements.csv", newline="") as f:
        for row in csv.DictReader(f):
            metrics = dict(METRICS.get(row["experiment"], []))
            if row["mode"] != "tessera" or row["metric"] not in metrics or row["heap_series"] != "equal":
                continue
            if row["variant"] not in ("", EMF):
                continue
            cell = (row["experiment"], row["access_mode"], row["hub_policy"], int(row["model_size_objects"]),
                    row["change_kind"])
            side = "emf" if row["variant"] == EMF else "map"
            per_fork[(cell, side, row["metric"], row["fork"])].append(float(row["value"]))
    forks = defaultdict(list)  # (cell, side, metric) -> per-fork medians
    for (cell, side, metric, _), values in per_fork.items():
        forks[(cell, side, metric)].append(median(values))
    return forks


def fmt(value, kind):
    if kind == "memory":
        return f"{value / 1024:,.0f} KiB"
    return f"{value / 1e6:,.2f} ms"


def main():
    run = Path(sys.argv[1])
    forks = load(run)
    cells = sorted({key[0] for key in forks})
    rows = []
    for cell in cells:
        experiment = cell[0]
        for metric, kind in METRICS[experiment]:
            emf, maps = forks.get((cell, "emf", metric)), forks.get((cell, "map", metric))
            if not emf or not maps:
                continue
            e, m = median(emf), median(maps)
            low, high = bootstrap_ratio(emf, maps, seed=zlib.crc32(repr((cell, metric)).encode()))
            rows.append({"experiment": experiment, "access_mode": cell[1], "hub_policy": cell[2],
                         "model_size_objects": cell[3], "change_kind": cell[4], "metric": metric, "kind": kind,
                         "forks_map": len(maps), "forks_emf": len(emf), "map": m, "emf": e,
                         "ratio": e / m if m else float("nan"), "ratio_low": low, "ratio_high": high,
                         "difference": e - m})
    out = run.parent.parent / "derived" / run.name
    out.mkdir(parents=True, exist_ok=True)
    with open(out / "bookkeeping-cost.csv", "w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)
    lines = [f"<!-- SPDX-License-Identifier: EPL-2.0 -->", "",
             f"# Bookkeeping cost, run `{run.name}`", "",
             "ADR 0015's EMF bookkeeping (dynamic EMF) against today's maps, Tessera only, at the equal heap. "
             "Each side's value is the median over forks of each fork's median; the ratio is EMF over maps, "
             "with a 95% bootstrap interval. Written by `tools/research/bookkeeping_cost.py`.", ""]
    for experiment in METRICS:
        for metric, kind in METRICS[experiment]:
            selected = [r for r in rows if r["experiment"] == experiment and r["metric"] == metric]
            if not selected:
                continue
            lines += [f"## {experiment}: `{metric}`", "",
                      "| Access | Hub | Objects | Change | Forks | Maps | EMF | EMF / maps (95% CI) |"
                      + (" EMF − maps |" if kind == "memory" else ""),
                      "|---|---|--:|---|--:|--:|--:|--:|" + ("--:|" if kind == "memory" else "")]
            for r in selected:
                line = (f"| {r['access_mode']} | {r['hub_policy']} | {r['model_size_objects']:,} | "
                        f"{r['change_kind'] or '–'} | {r['forks_map']} + {r['forks_emf']} | {fmt(r['map'], kind)} | "
                        f"{fmt(r['emf'], kind)} | {r['ratio']:.3f} ({r['ratio_low']:.3f}–{r['ratio_high']:.3f}) |")
                if kind == "memory":
                    line += f" {r['difference'] / 1024:+,.0f} KiB |"
                lines.append(line)
            lines.append("")
    pooled_lines = []
    for experiment in METRICS:
        for metric, _ in METRICS[experiment]:
            for access in sorted({c[1] for c in cells if c[0] == experiment}):
                paired = [c for c in cells if c[0] == experiment and c[1] == access
                          and (c, "emf", metric) in forks and (c, "map", metric) in forks]
                if paired:
                    est, low, high = pooled(paired, forks, metric, zlib.crc32(repr((experiment, metric, access)).encode()))
                    pooled_lines.append(f"| {experiment} | `{metric}` | {access} | {len(paired)} | "
                                        f"{est:.3f} ({low:.3f}–{high:.3f}) |")
    if pooled_lines:
        lines += ["## Pooled over cells", "",
                  "The geometric mean of the cells' ratios, with a 95% bootstrap interval that resamples every cell's "
                  "forks at once.", "",
                  "| Experiment | Metric | Access | Cells | EMF / maps (95% CI) |", "|---|---|---|--:|--:|"]
        lines += pooled_lines + [""]
    (out / "bookkeeping-cost.md").write_text("\n".join(lines))
    print(out / "bookkeeping-cost.md")


if __name__ == "__main__":
    main()
