#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Judges the Tessera Workbench bench against the study's runner, run on the same commit and machine.

The rules are the workbench proposal's "Re-judging phase 2, written before the run (2026-12-16)"
(docs/research/proposal-workbench.md). The reference is the study's own runner for the 10^6-object H3 cells
(``--experiment partition-size-sweep --mode tessera --bookkeeping emf --sidecars xmi``, ``SHARDED``, medium locality,
plain access): medians across its forks of ``read_latency_p95`` (the read phase) and ``persist_time`` (the persist
phase). The bench is ``tools/research/workbench_validation.sh <dir> B``: one CSV per source and size, named
``<source>-n<objects>-s<objects-per-branch>.csv``, of which this takes the median across forks of the ``follow``
workload's ``p95 ms`` and the ``persist`` workload's ``persist ms``.

R1: the size with the lowest p95 read latency is the runner's. R2: the same for persist time. R3: each ratio to
s = 89, for p95 read latency and persist time at s = 10 and s = 1,000, is within a factor of 1.25 of the runner's.
R4, for the original only: each of its six medians is within a factor of 1.25 of the runner's. Passed when the
original meets R1 to R4, the twin at scale 1 R1 to R3, and the twin at scale 10 R1 and R2.

Usage: workbench_rejudge.py <runner measurements.csv> <bench directory> <output.md>
"""

import csv
import re
import statistics
import sys
from collections import defaultdict
from pathlib import Path

SIZES = (10, 89, 1000)
N = 1000000
TOLERANCE = 1.25
METRICS = ("p95", "persist")
NAMES = {"p95": "p95 read latency", "persist": "persist time"}
UNITS = {"p95": "ms", "persist": "s"}
SOURCES = {"original": "original", "twin": "twin at scale 1", "twin10": "twin at scale 10 of the 10⁵ model"}
# The study's medians (2.0.1, its workstation), reported beside, as the rules say: p95 in ms, persist in s.
STUDY = {"p95": {10: 16.29, 89: 13.73, 1000: 24.13}, "persist": {10: 84.97, 89: 8.24, 1000: 6.25}}


def runner(path):
    """{metric: {size: [values]}} from the runner's measurements: p95 in ms, persist in s."""
    found = {m: defaultdict(list) for m in METRICS}
    with open(path, newline="") as f:
        for row in csv.DictReader(f):
            if (row["mode"] != "tessera" or row.get("access_mode", "plain") not in ("plain", "")
                    or row["hub_policy"] != "sharded" or row["locality"] != "medium"
                    or int(row["model_size_objects"]) < 900000):
                continue
            size = int(row["objects_per_partition"])
            if row["metric"] == "read_latency_p95":
                found["p95"][size].append(float(row["value"]) / 1e6)
            elif row["metric"] == "persist_time":
                found["persist"][size].append(float(row["value"]) / 1e9)
    return found


def bench(directory):
    """{source: {metric: {size: [values]}}} from the bench's CSVs at 10^6 objects."""
    found = defaultdict(lambda: {m: defaultdict(list) for m in METRICS})
    for path in sorted(Path(directory).glob("*.csv")):
        m = re.fullmatch(r"(?P<source>[a-z0-9]+)-n(?P<n>\d+)-s(?P<s>\d+)\.csv", path.name)
        if not m or int(m["n"]) != N:
            continue
        cell = found[m["source"]]
        with path.open(newline="") as f:
            for row in csv.DictReader(f):
                if row["workload"] == "follow" and row["metric"] == "p95 ms":
                    cell["p95"][int(m["s"])].append(float(row["value"]))
                elif row["workload"] == "persist" and row["metric"] == "persist ms":
                    cell["persist"][int(m["s"])].append(float(row["value"]) / 1000)
    return found


def medians(values):
    if any(not values[m].get(s) for m in METRICS for s in SIZES):
        return None
    return {m: {s: statistics.median(values[m][s]) for s in SIZES} for m in METRICS}


def within(got, want):
    return 1 / TOLERANCE <= got / want <= TOLERANCE


