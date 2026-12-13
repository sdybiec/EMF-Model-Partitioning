#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""The confirmatory runs' exploratory steps: what the steps outside the primary outcomes show.

tools/research/confirmatory_report.py judges the hypotheses on their primary outcomes. This script
reports the other steps of tools/research/confirmatory.sh from the same run directories, with the same
statistics, and writes into --out:

    exploratory.md     one section per step, with every number it rests on
    exploratory.csv    every slope, ratio and median the report computes, one row each

The steps (by their number in confirmatory.sh):

- 09 cold random reads: K = 200 reads over W = 64 hot branches at B = 16, uniform and Zipf; locality at
  10^6; 3*10^6.
- 12, 13 update and save: save time for change kinds X and O, and for k = 4, 16, 64 changed partitions
  (their bytes written are judged in the confirmatory report, under H2).
- 15, 16 the fan-out and full traversals, H1's exploratory workloads.
- 17, 18, 19 the threat to validity: each primary outcome under dynamic and generated objects, paired in
  one run, and whether any verdict would change.
- 20 the JMH microbenchmarks: a build-session update and save, and a reference hop.

Nothing here decides a hypothesis: the plan makes these steps exploratory. The statistics are the
confirmatory report's (its helpers are imported): a fork's value is the median of its measured
iterations; slopes are Theil-Sen over every fork's (log x, log value) with a percentile bootstrap 95%
interval; ratios are of medians over forks with the same bootstrap. Unless a section says otherwise, cells
are the equal heap, locality medium and dynamic objects.

Standard library only:
    python3 tools/research/exploratory_report.py RUN-DIR... --out DIR
"""
import csv
import json
import random
import statistics
import sys
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import confirmatory_report as cr  # noqa: E402  (the same statistics and run lookup)

SEED = 2
SIZES = (cr.N_MIN, cr.N_MAX)        # the plan's 10^4 to 10^6
MODES = cr.MODES
SPLIT = ["tessera", "hand-split"]
HUBS = cr.HUBS
ACCESS = cr.ACCESS
DEFAULTS = dict(heap_series="equal", locality="medium", implementation="dynamic")


# --- reading -------------------------------------------------------------------------------------

class Cells:
    """One run's measurements: {cell: {metric: [per-fork value]}}; a fork's value is its iterations' median."""

    def __init__(self, path, metrics):
        self.path = path
        raw = defaultdict(lambda: defaultdict(list))
        with open(path / "measurements.csv", newline="") as f:
            for row in csv.DictReader(f):
                if row["metric"] in metrics:
                    key = tuple(row.get(k, "") for k in cr.KEY)
                    raw[(key, row["metric"])][row["fork"]].append(float(row["value"]))
        self.cells = {k: [statistics.median(v) for v in forks.values()] for k, forks in raw.items()}

    def select(self, metric, by, sizes=SIZES, **where):
        """{value of column `by`: [per-fork value]} over the cells matching `where` (and the defaults)."""
        where = {**DEFAULTS, **where}
        out = defaultdict(list)
        for (key, m), forks in self.cells.items():
            if m != metric:
                continue
            cell = dict(zip(cr.KEY, key))
            if any(cell[k] != v for k, v in where.items()):
                continue
            if sizes is not None and not sizes[0] <= int(cell["model_size_objects"]) <= sizes[1]:
                continue
            x = cell[by]
            out[int(x) if x.isdigit() else x].extend(forks)
        return dict(sorted(out.items()))


def run_of(runs, experiments, *only, implementations=("dynamic",)):
    """The one run of these experiments and --only filters (the JMH step runs two experiments)."""
    hits = [r for r in runs
            if cr.runner(r)["experiments"] == list(experiments)
            and sorted(cr.runner(r).get("only") or []) == sorted(only)
            and sorted(cr.runner(r).get("implementations") or []) == sorted(implementations)
            and not (r / "min-heap.csv").exists()]
    if len(hits) != 1:
        raise SystemExit(f"expected one run of {experiments} {only} {implementations}, found {len(hits)}")
    return hits[0]


# --- formatting ----------------------------------------------------------------------------------

