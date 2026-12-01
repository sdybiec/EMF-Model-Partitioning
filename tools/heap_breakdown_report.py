#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Summarise a heap-breakdown run (docs/research/experiment-plan.md, workstream 4).

Reads a run's measurements.csv and prints, per mode, hub policy, objects per partition (s), R and
checkpoint, each term's median over forks at every model size and its log-log slope over N. Where the
run has the partition-size factor (more than one s at R = 0), it also fits each term, per mode, hub
policy and checkpoint, as a + b*N + c*P over the cells' medians (N objects, P branch partitions) and
prints b, bytes per object, and c, bytes per partition. Writes the per-size rows as CSV with --csv.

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
            key = (row["mode"], row["hub_policy"], row["objects_per_partition"], row["application_held"],
                   row["metric"], n)
            values[key].append(float(row["value"]))
    cells = sorted({k[:4] for k in values}, key=lambda c: (c[0], c[1], int(c[2]), int(c[3])))
    rows = []
    for mode, hub, s, r in cells:
        cell = (mode, hub, s, r)
        sizes = sorted({k[5] for k in values if k[:4] == cell})
        print(f"\n{mode}, {hub}, s = {s}, R = {r}")
        runtime = [statistics.median(values[cell + ("M_runtime", n)]) for n in sizes]
        print("  M_runtime".ljust(44) + "".join(f"{v / 2**20:>12.2f}" for v in runtime) + "  MiB")
        for at in CHECKPOINTS:
            print(f"  @{at}".ljust(44) + "".join(f"{n:>12,}" for n in sizes) + "      slope")
            kinds = sorted({k[4][:-len(at) - 1] for k in values if k[:4] == cell
                            and k[4].startswith("M_metadata.") and k[4].endswith("@" + at)})
            for term in TERMS + kinds:
                key = lambda n: cell + (f"{term}@{at}", n)
                if not any(key(n) in values for n in sizes):
                    continue
                med = [statistics.median(values[key(n)]) if key(n) in values else 0.0 for n in sizes]
                if term in kinds and max(med) < 4096:
                    continue  # metadata kinds under 4 KiB at every size
                b = slope(list(zip(sizes, med)))
                unit = "" if term == "stubs" else " MiB"
                shown = med if term == "stubs" else [v / 2**20 for v in med]
                fmt = "{:>12,.0f}" if term == "stubs" else "{:>12.3f}"
                print(f"    {term}{unit}".ljust(44) + "".join(fmt.format(v) for v in shown)
                      + (f"   {b:6.2f}" if b is not None else "      -"))
                for n, v in zip(sizes, med):
                    rows.append([mode, hub, s, r, at, term, n, v, "" if b is None else f"{b:.3f}"])
    fit_per_object_and_partition(values)
    if out:
        with open(out, "w", newline="") as f:
            w = csv.writer(f)
            w.writerow(["mode", "hub_policy", "objects_per_partition", "application_held", "checkpoint", "term",
                        "model_size_objects", "median", "loglog_slope"])
            w.writerows(rows)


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


def fit_per_object_and_partition(values):
    """Fit median term = a + b*N + c*P over the R = 0 cells of each mode, hub policy and checkpoint."""
    groups = sorted({(k[0], k[1]) for k in values if k[3] == "0"})
    printed = False
    for mode, hub in groups:
        cells = sorted({(k[2], k[5]) for k in values if k[:2] == (mode, hub) and k[3] == "0"})
        if len({s for s, _ in cells}) < 2:
            continue
        if not printed:
            print("\nPer object and per partition: term = a + b*N + c*P over the R = 0 cells (medians)")
            printed = True
        print(f"\n{mode}, {hub}: {len(cells)} cells".ljust(44) + "b B/object   c B/partition")
        for at in CHECKPOINTS:
            for term in ["heap_used", "M_metadata", "M_resident", "M_resident.objects", "M_resident.stubs",
                         "M_residual", "dump_intern_pools"]:
                pts = []
                for s, n in cells:
                    key = (mode, hub, s, "0", f"{term}@{at}", n)
                    pkey = (mode, hub, s, "0", "branch_partitions", n)
                    if key in values and pkey in values:
                        pts.append((n, statistics.median(values[pkey]), statistics.median(values[key])))
                if len(pts) < 4:
                    continue
                # Least squares: normal equations over (1, N, P).
                m = [[0.0] * 3 for _ in range(3)]
                v = [0.0] * 3
                for n, p, y in pts:
                    x = (1.0, n / 1e6, p / 1e4)  # scaled, so the system is well conditioned
                    for i in range(3):
                        v[i] += x[i] * y
                        for j in range(3):
                            m[i][j] += x[i] * x[j]
                coef = solve3(m, v)
                if coef is None:
                    continue
                print(f"  {term}@{at}".ljust(44) + f"{coef[1] / 1e6:10.1f}   {coef[2] / 1e4:12.1f}")


if __name__ == "__main__":
    main(sys.argv)
