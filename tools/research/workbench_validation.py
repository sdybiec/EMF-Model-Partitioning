#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Judges the Tessera Workbench bench against the study's partition-size result.

The rules and the reference are the workbench proposal's "Phase 2's done-criterion, written before the runs"
(docs/research/proposal-workbench.md). Each bench run wrote a CSV with ``--csv``, named
``<source>-n<objects>-s<objects-per-branch>.csv``; this reads them, takes the median across forks of the ``follow``
workload's ``p95 ms`` and the ``persist`` workload's ``persist ms`` for each size, and applies R1, R2 and R3.

Usage: workbench_validation.py <directory with the CSVs> <output.md>
"""

import csv
import re
import statistics
import sys
from collections import defaultdict
from pathlib import Path

SIZES = (10, 89, 1000)

# The study's Tessera cells (plain, SHARDED, medium locality): medians of 10 forks, from
# docs/research/results/raw/2026-12-10-c6d3fa2-2. p95 read latency in ms, persist time in s.
REFERENCE = {
    100000: {"p95": {10: 7.53, 89: 9.68, 1000: 25.11}, "persist": {10: 3.07, 89: 1.37, 1000: 1.12}},
    1000000: {"p95": {10: 16.29, 89: 13.73, 1000: 24.13}, "persist": {10: 84.97, 89: 8.24, 1000: 6.25}},
}
TOLERANCE = 1.25

SOURCE_NAMES = {
    "original": "original",
    "twin": "twin at scale 1",
    "twin10": "twin at scale 10 of the 10⁵ model",
}


def read(directory):
    """{(source, objects): {size: {"p95": [..], "persist": [..]}}} from the CSVs."""
    found = defaultdict(lambda: defaultdict(lambda: {"p95": [], "persist": []}))
    for path in sorted(Path(directory).glob("*.csv")):
        m = re.fullmatch(r"(?P<source>[a-z0-9]+)-n(?P<n>\d+)-s(?P<s>\d+)\.csv", path.name)
        if not m:
            continue
        cell = found[(m["source"], int(m["n"]))][int(m["s"])]
        with path.open(newline="") as f:
            for row in csv.DictReader(f):
                if row["workload"] == "follow" and row["metric"] == "p95 ms":
                    cell["p95"].append(float(row["value"]))
                elif row["workload"] == "persist" and row["metric"] == "persist ms":
                    cell["persist"].append(float(row["value"]) / 1000)
    return found


def ratio(values, size):
    return values[size] / values[89]


def judge(medians, reference):
    """R1, R2 and R3 for one source, as (verdict, details)."""
    best_read = min(SIZES, key=lambda s: medians["p95"][s])
    best_persist = min(SIZES, key=lambda s: medians["persist"][s])
    want_read = min(SIZES, key=lambda s: reference["p95"][s])
    want_persist = min(SIZES, key=lambda s: reference["persist"][s])
    r1 = best_read == want_read
    r2 = best_persist == want_persist
    ratios = []
    for metric in ("p95", "persist"):
        for size in (10, 1000):
            got = ratio(medians[metric], size)
            want = ratio(reference[metric], size)
            within = 1 / TOLERANCE <= got / want <= TOLERANCE
            ratios.append((metric, size, got, want, within))
    r3 = all(r[4] for r in ratios)
    verdict = ("reproduces the result" if r1 and r2 and r3
               else "reproduces its ranking" if r1 and r2 else "does not reproduce it")
    return verdict, {"r1": (r1, best_read, want_read), "r2": (r2, best_persist, want_persist), "r3": (r3, ratios)}


def yes(flag):
    return "**yes**" if flag else "no"


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    found = read(sys.argv[1])
    out = ["# Bench against the study's partition-size result", "",
           "Judged by the rules of the workbench proposal's phase 2 done-criterion, written before the runs. "
           "Values are medians across forks; p95 read latency is the `follow` workload's, persist time the "
           "`persist` workload's.", ""]
    verdicts = {}
    for (source, n) in sorted(found, key=lambda k: (k[1], list(SOURCE_NAMES).index(k[0]) if k[0] in SOURCE_NAMES
                                                     else 99)):
        cells = found[(source, n)]
        if any(s not in cells or not cells[s]["p95"] or not cells[s]["persist"] for s in SIZES):
            out += [f"## {SOURCE_NAMES.get(source, source)}, {n:,} objects", "", "Incomplete: a size is missing.", ""]
            continue
        reference = REFERENCE[n]
        medians = {metric: {s: statistics.median(cells[s][metric]) for s in SIZES} for metric in ("p95", "persist")}
        forks = {s: len(cells[s]["p95"]) for s in SIZES}
        verdict, d = judge(medians, reference)
        verdicts[(source, n)] = verdict
        out += [f"## {SOURCE_NAMES.get(source, source)}, {n:,} objects", "",
                f"Forks per size: {', '.join(f's = {s}: {forks[s]}' for s in SIZES)}.", "",
                "| s | p95 read latency | study | persist time | study |", "|--:|--:|--:|--:|--:|"]
        for s in SIZES:
            out.append(f"| {s} | {medians['p95'][s]:.2f} ms | {reference['p95'][s]:.2f} ms | "
                       f"{medians['persist'][s]:.2f} s | {reference['persist'][s]:.2f} s |")
        r1, r2, r3 = d["r1"], d["r2"], d["r3"]
        out += ["", f"- **R1**, best size for reads: {r1[1]} (study {r1[2]}): {yes(r1[0])}",
                f"- **R2**, best size for persist: {r2[1]} (study {r2[2]}): {yes(r2[0])}",
                f"- **R3**, ratios to s = 89 within a factor of {TOLERANCE}: {yes(r3[0])}", ""]
        out += ["| Ratio to s = 89 | bench | study | within |", "|---|--:|--:|---|"]
        for metric, size, got, want, within in r3[1]:
            name = "p95 read latency" if metric == "p95" else "persist time"
            out.append(f"| {name}, s = {size} | {got:.2f} | {want:.2f} | {yes(within)} |")
        out += ["", f"**Verdict: {verdict}.**", ""]
    b = {k[0]: v for k, v in verdicts.items() if k[1] == 1000000}
    if b:
        done = (b.get("original") == "reproduces the result" and b.get("twin") == "reproduces the result"
                and b.get("twin10") in ("reproduces the result", "reproduces its ranking"))
        out += ["## Done-criterion", "",
                f"Tier B: original {b.get('original', 'not run')}; twin at scale 1 {b.get('twin', 'not run')}; "
                f"twin at scale 10 {b.get('twin10', 'not run')}. **Phase 2's done-criterion is "
                f"{'met' if done else 'not met'}.**", ""]
    Path(sys.argv[2]).write_text("\n".join(out), encoding="utf-8")
    print("\n".join(out))


if __name__ == "__main__":
    main()