def ms(ns):
    if ns < 1e6:
        return f"{ns / 1e3:,.1f} µs"
    return f"{ns / 1e6:,.2f} ms" if ns < 1e10 else f"{ns / 1e9:,.1f} s"


def us(ns):
    return f"{ns / 1e3:,.1f} µs"


def mib(b):
    return f"{b / 2**20:,.2f} MiB"


def slope_text(s):
    return "n/a" if s[0] is None else f"{s[0]:.3f} [{s[1]:.3f}, {s[2]:.3f}]"


def ratio_text(r):
    return "n/a" if r is None else f"{r[0]:.2f} [{r[1]:.2f}, {r[2]:.2f}]"


def largest(per):
    """The largest key of {x: forks} and its forks."""
    x = max(per)
    return x, per[x]


def sizes_text(per):
    return "–".join(f"{n:,}" for n in (min(per), max(per)))


class Out:
    def __init__(self, rng):
        self.rng = rng
        self.lines = []
        self.rows = []

    def md(self, text=""):
        self.lines.append(text)

    def row(self, step, outcome, mode, hub, access, estimate, lo=None, hi=None, note=""):
        f = (lambda x: "" if x is None else f"{x:.6g}")
        self.rows.append([step, outcome, mode, hub, access, f(estimate), f(lo), f(hi), note])

    def slope(self, per):
        return cr.slope(per, self.rng) if len(per) >= 2 else (None, None, None)

    def ratio(self, top, bottom):
        return cr.ratio_ci(top, bottom, self.rng) if top and bottom else None

    def median(self, forks):
        return cr.median_ci(forks, self.rng)


# --- 09: cold random reads -----------------------------------------------------------------------