def judge(got, ref):
    """{rule: (holds, detail)} for one source against the runner's medians."""
    best = {m: min(SIZES, key=lambda s, m=m: got[m][s]) for m in METRICS}
    want = {m: min(SIZES, key=lambda s, m=m: ref[m][s]) for m in METRICS}
    ratios = [(m, s, got[m][s] / got[m][89], ref[m][s] / ref[m][89]) for m in METRICS for s in (10, 1000)]
    cells = [(m, s, got[m][s], ref[m][s]) for m in METRICS for s in SIZES]
    return {
        "R1": (best["p95"] == want["p95"], (best["p95"], want["p95"])),
        "R2": (best["persist"] == want["persist"], (best["persist"], want["persist"])),
        "R3": (all(within(a, b) for _, _, a, b in ratios), ratios),
        "R4": (all(within(a, b) for _, _, a, b in cells), cells),
    }


def yes(flag):
    return "**yes**" if flag else "no"


def main():
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    ref = medians(runner(sys.argv[1]))
    if ref is None:
        sys.exit("the runner's measurements lack a size or a metric")
    sources = bench(sys.argv[2])
    out = ["# Bench against the study's runner, same commit and machine", "",
           "Judged by the workbench proposal's \"Re-judging phase 2, written before the run (2026-12-16)\". Values "
           "are medians across forks.", "",
           "## The reference", "", "| s | runner p95 read | study | runner persist | study |", "|--:|--:|--:|--:|--:|"]
    for s in SIZES:
        out.append(f"| {s} | {ref['p95'][s]:.2f} ms | {STUDY['p95'][s]:.2f} ms | {ref['persist'][s]:.2f} s | "
                   f"{STUDY['persist'][s]:.2f} s |")
    out += ["", "| Ratio to s = 89 | runner | study | runner ÷ study |", "|---|--:|--:|--:|"]
    for m in METRICS:
        for s in (10, 1000):
            r, st = ref[m][s] / ref[m][89], STUDY[m][s] / STUDY[m][89]
            out.append(f"| {NAMES[m]}, s = {s} | {r:.2f} | {st:.2f} | {r / st:.2f} |")
    out.append("")
    needed = {"original": ("R1", "R2", "R3", "R4"), "twin": ("R1", "R2", "R3"), "twin10": ("R1", "R2")}
    passed = {}
    for source in SOURCES:
        title = f"## {SOURCES[source]}"
        got = medians(sources[source]) if source in sources else None
        if got is None:
            out += [title, "", "Not run, or a size is missing.", ""]
            passed[source] = False
            continue
        forks = ", ".join(f"s = {s}: {len(sources[source]['p95'][s])}" for s in SIZES)
        rules = judge(got, ref)
        out += [title, "", f"Forks per size: {forks}.", "",
                "| s | p95 read latency | runner | persist time | runner |", "|--:|--:|--:|--:|--:|"]
        for s in SIZES:
            out.append(f"| {s} | {got['p95'][s]:.2f} ms | {ref['p95'][s]:.2f} ms | {got['persist'][s]:.2f} s | "
                       f"{ref['persist'][s]:.2f} s |")
        r1, r2, r3, r4 = (rules[r] for r in ("R1", "R2", "R3", "R4"))
        out += ["", f"- **R1**, best size for reads: {r1[1][0]} (runner {r1[1][1]}): {yes(r1[0])}",
                f"- **R2**, best size for persist: {r2[1][0]} (runner {r2[1][1]}): {yes(r2[0])}",
                f"- **R3**, ratios to s = 89 within a factor of {TOLERANCE} of the runner's: {yes(r3[0])}",
                f"- **R4**, each median within a factor of {TOLERANCE} of the runner's: {yes(r4[0])}"
                + ("" if source == "original" else " (reported; not required)"), "",
                "| Ratio to s = 89 | bench | runner | bench ÷ runner |", "|---|--:|--:|--:|"]
        for m, s, a, b in r3[1]:
            out.append(f"| {NAMES[m]}, s = {s} | {a:.2f} | {b:.2f} | {a / b:.2f} |")
        out += ["", "| Median | bench ÷ runner |", "|---|--:|"]
        for m, s, a, b in r4[1]:
            out.append(f"| {NAMES[m]}, s = {s} | {a / b:.2f} |")
        passed[source] = all(rules[r][0] for r in needed[source])
        out += ["", f"**{', '.join(needed[source])}: {'all hold' if passed[source] else 'not all hold'}.**", ""]
    verdict = all(passed.values())
    out += ["## Verdict", "", f"**The re-judging test is {'passed' if verdict else 'not passed'}.** "
            + "; ".join(f"{SOURCES[s]}: {'yes' if passed[s] else 'no'}" for s in SOURCES) + ".", ""]
    Path(sys.argv[3]).write_text("\n".join(out), encoding="utf-8")
    print("\n".join(out))


if __name__ == "__main__":
    main()
