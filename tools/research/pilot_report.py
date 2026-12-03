#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Pilot report: between-fork spread and the fork counts the confirmatory runs need.

Reads a pilot run's raw output (docs/research/results/raw/<run-id>/) and writes
docs/research/results/derived/<run-id>/pilot.md and pilot.csv. The rules are the experiment plan's
("Pilot" and the workstream 2 table):

- Gate: a primary metric whose between-fork spread exceeds 20% of its median at N = 10^6 means the
  environment is not fit for confirmatory runs. Spread here is the interquartile range, which one
  stray fork cannot inflate; the full range is reported too.
- Fork counts: enough for a 95% CI half-width of 5% of the median for times and 2% for memory, but
  at least the plan's floors (20 forks for cold single-shot timings, 10 for warm steady-state ones, 5
  for memory), at most 50. The half-width observed at n forks is scaled by sqrt(n / k) to find k.

Everything is per fork: a fork's value is the median of its measured iterations (one, for the cold
scenarios), because iterations inside one JVM are not independent samples. Quantiles are type 7 and
the interval a seeded percentile bootstrap of the median over forks, as in summary.csv.

Standard library only:  python3 tools/research/pilot_report.py docs/research/results/raw/<run-id>
"""

import csv
import json
import math
import random
import statistics
import sys
from collections import defaultdict
from pathlib import Path

# experiment -> [(metric, kind)]; kind picks the CI target and the fork floor.
PRIMARY = {
    "cold-start": [("open_first_access_time", "time"), ("heap_retained_delta", "memory"),
                   ("rss_peak", "memory")],
    "cold-random-read": [("open_read_time", "time"), ("heap_retained_delta", "memory"),
                         ("rss_peak", "memory")],
    "read-mix": [("op_time_p95", "warm_time"), ("read_mix_time", "warm_time"),
                 ("heap_retained_delta", "memory"), ("rss_peak", "memory")],
}
TARGET = {"time": 0.05, "warm_time": 0.05, "memory": 0.02}
FLOOR = {"time": 20, "warm_time": 10, "memory": 5}
RESAMPLES = 10_000
CAP = 50
GATE = 0.20
LARGE_N = 500_000  # cells at or above this are the plan's N = 10^6 cells


def rows(path):
    with open(path, newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def quantile(sorted_values, p):
    """Type-7 quantile, as the runner's summary.csv."""
    if len(sorted_values) == 1:
        return sorted_values[0]
    h = (len(sorted_values) - 1) * p
    lower = math.floor(h)
    upper = min(lower + 1, len(sorted_values) - 1)
    return sorted_values[lower] + (h - lower) * (sorted_values[upper] - sorted_values[lower])


def bootstrap_median(values, rng):
    n = len(values)
    if n == 1:
        return values[0], values[0]
    medians = sorted(quantile(sorted(rng.choices(values, k=n)), 0.5) for _ in range(RESAMPLES))
    return quantile(medians, 0.025), quantile(medians, 0.975)


def needed_forks(half_width, forks, kind):
    if half_width == 0:
        return FLOOR[kind]
    k = math.ceil(forks * (half_width / TARGET[kind]) ** 2)
    return min(CAP, max(FLOOR[kind], k))