def cold_random_read(o, runs):
    path = cr.find(runs, "cold-random-read")
    run = Cells(path, {"open_read_time", "read_latency_p95", "heap_retained_delta", "resources_loaded"})
    o.md("## 09: cold random reads")
    o.md()
    o.md(f"`cold-random-read` (`{path.name}`): open a saved model cold, then K = 200 reads over W = 64 hot branches, "
         "the split modes at B = 16 partitions. Open and read time (`open_read_time`), p95 read latency "
         "(`read_latency_p95`) and live heap after (`heap_retained_delta`); slopes over N from 10⁴ to 10⁶.")
    o.md()
    o.md("| Access | Hub | Reads | Mode | Open and read, slope | p95 read, slope | Live heap, slope "
         "| Open and read at 10⁶ | p95 read at 10⁶ | Live heap at 10⁶ |")
    o.md("|---|---|---|---|---|---|---|--:|--:|--:|")
    at_top = {}
    for access in ACCESS:
        for hub in HUBS:
            for dist in ("uniform", "zipf"):
                for mode in MODES:
                    where = dict(experiment="cold-random-read", mode=mode, hub_policy=hub, access_mode=access,
                                 access_distribution=dist)
                    per = {m: run.select(m, "model_size_objects", **where)
                           for m in ("open_read_time", "read_latency_p95", "heap_retained_delta")}
                    if len(per["open_read_time"]) < 2:
                        continue
                    s = {m: o.slope(v) for m, v in per.items()}
                    top = {m: largest(v) for m, v in per.items()}
                    at_top[(access, hub, dist, mode)] = {m: t[1] for m, t in top.items()}
                    o.md(f"| {access} | `{hub.upper()}` | {dist} | {mode} | {slope_text(s['open_read_time'])} "
                         f"| {slope_text(s['read_latency_p95'])} | {slope_text(s['heap_retained_delta'])} "
                         f"| {ms(statistics.median(top['open_read_time'][1]))} "
                         f"| {ms(statistics.median(top['read_latency_p95'][1]))} "
                         f"| {mib(statistics.median(top['heap_retained_delta'][1]))} |")
                    for m in per:
                        o.row("09", f"{m} slope, {dist}", mode, hub, access, *s[m])
    o.md()
    o.md("**Tessera ÷ hand-split at 10⁶** (ratio of medians [95% CI]):")
    o.md()
    o.md("| Access | Hub | Reads | Open and read | p95 read | Live heap |")
    o.md("|---|---|---|---|---|---|")
    for access in ACCESS:
        for hub in HUBS:
            for dist in ("uniform", "zipf"):
                t, h = at_top.get((access, hub, dist, "tessera")), at_top.get((access, hub, dist, "hand-split"))
                if not t or not h:
                    continue
                r = {m: o.ratio(t[m], h[m]) for m in t}
                o.md(f"| {access} | `{hub.upper()}` | {dist} | {ratio_text(r['open_read_time'])} "
                     f"| {ratio_text(r['read_latency_p95'])} | {ratio_text(r['heap_retained_delta'])} |")
                for m, x in r.items():
                    o.row("09", f"{m} tessera / hand-split at 10^6, {dist}", "tessera", hub, access, *x)
    o.md()
    o.md("**Locality at 10⁶** (`SHARDED`, plain, uniform reads): the share of a book's authors and a loan's items "
         "inside the referrer's partition, 95% (high), 80% (medium) and 50% (low).")
    o.md()
    o.md("| Mode | Locality | Open and read | p95 read | Partitions loaded |")
    o.md("|---|---|--:|--:|--:|")
    big = (500_000, cr.N_MAX)
    for mode in MODES:
        for loc in ("high", "medium", "low"):
            where = dict(experiment="cold-random-read", mode=mode, hub_policy="sharded", access_mode="plain",
                         access_distribution="uniform", locality=loc)
            v = {m: run.select(m, "model_size_objects", sizes=big, **where)
                 for m in ("open_read_time", "read_latency_p95", "resources_loaded")}
            if not v["open_read_time"]:
                continue
            med = {m: statistics.median(next(iter(x.values()))) for m, x in v.items()}
            o.md(f"| {mode} | {loc} | {ms(med['open_read_time'])} | {ms(med['read_latency_p95'])} "
                 f"| {med['resources_loaded']:,.0f} |")
            for m, x in med.items():
                o.row("09", f"{m} at 10^6, locality {loc}", mode, "sharded", "plain", x)
    o.md()
    o.md("**3·10⁶ objects** (`SHARDED`, uniform reads, 5 forks; the monolith also at the 12 GiB heap):")
    o.md()
    o.md("| Access | Mode | Heap | Open and read | p95 read | Live heap |")
    o.md("|---|---|---|--:|--:|--:|")
    huge = (2_000_000, 4_000_000)
    for access in ACCESS:
        for mode in MODES:
            for series in ("equal", "large"):
                where = dict(experiment="cold-random-read", mode=mode, hub_policy="sharded", access_mode=access,
                             access_distribution="uniform", heap_series=series)
                v = {m: run.select(m, "model_size_objects", sizes=huge, **where)
                     for m in ("open_read_time", "read_latency_p95", "heap_retained_delta")}
                if not v["open_read_time"]:
                    if series == "equal" and mode == "monolith":
                        o.md(f"| {access} | {mode} | 1 GiB | out of memory | | |")
                    continue
                med = {m: statistics.median(next(iter(x.values()))) for m, x in v.items()}
                o.md(f"| {access} | {mode} | {'1 GiB' if series == 'equal' else '12 GiB'} "
                     f"| {ms(med['open_read_time'])} | {ms(med['read_latency_p95'])} "
                     f"| {mib(med['heap_retained_delta'])} |")
                for m, x in med.items():
                    o.row("09", f"{m} at 3*10^6, {series} heap", mode, "sharded", access, x)
    o.md()


# --- 12, 13: save time for change kinds X and O, and for k above 1 --------------------------------

