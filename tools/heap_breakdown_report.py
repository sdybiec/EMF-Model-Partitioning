#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Summarise a heap-breakdown run (docs/research/experiment-plan.md, workstream 4).

Reads a run's measurements.csv and prints, per mode, hub policy, R and checkpoint, each term's median
over forks at every model size, its log-log slope over N, and bytes per partition. Writes the same
rows as CSV with --csv.

    python3 tools/heap_breakdown_report.py RUN-DIR [--csv OUT.csv]
"""
import csv
import math
import statistics
import sys
from collections import defaultdict

TERMS = ["heap_used", "M_metadata", "M_resident", "M_resident.objects", "M_resident.stubs",
         "M_resident.evicted_subtree", "M_application", "M_residual", "dump_intern_pools", "stubs"]
CHECKPOINTS = ["cold", "touched", "evicted"]


def slope(points):
    """Least-squares slope of log(value) over log(N); None if any value is not positive."""
    pts = [(math.log(n), math.log(v)) for n, v in points if v > 0]
    if len(pts) < 2 or len(pts) < len(points):
        return None
    mx = sum(x for x, _ in pts) / len(pts)
    my = sum(y for _, y in pts) / len(pts)
    sxx = sum((x - mx) ** 2 for x, _ in pts)
    return sum((x - mx) * (y - my) for x, y in pts) / sxx


def main(argv):
    run = argv[1]
    out = argv[argv.index("--csv") + 1] if "--csv" in argv else None
    values = defaultdict(list)  # (mode, hub, R, metric, N) -> [value per fork]
    with open(f"{run}/measurements.csv", newline="") as f:
        for row in csv.DictReader(f):
            if row["experiment"] != "heap-breakdown":
                continue
            n = int(row["model_size_objects"])
            key = (row["mode"], row["hub_policy"], row["application_held"], row["metric"], n)
            values[key].append(float(row["value"]))
    cells = sorted({k[:3] for k in values})
    rows = []
    for mode, hub, r in cells:
        sizes = sorted({k[4] for k in values if k[:3] == (mode, hub, r)})
        print(f"\n{mode}, {hub}, R = {r}")
        runtime = [statistics.median(values[(mode, hub, r, "M_runtime", n)]) for n in sizes]
        print("  M_runtime".ljust(44) + "".join(f"{v / 2**20:>12.2f}" for v in runtime) + "  MiB")
        for at in CHECKPOINTS:
            print(f"  @{at}".ljust(44) + "".join(f"{n:>12,}" for n in sizes) + "      slope")
            kinds = sorted({k[3][:-len(at) - 1] for k in values if k[:3] == (mode, hub, r)
                            and k[3].startswith("M_metadata.") and k[3].endswith("@" + at)})
            for term in TERMS + kinds:
                key = lambda n: (mode, hub, r, f"{term}@{at}", n)
                if not any(key(n) in values for n in sizes):
                    continue
                med = [statistics.median(values[key(n)]) if key(n) in values else 0.0 for n in sizes]
                if term in kinds and max(med) < 4096:
                    continue  # metadata kinds under 4 KiB at every size
                s = slope(list(zip(sizes, med)))
                unit = "" if term == "stubs" else " MiB"
                shown = med if term == "stubs" else [v / 2**20 for v in med]
                fmt = "{:>12,.0f}" if term == "stubs" else "{:>12.3f}"
                print(f"    {term}{unit}".ljust(44) + "".join(fmt.format(v) for v in shown)
                      + (f"   {s:6.2f}" if s is not None else "      -"))
                for n, v in zip(sizes, med):
                    rows.append([mode, hub, r, at, term, n, v, "" if s is None else f"{s:.3f}"])
    if out:
        with open(out, "w", newline="") as f:
            w = csv.writer(f)
            w.writerow(["mode", "hub_policy", "application_held", "checkpoint", "term", "model_size_objects",
                        "median", "loglog_slope"])
            w.writerows(rows)


if __name__ == "__main__":
    main(sys.argv)