def main(run_dir):
    run = Path(run_dir)
    measurements = rows(run / "measurements.csv")
    failures = rows(run / "failures.csv")
    environment = json.loads((run / "environment.json").read_text(encoding="utf-8"))

    settled = defaultdict(lambda: [0, 0])  # cell -> [settled forks, forks]
    for m in measurements:
        if m["metric"] == "heap_settled":
            cell = (m["experiment"], m["mode"], m["model_size_objects"], m["hub_policy"], m.get("working_set", ""),
                    m.get("heap_series", ""))
            settled[cell][0] += int(float(m["value"]))
            settled[cell][1] += 1

    # (experiment, mode, size, hub, W, heap series, metric) -> fork -> iteration values. The heap series
    # keeps the monolith's two series apart (the equal heap and the large one); runs before it existed
    # have none.
    cells = defaultdict(lambda: defaultdict(list))
    units = {}
    for m in measurements:
        kinds = dict(PRIMARY.get(m["experiment"], []))
        if m["metric"] not in kinds:
            continue
        key = (m["experiment"], m["mode"], int(m["model_size_objects"]), m["hub_policy"],
               m.get("working_set", ""), m.get("heap_series", ""), m["metric"])
        cells[key][m["fork"]].append(float(m["value"]))
        units[key] = m["unit"]

    rng = random.Random(1)
    results = []
    for key in sorted(cells):
        experiment, mode, size, hub, w, heap, metric = key
        kind = dict(PRIMARY[experiment])[metric]
        per_fork = sorted(statistics.median(v) for v in cells[key].values())
        forks = len(per_fork)
        median = quantile(per_fork, 0.5)
        low, high = bootstrap_median(per_fork, rng)
        if median <= 0:
            rel_iqr = rel_range = rel_half = float("nan")
            need = CAP
        else:
            rel_iqr = (quantile(per_fork, 0.75) - quantile(per_fork, 0.25)) / median
            rel_range = (per_fork[-1] - per_fork[0]) / median
            rel_half = (high - low) / 2 / median
            need = needed_forks(rel_half, forks, kind)
        gate_fail = size >= LARGE_N and not (rel_iqr <= GATE)
        results.append({
            "experiment": experiment, "mode": mode, "model_size_objects": size, "hub_policy": hub,
            "working_set": w, "heap_series": heap, "metric": metric, "kind": kind, "unit": units[key],
            "forks": forks, "median": median, "rel_iqr": rel_iqr, "rel_range": rel_range,
            "rel_ci_half_width": rel_half, "forks_needed": need,
            "gate": ("FAIL" if gate_fail else "pass") if size >= LARGE_N else "",
        })

    out = run.parent.parent / "derived" / run.name
    out.mkdir(parents=True, exist_ok=True)
    columns = list(results[0].keys()) if results else []
    with open(out / "pilot.csv", "w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=columns, lineterminator="\n")
        writer.writeheader()
        for r in results:
            writer.writerow({k: (f"{v:.4f}" if isinstance(v, float) else v) for k, v in r.items()})

    def pct(x):
        return "n/a" if math.isnan(x) else f"{100 * x:.1f}%"

    def value(r):
        v, unit = r["median"], r["unit"]
        if unit == "ns":
            return f"{v / 1e6:,.1f} ms" if v >= 1e6 else f"{v / 1e3:,.1f} µs"
        if unit == "bytes":
            return f"{v / 2**20:,.1f} MiB"
        return f"{v:,.0f} {unit}"

    gated = [r for r in results if r["gate"]]
    failed = [r for r in gated if r["gate"] == "FAIL"]
    def heaps(jvm):
        # The runner records one entry per heap series ("equal", every mode; "large", the monolith's
        # second series and the prepare forks); runs before the series existed record one flat entry.
        series = {name: jvm[name] for name in ("equal", "large") if isinstance(jvm.get(name), dict)}
        if not series:
            return f"-Xms {jvm.get('xms', '?')}, -Xmx {jvm.get('xmx', '?')}, {jvm.get('gc', '?')}"
        return "; ".join(
            f"{name} heap -Xms {s.get('xms', '?')}, -Xmx {s.get('xmx', '?')}, {s.get('gc', '?')} "
            f"({s.get('forks', '?'):,} forks)" for name, s in series.items())

    jvm = environment.get("jvm", {})
    jdk = environment.get("jdk", {})
    host = environment.get("host", {})
    lines = [
        f"# Pilot report: {run.name}",
        "",
        "Generated by `tools/research/pilot_report.py` from "
        f"`docs/research/results/raw/{run.name}/`. Do not edit by hand.",
        "",
        f"- **Host:** {host.get('cpu_model', '?')}, {host.get('logical_processors', '?')} logical "
        f"processors, {int(host.get('total_memory_bytes', 0)) / 2**30:.0f} GiB; "
        f"{host.get('os_name', '?')} {host.get('os_version', '')}",
        f"- **JVM:** {jdk.get('vendor', '')} {jdk.get('version', '')}, {heaps(jvm)}",
        f"- **Failed forks:** {len(failures)}",
        f"- **Gate** (interquartile range ≤ {GATE:.0%} of the median for every primary metric at "
        f"N = 10⁶): **{'FAIL' if failed else 'pass'}**"
        + (f", {len(failed)} of {len(gated)} cells over" if failed else f", all {len(gated)} cells within"),
        "",
        "## Primary metrics",
        "",
        "Each fork's value is the median of its measured iterations. Spread is the interquartile range "
        "over the forks, and range the full range, both as a share of the median. Half-width is the 95% "
        "bootstrap CI's, for the median over forks. Forks needed reach a half-width of "
        f"{TARGET['time']:.0%} (time) or {TARGET['memory']:.0%} (memory), with floors of {FLOOR['time']} "
        f"(cold time), {FLOOR['warm_time']} (warm time) and {FLOOR['memory']} (memory), and a cap of {CAP}.",
        "",
        "| Experiment | Mode | N | Hub | W | Heap | Metric | Median | Spread | Range | Half-width | Forks needed | Gate |",
        "|---|---|---|---|---|---|---|---|---|---|---|---|---|",
    ]
    for r in sorted(results, key=lambda r: (r["experiment"], r["model_size_objects"], r["hub_policy"],
                                           r["working_set"], r["mode"], r["heap_series"], r["kind"], r["metric"])):
        lines.append(
            f"| {r['experiment']} | {r['mode']} | {r['model_size_objects']:,} | {r['hub_policy']} | "
            f"{r['working_set'] or '–'} | {r['heap_series'] or '–'} | "
            f"`{r['metric']}` | {value(r)} | {pct(r['rel_iqr'])} | {pct(r['rel_range'])} | "
            f"{pct(r['rel_ci_half_width'])} | {r['forks_needed']} | {r['gate']} |")
    lines += ["", "## Heap settling", "",
              "Measured iterations whose before and after heap readings both settled (two readings within "
              "max(1%, 256 KiB)):", "",
              "| Experiment | Mode | N | Hub | W | Heap | Settled |", "|---|---|---|---|---|---|---|"]
    for cell, (ok, total) in sorted(settled.items(),
                                    key=lambda kv: (kv[0][0], int(kv[0][2]), kv[0][3], kv[0][4], kv[0][1], kv[0][5])):
        lines.append(f"| {cell[0]} | {cell[1]} | {int(cell[2]):,} | {cell[3]} | {cell[4] or '–'} | "
                     f"{cell[5] or '–'} | {ok} of {total} |")
    for kind in ("time", "warm_time", "memory"):
        needs = [r["forks_needed"] for r in results if r["kind"] == kind]
        if needs:
            lines += ["", f"**Forks for {kind} metrics:** the largest need is {max(needs)}."]
    (out / "pilot.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(out / "pilot.md")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