def save_times(o, runs):
    kinds = cr.find(runs, "update-save", "change=X,O")
    ks = cr.find(runs, "update-save", "p.changes=4,16,64", "p.session=cold_open")
    primary = cr.find(runs, "update-save", "change=A,S", "p.changes=1", "p.session=cold_open")
    o.md("## 12, 13: save time for change kinds X and O, and for k changed partitions")
    o.md()
    o.md("Save time (`save_time`) in cold-open sessions. Their bytes written are judged in the confirmatory report "
         "under H2; this is the time. Change kinds: X adds a cross-partition reference, O edits a reference whose "
         "opposite is in another partition.")
    o.md()
    o.md(f"**Change kinds X and O** (`{kinds.name}`, k = 1; slope over N from 10⁴ to 10⁶, and the median at 10⁶):")
    o.md()
    o.md("| Access | Hub | Kind | Tessera | Hand-split | Monolith | Tessera ÷ hand-split at 10⁶ |")
    o.md("|---|---|---|---|---|---|---|")
    run = Cells(kinds, {"save_time"})
    for access in ACCESS:
        for hub in HUBS:
            for kind in "XO":
                cols, top = [], {}
                for mode in MODES:
                    per = run.select("save_time", "model_size_objects", experiment="update-save", mode=mode,
                                     hub_policy=hub, access_mode=access, change_kind=kind, changes="1",
                                     session="cold_open")
                    if len(per) < 2:
                        cols.append("n/a")
                        continue
                    s = o.slope(per)
                    top[mode] = largest(per)[1]
                    cols.append(f"{slope_text(s)}; {ms(statistics.median(top[mode]))}")
                    o.row("12", f"save time slope, {kind}", mode, hub, access, *s)
                    o.row("12", f"save time at 10^6, {kind}", mode, hub, access, statistics.median(top[mode]))
                r = o.ratio(top.get("tessera"), top.get("hand-split"))
                if r:
                    o.row("12", f"save time tessera / hand-split at 10^6, {kind}", "tessera", hub, access, *r)
                o.md(f"| {access} | `{hub.upper()}` | {kind} | " + " | ".join(cols) + f" | {ratio_text(r)} |")
    o.md()
    o.md(f"**k changed partitions** (`{ks.name}`, change kind A, plain; k = 1 from `{primary.name}`). Per mode at 10⁶: "
         "the median save time at each k, and the slope of log save time against log k, which is 1 when the cost "
         "is proportional to the partitions changed and 0 when it does not depend on them.")
    o.md()
    o.md("| Hub | Mode | k = 1 | k = 4 | k = 16 | k = 64 | Slope over k [95% CI] |")
    o.md("|---|---|--:|--:|--:|--:|---|")
    big = (500_000, cr.N_MAX)
    one, many = Cells(primary, {"save_time"}), Cells(ks, {"save_time"})
    for hub in HUBS:
        for mode in MODES:
            base = dict(experiment="update-save", mode=mode, hub_policy=hub, access_mode="plain",
                        change_kind="A", session="cold_open")
            per_k = {}
            for k, src in (("1", one), ("4", many), ("16", many), ("64", many)):
                v = src.select("save_time", "changes", sizes=big, changes=k, **base)
                if v:
                    per_k[int(k)] = v[int(k)]
            if len(per_k) < 2:
                continue
            s = o.slope(per_k)
            o.md(f"| `{hub.upper()}` | {mode} | "
                 + " | ".join(ms(statistics.median(per_k[k])) if k in per_k else "n/a" for k in (1, 4, 16, 64))
                 + f" | {slope_text(s)} |")
            o.row("13", "save time slope over k at 10^6", mode, hub, "plain", *s)
            for k, v in per_k.items():
                o.row("13", f"save time at 10^6, k={k}", mode, hub, "plain", statistics.median(v))
    o.md()
    o.md("**Over N at each k** (plain): the save-time slope over N from 10⁴ to 10⁶.")
    o.md()
    o.md("| Hub | k | Tessera | Hand-split | Monolith |")
    o.md("|---|--:|---|---|---|")
    for hub in HUBS:
        for k in ("4", "16", "64"):
            cols = []
            for mode in MODES:
                per = many.select("save_time", "model_size_objects", experiment="update-save", mode=mode,
                                  hub_policy=hub, access_mode="plain", change_kind="A", changes=k,
                                  session="cold_open")
                s = o.slope(per)
                cols.append(slope_text(s))
                if s[0] is not None:
                    o.row("13", f"save time slope over N, k={k}", mode, hub, "plain", *s)
            o.md(f"| `{hub.upper()}` | {k} | " + " | ".join(cols) + " |")
    o.md()


# --- 15, 16: the fan-out and full traversals -----------------------------------------------------

def traversals(o, runs):
    o.md("## 15, 16: the fan-out and full traversals")
    o.md()
    o.md("H1's exploratory workloads, the split modes at B = 64 partitions. The **fan-out traversal** walks "
         "`author.books` for the shared writers, whose books span many branches, so its working set is not fixed. "
         "The **full traversal** visits every object once with eviction on; its time should grow with N in every "
         "mode and its memory should be bounded by B. Peak heap (`heap_peak`), live heap after (`heap_retained_delta`) "
         "and the partitions resident at the end (`resident_resources`); slopes over N from 10⁴ to 10⁶.")
    failures = defaultdict(int)
    for name, metric in (("fan-out", "fan_out_time"), ("full-traversal", "traversal_time")):
        path = cr.find(runs, name)
        with open(path / "failures.csv", newline="") as f:
            for row in csv.DictReader(f):
                failures[(name, row["mode"], row["hub_policy"], row["access_mode"], row["model_size_objects"])] += 1
        run = Cells(path, {metric, "heap_peak", "heap_retained_delta", "resident_resources",
                           "partition_loads_distinct"})
        o.md()
        o.md(f"**{name}** (`{path.name}`):")
        o.md()
        o.md("| Access | Hub | Mode | Sizes | Time, slope | Time at largest | Peak heap, slope | Peak heap, smallest "
             "→ largest | Live heap, slope | Live heap at largest | Resident partitions at largest |")
        o.md("|---|---|---|---|---|--:|---|---|---|--:|--:|")
        ratios = []
        for access in ACCESS:
            for hub in HUBS:
                tops = {}
                for mode in MODES:
                    where = dict(experiment=name, mode=mode, hub_policy=hub, access_mode=access)
                    per = {m: run.select(m, "model_size_objects", **where)
                           for m in (metric, "heap_peak", "heap_retained_delta", "resident_resources")}
                    if len(per[metric]) < 2:
                        continue
                    s = {m: o.slope(v) for m, v in per.items() if m != "resident_resources"}
                    n_top, t_top = largest(per[metric])
                    tops[mode] = (n_top, t_top)
                    peak = per["heap_peak"]
                    o.md(f"| {access} | `{hub.upper()}` | {mode} | {sizes_text(per[metric])} | {slope_text(s[metric])} "
                         f"| {ms(statistics.median(t_top))} | {slope_text(s['heap_peak'])} "
                         f"| {mib(statistics.median(peak[min(peak)]))} → {mib(statistics.median(peak[max(peak)]))} "
                         f"| {slope_text(s['heap_retained_delta'])} "
                         f"| {mib(statistics.median(largest(per['heap_retained_delta'])[1]))} "
                         f"| {statistics.median(largest(per['resident_resources'])[1]):,.0f} |")
                    for m, x in s.items():
                        o.row(name, f"{m} slope", mode, hub, access, *x)
                    o.row(name, f"{metric} at {n_top}", mode, hub, access, statistics.median(t_top))
                if "tessera" in tops and "hand-split" in tops and tops["tessera"][0] == tops["hand-split"][0]:
                    r = o.ratio(tops["tessera"][1], tops["hand-split"][1])
                    o.row(name, f"{metric} tessera / hand-split at {tops['tessera'][0]}", "tessera", hub, access, *r)
                    ratios.append(f"{access}, `{hub.upper()}`, N = {tops['tessera'][0]:,}: {ratio_text(r)}")
        o.md()
        o.md("Tessera ÷ hand-split, time at the largest size both completed: " + "; ".join(ratios) + ".")
    o.md()
    oom = [(k, v) for k, v in failures.items() if v]
    if oom:
        o.md("**Out of memory at the equal heap**, recorded in `failures.csv` and left out of the slopes above: "
             + "; ".join(f"{name}, {mode}, `{hub.upper()}`, {access}, N = {int(n):,}: {v} forks"
                         for (name, mode, hub, access, n), v in sorted(oom)) + ".")
        o.md()


# --- 17, 18, 19: dynamic against generated objects -----------------------------------------------

def implementations(o, runs):
    both = ("dynamic", "generated")
    rm = run_of(runs, ["read-mix"], "hub=sharded", "w=8", implementations=both)
    us_ = run_of(runs, ["update-save"], "change=A", "p.changes=1", "p.session=cold_open", implementations=both)
    sw = run_of(runs, ["partition-size-sweep"], "size>=900000", implementations=both)
    o.md("## 17, 18, 19: dynamic against generated objects")
    o.md()
    o.md("The plan's threat to internal validity: dynamic EMF objects hold their values in a settings array, generated "
         "ones in fields. Each primary outcome's cells ran under both, paired in one run with their forks shuffled "
         "together, plain access only. For each, the outcome under each implementation, its verdict by the "
         "confirmatory rule, and generated ÷ dynamic at 10⁶.")
    o.md()
    o.md("| Outcome | Mode | Dynamic | Generated | Generated ÷ dynamic at 10⁶ |")
    o.md("|---|---|---|---|---|")
    verdicts = []

    # H1: live heap in the read mix, W = 8, B = 64, SHARDED; against if the slope's lower bound > 0.10 or 10^6/10^4 > 1.5.
    run = Cells(rm, {"heap_retained_delta"})
    for mode in MODES:
        res = {}
        for impl in both:
            where = dict(experiment="read-mix", mode=mode, working_set="8", hub_policy="sharded", access_mode="plain",
                         implementation=impl)
            if mode != "monolith":
                where["eviction_budget"] = "64"
            per = run.select("heap_retained_delta", "model_size_objects", **where)
            s = o.slope(per)
            r = statistics.median(per[max(per)]) / statistics.median(per[min(per)])
            res[impl] = (s, r, per)
            o.row("17", f"H1 live-heap slope, {impl}", mode, "sharded", "plain", *s)
        ratio = o.ratio(largest(res["generated"][2])[1], largest(res["dynamic"][2])[1])
        o.row("17", "H1 live heap generated / dynamic at 10^6", mode, "sharded", "plain", *ratio)
        o.md(f"| H1, live-heap slope (`{rm.name}`, 5 forks) | {mode} | {slope_text(res['dynamic'][0])} "
             f"| {slope_text(res['generated'][0])} | {ratio_text(ratio)} |")
        if mode == "tessera":
            for impl in both:
                s, r, _ = res[impl]
                against = (s[1] is not None and s[1] > cr.SLOPE_BOUND) or r > cr.RATIO_BOUND
                verdicts.append(("H1", "`SHARDED`", impl, against))

    # H2: save time, change A, k = 1; against if the slope's lower bound > 0.10 (bytes written do not depend on the objects).
    run = Cells(us_, {"save_time", "bytes_written"})
    identical = []
    for hub in HUBS:
        for mode in MODES:
            res = {}
            for impl in both:
                per = run.select("save_time", "model_size_objects", experiment="update-save", mode=mode,
                                 hub_policy=hub, access_mode="plain", change_kind="A", changes="1",
                                 session="cold_open", implementation=impl)
                res[impl] = (o.slope(per), per)
                o.row("18", f"H2 save-time slope, {impl}", mode, hub, "plain", *res[impl][0])
            ratio = o.ratio(largest(res["generated"][1])[1], largest(res["dynamic"][1])[1])
            o.row("18", "H2 save time generated / dynamic at 10^6", mode, hub, "plain", *ratio)
            o.md(f"| H2, save-time slope, `{hub.upper()}` (`{us_.name}`) | {mode} | {slope_text(res['dynamic'][0])} "
                 f"| {slope_text(res['generated'][0])} | {ratio_text(ratio)} |")
            if mode == "tessera":
                for impl in both:
                    s = res[impl][0]
                    verdicts.append(("H2", f"`{hub.upper()}`", impl, s[1] is not None and s[1] > cr.SLOPE_BOUND))
        same = []
        for impl in both:
            b = run.select("bytes_written", "model_size_objects", experiment="update-save", mode="tessera",
                           hub_policy=hub, access_mode="plain", change_kind="A", changes="1", session="cold_open",
                           implementation=impl)
            same.append({n: statistics.median(v) for n, v in b.items()})
        o.row("18", "bytes written identical under both implementations", "tessera", hub, "plain",
              None, note=str(same[0] == same[1]).lower())
        identical.append((hub, same[0] == same[1]))

    # H3: at 10^6, against if s = 10 is best on both p95 read latency and persist time, or s >= 100 is within noise of it.
    run = Cells(sw, {"read_latency_p95", "persist_time"})
    big = (500_000, cr.N_MAX)
    for hub in HUBS:
        for impl in both:
            t = {}
            for metric in ("read_latency_p95", "persist_time"):
                per = run.select(metric, "objects_per_partition", sizes=big, experiment="partition-size-sweep",
                                 mode="tessera", hub_policy=hub, access_mode="plain", implementation=impl)
                for s_, forks in per.items():
                    t.setdefault(s_, {})[metric] = o.median(forks)
            sizes = sorted(t)
            finest = sizes[0]
            best_lat = min(sizes, key=lambda s_: t[s_]["read_latency_p95"][0])
            best_per = min(sizes, key=lambda s_: t[s_]["persist_time"][0])

            def overlaps(a, b):
                return a[1] <= b[2] and b[1] <= a[2]
            noise = all(overlaps(t[s_][m], t[finest][m]) for s_ in sizes if s_ >= 100
                        for m in ("read_latency_p95", "persist_time"))
            against = (best_lat == finest and best_per == finest) or noise
            verdicts.append(("H3", f"`{hub.upper()}`", impl, against))
            o.row("19", f"H3 best p95 read latency s, {impl}", "tessera", hub, "plain", best_lat)
            o.row("19", f"H3 lowest persist time s, {impl}", "tessera", hub, "plain", best_per)
        for metric, label in (("read_latency_p95", "p95 read"), ("persist_time", "persist")):
            for s_ in (10, 89, 1000):
                vals = {impl: run.select(metric, "objects_per_partition", sizes=big,
                                         experiment="partition-size-sweep", mode="tessera", hub_policy=hub,
                                         access_mode="plain", implementation=impl).get(s_) for impl in both}
                if not vals["dynamic"] or not vals["generated"]:
                    continue
                ratio = o.ratio(vals["generated"], vals["dynamic"])
                o.row("19", f"H3 {metric} generated / dynamic, s={s_}", "tessera", hub, "plain", *ratio)
                o.md(f"| H3, {label} at s = {s_}, `{hub.upper()}` (`{sw.name}`) | tessera "
                     f"| {ms(statistics.median(vals['dynamic']))} | {ms(statistics.median(vals['generated']))} "
                     f"| {ratio_text(ratio)} |")
    o.md()
    if all(same for _, same in identical):
        o.md("Tessera's bytes written per save, the median at each size, are identical under both implementations, "
             "under both hub policies.")
    else:
        o.md("Tessera's bytes written per save differ between the implementations under: "
             + ", ".join(f"`{hub.upper()}`" for hub, same in identical if not same) + ".")
    o.md()
    o.md("**Verdicts under each implementation** (Tessera, plain, by the confirmatory rules; H2's other rules, on bytes "
         "written and build sessions, are not part of these runs):")
    o.md()
    o.md("| Hypothesis | Hub | Dynamic | Generated |")
    o.md("|---|---|---|---|")
    table = defaultdict(dict)
    for h, hub, impl, against in verdicts:
        table[(h, hub)][impl] = "against" if against else "consistent"
    changed = []
    for (h, hub), v in table.items():
        label = "H2, primary outcome only" if h == "H2" else h
        o.md(f"| {label} | {hub} | {v['dynamic']} | {v['generated']} |")
        o.row("17-19", f"{h} verdict", "tessera", hub.strip('`').lower(), "plain", None,
              note=f"dynamic {v['dynamic']}, generated {v['generated']}")
        if v["dynamic"] != v["generated"]:
            changed.append(f"{h} {hub}")
    o.md()
    o.md("**No verdict changes** with the objects' implementation." if not changed
         else f"**The verdict changes** with the objects' implementation for: {', '.join(changed)}.")
    o.md()


# --- 20: the JMH microbenchmarks -----------------------------------------------------------------

def microbenchmarks(o, runs):
    path = run_of(runs, ["small-update", "reference-hop"])
    run = Cells(path, {"update_save_time", "containment_hop_time", "cross_reference_time"})
    o.md("## 20: the microbenchmarks")
    o.md()
    o.md(f"JMH (`{path.name}`, plain, `SHARDED`, dynamic objects; 10 forks of 20 measured iterations): "
         "`small-update` edits one attribute and saves in a build session; `reference-hop` follows a containment "
         "reference, and a cross-reference into a partition that is not loaded. Time per operation, the median over "
         "forks, and Tessera ÷ hand-split.")
    o.md()
    o.md("| Benchmark | N | Monolith | Hand-split | Tessera | Tessera ÷ hand-split |")
    o.md("|---|--:|--:|--:|--:|---|")
    for metric, label in (("update_save_time", "update and save"), ("containment_hop_time", "containment hop"),
                          ("cross_reference_time", "cross-reference")):
        per_mode = {mode: run.select(metric, "model_size_objects", sizes=None, mode=mode, hub_policy="sharded",
                                     access_mode="plain") for mode in MODES}
        for n in sorted(per_mode["tessera"]):
            cells = {m: per_mode[m].get(n) for m in MODES}
            r = o.ratio(cells["tessera"], cells["hand-split"])
            fmt = (lambda v: "n/a" if not v else (us(statistics.median(v)) if statistics.median(v) >= 1e3
                                                  else f"{statistics.median(v):,.1f} ns"))
            o.md(f"| {label} | {n:,} | {fmt(cells['monolith'])} | {fmt(cells['hand-split'])} | {fmt(cells['tessera'])} "
                 f"| {ratio_text(r)} |")
            for m in MODES:
                if cells[m]:
                    o.row("20", f"{metric} at {n}", m, "sharded", "plain", statistics.median(cells[m]))
            if r:
                o.row("20", f"{metric} tessera / hand-split at {n}", "tessera", "sharded", "plain", *r)
        for mode in MODES:
            s = o.slope(per_mode[mode])
            if s[0] is not None:
                o.row("20", f"{metric} slope over N", mode, "sharded", "plain", *s)
        o.md(f"| {label}, slope over N | | " + " | ".join(slope_text(o.slope(per_mode[m]))
                                                       for m in ("monolith", "hand-split", "tessera")) + " | |")
    o.md()


def main(argv):
    out = Path(argv[argv.index("--out") + 1])
    runs = [Path(a) for a in argv[1:] if Path(a).is_dir() and (Path(a) / "environment.json").exists()]
    commits = {json.loads((r / "environment.json").read_text())["git"]["commit"][:7] for r in runs}
    o = Out(random.Random(SEED))
    o.md("# Confirmatory runs: the exploratory steps")
    o.md()
    o.md(f"Generated by `tools/research/exploratory_report.py` from {len(runs)} run directories, all of commit "
         f"`{', '.join(sorted(commits))}`. Do not edit by hand: change the script and run it again. Nothing here "
         "decides a hypothesis; the verdicts are in [the confirmatory report](confirmatory.md).")
    o.md()
    o.md("Unless stated: the equal 1 GiB heap, locality medium, dynamic objects; a fork's value is the median of its "
         "measured iterations; slopes are Theil–Sen over every fork with a percentile bootstrap 95% interval; ratios "
         "are of medians over forks.")
    o.md()
    cold_random_read(o, runs)
    save_times(o, runs)
    traversals(o, runs)
    implementations(o, runs)
    microbenchmarks(o, runs)
    out.mkdir(parents=True, exist_ok=True)
    (out / "exploratory.md").write_text("\n".join(o.lines).rstrip() + "\n")
    with open(out / "exploratory.csv", "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["step", "outcome", "mode", "hub_policy", "access_mode", "estimate", "lo95", "hi95", "note"])
        w.writerows(o.rows)
    print(f"wrote {out / 'exploratory.md'} and {out / 'exploratory.csv'}")


if __name__ == "__main__":
    main(sys.argv)
