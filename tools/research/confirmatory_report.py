#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""The confirmatory runs' report: each hypothesis judged by the experiment plan's rules as written.

Reads the confirmatory run directories (docs/research/results/raw/<run-id>/, one per step of
tools/research/confirmatory.sh), finds each step's run by the experiment and filters its
environment.json records, and writes into --out:

    confirmatory.md     the verdicts, with every number they rest on
    confirmatory.csv    every slope, ratio and median the report computes, one row each
    h1b-<access mode>/  the heap breakdown's fits (tools/heap_breakdown_report.py), per access mode

The rules are the plan's ("What counts against the hypotheses", "Primary outcomes", "Statistics"):

- A fork's value is the median of its measured iterations. Slopes are Theil-Sen over every fork's
  (log N, log value), N in [10^4, 10^6], with a percentile bootstrap 95% interval (forks resampled within
  each size). Ratios are of medians over forks, with the same bootstrap.
- Every primary outcome is judged under plain access; the same outcome under EMF Transaction is computed
  the same way and reported beside it, deciding nothing.
- The plan names hub policy SHARDED for H1's primary outcome and no hub policy for H2's or H3's, so H2 and
  H3 are judged under each hub policy and both verdicts are reported.

With --readme README.md it also rewrites the README's results section, the lines between
"<!-- confirmatory:start -->" and "<!-- confirmatory:end -->", from the same runs, so its numbers are
derived and never retyped (the plan's guardrail 7).

Standard library only:
    python3 tools/research/confirmatory_report.py RUN-DIR... --out DIR [--readme README.md]
"""
import contextlib
import csv
import io
import json
import math
import random
import statistics
import sys
import textwrap
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import heap_breakdown_report as hb  # noqa: E402  (tools/heap_breakdown_report.py: H1b's fit)

RESAMPLES = 2000
SEED = 1
N_MIN, N_MAX = 5_000, 1_500_000      # the plan's sizes 10^4 to 10^6; 3*10^6 is exploratory
SLOPE_BOUND = 0.10                   # H1, H2: a slope whose CI lower bound is above this counts against
RATIO_BOUND = 1.5                    # H1: median live heap at 10^6 against 10^4
H1B_SHARE = 0.02                     # H1b: b's upper bound against 2% of the monolith's bytes per object
H1B_RESIDUAL = 0.15                  # H1b: the fit's largest unexplained share of a cell
OVERHEAD = 0.25                      # workstream 1: Tessera's c above the hand-split's by more than this
REGISTRY_SHARE = 0.10                # H2, build sessions: the registry scan's share of save time at 10^6
MODES = ["tessera", "hand-split", "monolith"]
HUBS = ["sharded", "root"]
ACCESS = ["plain", "emf_transaction"]

KEY = ["experiment", "mode", "model_size_objects", "objects_per_partition", "eviction_budget", "working_set",
       "hub_policy", "access_mode", "heap_series", "locality", "implementation", "change_kind", "changes",
       "session", "access_distribution"]


# --- statistics ----------------------------------------------------------------------------------

def quantile(sorted_values, p):
    return hb.quantile(sorted_values, p)


def slope(per_size, rng):
    """Theil-Sen slope of log(value) on log(N) over per-fork values, with a bootstrap 95% interval."""
    return hb.slope_with_interval(per_size, rng)


def median_ci(values, rng):
    values = list(values)
    m = statistics.median(values)
    if len(values) == 1:
        return m, m, m
    boot = sorted(statistics.median([rng.choice(values) for _ in values]) for _ in range(RESAMPLES))
    return m, quantile(boot, 0.025), quantile(boot, 0.975)


def ratio_ci(top, bottom, rng):
    """Ratio of medians, with a bootstrap interval resampling each side's forks."""
    r = statistics.median(top) / statistics.median(bottom)
    boot = sorted(statistics.median([rng.choice(top) for _ in top])
                  / statistics.median([rng.choice(bottom) for _ in bottom]) for _ in range(RESAMPLES))
    return r, quantile(boot, 0.025), quantile(boot, 0.975)


# --- reading -------------------------------------------------------------------------------------

def runner(run):
    return json.loads((run / "environment.json").read_text())["runner"]


def find(runs, experiment, *only, implementations=("dynamic",), min_heap=False):
    """The run of one confirmatory step: its experiments and --only filters, as environment.json records."""
    hits = []
    for run in runs:
        r = runner(run)
        has_min_heap = (run / "min-heap.csv").exists()
        if (r["experiments"] == [experiment] and sorted(r.get("only") or []) == sorted(only)
                and sorted(r.get("implementations") or []) == sorted(implementations) and has_min_heap == min_heap):
            hits.append(run)
    if len(hits) != 1:
        raise SystemExit(f"expected one run of {experiment} {only} {implementations}, found {len(hits)}")
    return hits[0]


class Run:
    """One run's measurements: (cell key, metric) -> {fork: [values]}; a fork's value is their median."""

    def __init__(self, path, metrics):
        self.path = path
        self.cells = defaultdict(lambda: defaultdict(list))
        with open(path / "measurements.csv", newline="") as f:
            for row in csv.DictReader(f):
                if row["metric"] in metrics:
                    key = tuple(row.get(k, "") for k in KEY)
                    self.cells[(key, row["metric"])][row["fork"]].append(float(row["value"]))

    def forks(self, metric, **where):
        """{N: [per-fork value]} over the cells matching `where`, N in the plan's range."""
        out = defaultdict(list)
        for (key, m), forks in self.cells.items():
            if m != metric:
                continue
            cell = dict(zip(KEY, key))
            if any(cell[k] != v for k, v in where.items()):
                continue
            n = int(cell["model_size_objects"])
            if N_MIN <= n <= N_MAX:
                out[n].extend(statistics.median(v) for v in forks.values())
        return dict(out)


# --- report --------------------------------------------------------------------------------------

class Report:
    def __init__(self):
        self.lines = []
        self.rows = []

    def md(self, text=""):
        self.lines.append(text)

    def row(self, section, outcome, mode, hub, access, estimate, lo, hi, note=""):
        self.rows.append([section, outcome, mode, hub, access, f"{estimate:.6g}" if estimate is not None else "",
                          f"{lo:.6g}" if lo is not None else "", f"{hi:.6g}" if hi is not None else "", note])


def mib(x):
    return f"{x / 2**20:.2f} MiB"


def fmt_slope(s):
    est, lo, hi = s
    return "n/a" if est is None else f"{est:.4f} [{lo:.4f}, {hi:.4f}]"


def by_size(per_size):
    return {n: per_size[n] for n in sorted(per_size)}


def smallest_largest(per_size):
    ns = sorted(per_size)
    return ns[0], ns[-1]


def h1_section(rep, runs, rng):
    rep.md("## H1: memory tracks the working set")
    rep.md()
    rep.md("Live heap (`heap_retained_delta`) in the steady-state read mix at W = 8, B = 64 (split modes), the equal "
           "heap, locality medium, dynamic objects; slope over N from 10⁴ to 10⁶. **Judged:** Tessera, `SHARDED`, "
           "plain access. Against H1: the slope's 95% CI lower bound above 0.10, or the median at 10⁶ above 1.5× "
           "the median at 10⁴.")
    rep.md()
    step = {("plain", "root"): find(runs, "read-mix", "access_mode=plain", "hub=root"),
            ("plain", "sharded"): find(runs, "read-mix", "access_mode=plain", "hub=sharded"),
            ("emf_transaction", "root"): find(runs, "read-mix", "access_mode=emf_transaction", "hub=root"),
            ("emf_transaction", "sharded"): find(runs, "read-mix", "access_mode=emf_transaction", "hub=sharded")}
    data = {k: Run(p, {"heap_retained_delta"}) for k, p in step.items()}
    verdict = None
    manipulation = None
    monolith_per_object = None
    rep.md("| Access | Hub | Mode | Slope [95% CI] | Median at 10⁴ | Median at 10⁶ | 10⁶ / 10⁴ [95% CI] | Run |")
    rep.md("|---|---|---|---|--:|--:|---|---|")
    for access in ACCESS:
        for hub in HUBS:
            run = data[(access, hub)]
            for mode in MODES:
                where = dict(experiment="read-mix", mode=mode, working_set="8", hub_policy=hub, access_mode=access,
                             heap_series="equal", locality="medium", implementation="dynamic")
                if mode != "monolith":
                    where["eviction_budget"] = "64"
                per_size = run.forks("heap_retained_delta", **where)
                if len(per_size) < 2:
                    continue
                s = slope(by_size(per_size), rng)
                lo_n, hi_n = smallest_largest(per_size)
                r = ratio_ci(per_size[hi_n], per_size[lo_n], rng)
                rep.md(f"| {access} | `{hub.upper()}` | {mode} | {fmt_slope(s)} | {mib(statistics.median(per_size[lo_n]))} "
                       f"| {mib(statistics.median(per_size[hi_n]))} | {r[0]:.2f} [{r[1]:.2f}, {r[2]:.2f}] "
                       f"| `{run.path.name}` |")
                rep.row("H1", "live-heap slope", mode, hub, access, *s)
                rep.row("H1", "live heap 10^6 / 10^4", mode, hub, access, *r)
                if (access, hub, mode) == ("plain", "sharded", "tessera"):
                    against = (s[1] is not None and s[1] > SLOPE_BOUND) or r[0] > RATIO_BOUND
                    verdict = (s, r, against)
                if (access, hub, mode) == ("plain", "sharded", "monolith"):
                    manipulation = s
                    monolith_per_object = statistics.median(per_size[hi_n]) / hi_n
    rep.md()
    if manipulation is not None:
        ok = manipulation[1] is not None and manipulation[1] <= 1 <= manipulation[2] and not (
            manipulation[1] <= 0.5 <= manipulation[2])
        miss = 0 if ok else min(abs(manipulation[1] - 1), abs(manipulation[2] - 1))
        rule = ("**Manipulation check** (the monolith's live-heap slope, plain, `SHARDED`, must have a 95% CI that "
                f"includes 1 and excludes 0.5): {fmt_slope(manipulation)}. ")
        if ok:
            rep.md(rule + "**Passes.**")
        else:
            rep.md(rule + f"**Fails as written:** the interval misses 1 by {miss:.4f}. By the plan's rule no H1 "
                   "conclusion is drawn; the rule's result below is reported, not concluded from.")
        rep.row("H1", "manipulation check: monolith live-heap slope", "monolith", "sharded", "plain", *manipulation,
                "passes" if ok else "fails as written")
        rep.md()
    s, r, against = verdict
    rep.md(f"**Verdict, H1 (Tessera, `SHARDED`, plain):** slope {fmt_slope(s)}, 10⁶ / 10⁴ = {r[0]:.2f}. "
           f"**{'Counts against H1' if against else 'Consistent with H1'}**"
           f"{': ' + ('the slope CI lower bound is above 0.10' if s[1] > SLOPE_BOUND else '') + (' and ' if s[1] > SLOPE_BOUND and r[0] > RATIO_BOUND else '') + ('the ratio is above 1.5' if r[0] > RATIO_BOUND else '') if against else ''}.")
    rep.md()

    # Minimum heap, beside H1's primary outcome (step 07): one search per configuration, so a point slope.
    mh_run = find(runs, "read-mix", "hub=sharded", "w=8", min_heap=True)
    mh = Run(mh_run, {"min_heap", "min_heap_at_floor"})
    rep.md(f"**Minimum heap** beside it (`{mh_run.name}`, W = 8, `SHARDED`; one bisection per configuration, from a "
           "floor of 32 MiB). A search that completes at the floor reports the floor, so \"≤ 32\" is an upper bound and "
           "a series at the floor has no slope.")
    rep.md()
    sizes = None
    lines = []
    for access in ACCESS:
        for mode in MODES:
            where = dict(experiment="read-mix", mode=mode, working_set="8", hub_policy="sharded", access_mode=access,
                         locality="medium", implementation="dynamic")
            per_size = mh.forks("min_heap", **where)
            floor = mh.forks("min_heap_at_floor", **where)
            if len(per_size) < 2:
                continue
            sizes = sorted(per_size)
            cells = []
            for n in sizes:
                v = statistics.median(per_size[n])
                at_floor = floor.get(n) and statistics.median(floor[n]) >= 1
                cells.append(f"≤ {v / 2**20:.0f}" if at_floor else f"{v / 2**20:.0f}")
                rep.row("H1", f"minimum heap (MiB), N={n}", mode, "sharded", access, v / 2**20, None, None,
                        "at the floor: an upper bound" if at_floor else "")
            lines.append(f"| {access} | {mode} | " + " | ".join(cells) + " |")
    rep.md("| Access | Mode | " + " | ".join(f"N = {n:,}" for n in sizes) + " |")
    rep.md("|---|---|" + "--:|" * len(sizes))
    for line in lines:
        rep.md(line)
    rep.md()
    rep.md("Minimum heap in MiB.")
    rep.md()
    return monolith_per_object


def h1b_section(rep, runs, out, monolith_per_object):
    rep.md("## H1b: where the heap that grows with N goes")
    rep.md()
    run = find(runs, "heap-breakdown")
    threshold = H1B_SHARE * monolith_per_object
    rep.md(f"`heap_used` at checkpoint `touched`, R = 0, `SHARDED`, fitted per mode as a + b·N + c·P over the eight cells "
           f"(`{run.name}`, `tools/heap_breakdown_report.py --access-mode`). **Judged:** Tessera, plain. Against H1b: "
           f"b's 95% upper bound above 2% of the monolith's retained bytes per object (the read mix at 10⁶: "
           f"{monolith_per_object:.0f} B, so **{threshold:.1f} B**), or a cell's `heap_used` more than 15% unexplained.")
    rep.md()
    rep.md("| Access | Mode | b, B per object [95%] | c, B per partition [95%] | Largest residual |")
    rep.md("|---|---|---|---|--:|")
    fitted = {}
    for access in ACCESS:
        values = hb.read(str(run), access)
        with contextlib.redirect_stdout(io.StringIO()):
            hb_rows = hb.report(values, random.Random(SEED))
            fit_rows = hb.fits(values, random.Random(SEED))
        target = out / f"h1b-{access}"
        target.mkdir(parents=True, exist_ok=True)
        with open(target / "memory-decomposition.csv", "w", newline="") as f:
            w = csv.writer(f)
            w.writerow(["mode", "hub_policy", "objects_per_partition", "application_held", "checkpoint", "term",
                        "model_size_objects", "forks", "median", "q25", "q75", "min", "max",
                        "slope", "slope_lo95", "slope_hi95"])
            w.writerows(hb_rows)
        with open(target / "per-object-partition.csv", "w", newline="") as f:
            w = csv.writer(f)
            w.writerow(["mode", "hub_policy", "checkpoint", "term", "cells", "a_bytes", "b_bytes_per_object",
                        "b_lo95", "b_hi95", "c_bytes_per_partition", "c_lo95", "c_hi95", "max_residual_share"])
            w.writerows(fit_rows)
        for mode in sorted({k[0] for k in values}):
            hb.figure(values, mode, target / f"heap-breakdown-{mode}.svg")
        for r in fit_rows:
            mode, hub, at, term = r[:4]
            if hub == "sharded" and at == "touched" and term == "heap_used":
                b, blo, bhi, c, clo, chi, resid = (float(x) for x in r[6:13])
                fitted[(access, mode)] = (b, blo, bhi, c, clo, chi, resid)
                rep.md(f"| {access} | {mode} | {b:.2f} [{blo:.2f}, {bhi:.2f}] | {c:.0f} [{clo:.0f}, {chi:.0f}] | "
                       f"{resid:.1%} |")
                rep.row("H1b", "b (B/object)", mode, hub, access, b, blo, bhi)
                rep.row("H1b", "c (B/partition)", mode, hub, access, c, clo, chi)
                rep.row("H1b", "largest residual share", mode, hub, access, resid, None, None)
    rep.md()
    b, blo, bhi, c, clo, chi, resid = fitted[("plain", "tessera")]
    b_against = bhi > threshold
    fit_against = resid > H1B_RESIDUAL
    rep.md(f"**Verdict, H1b (Tessera, plain):** b's upper bound {bhi:.2f} B against {threshold:.1f} B: "
           f"{'above, against H1b' if b_against else 'below'}; largest residual {resid:.1%} against 15%: "
           f"{'above, so a + b·N + c·P is not an adequate description' if fit_against else 'within'}. "
           f"**{'Counts against H1b' if b_against or fit_against else 'Consistent with H1b'}.**")
    rep.md()
    hs = fitted[("plain", "hand-split")]
    excess = c / hs[3] - 1
    rep.md(f"**Tessera's c against the hand-split's** (workstream 1's rule, a finding about Tessera, not a test of H1b): "
           f"{c:.0f} against {hs[3]:.0f} B per partition, {excess:+.0%}"
           f"{': above 25%, a headline finding' if excess > OVERHEAD else ''}. The sub-terms responsible are in "
           f"`h1b-plain/per-object-partition.csv`.")
    rep.md()
    return fitted


def save_slopes(rep, runs, rng, section, metric, label, steps, kinds_ks, sessions):
    """Slopes of `metric` over N per mode, hub, access, change kind and k; returns {(mode, hub, access, kind, k): s}."""
    out = {}
    for run_path in steps:
        run = Run(run_path, {metric})
        for (kind, k) in kinds_ks:
            for session in sessions:
                for access in ACCESS:
                    for hub in HUBS:
                        for mode in MODES:
                            where = dict(experiment="update-save", mode=mode, hub_policy=hub, access_mode=access,
                                         heap_series="equal", locality="medium", implementation="dynamic",
                                         change_kind=kind, changes=k, session=session)
                            per_size = run.forks(metric, **where)
                            if len(per_size) < 2:
                                continue
                            s = slope(by_size(per_size), rng)
                            out[(mode, hub, access, kind, k, session)] = (s, per_size, run_path.name)
                            rep.row(section, f"{label} slope, {kind}, k={k}, {session}", mode, hub, access, *s)
    return out


def h2_section(rep, runs, rng):
    rep.md("## H2: save cost tracks changed partitions")
    rep.md()
    rep.md("Save time (`save_time`) and bytes written per save (`bytes_written`) in `update-save`, cold-open sessions, "
           "the equal heap, locality medium, dynamic objects; slopes over N from 10⁴ to 10⁶. **Judged:** Tessera, plain, "
           "each hub policy (the plan names none for H2). Against H2: the save-time slope at k = 1, change kind A has a "
           "95% CI lower bound above 0.10, or the bytes-written slope does in any change kind and k.")
    rep.md()
    primary = find(runs, "update-save", "change=A,S", "p.changes=1", "p.session=cold_open")
    kinds = find(runs, "update-save", "change=X,O")
    ks = find(runs, "update-save", "p.changes=4,16,64", "p.session=cold_open")
    build = find(runs, "update-save", "p.session=build_session")
    time = save_slopes(rep, runs, rng, "H2", "save_time", "save time", [primary], [("A", "1"), ("S", "1")],
                       ["cold_open"])
    grid = [(c, k) for c in "ASXO" for k in ("1", "4", "16", "64")]
    written = save_slopes(rep, runs, rng, "H2", "bytes_written", "bytes written", [primary, kinds, ks], grid,
                          ["cold_open"])
    rep.md("**Save time, k = 1** (runs " + f"`{primary.name}`):")
    rep.md()
    rep.md("| Access | Hub | Kind | Tessera | Hand-split | Monolith |")
    rep.md("|---|---|---|---|---|---|")
    for access in ACCESS:
        for hub in HUBS:
            for kind in "AS":
                cols = [fmt_slope(time[(m, hub, access, kind, "1", "cold_open")][0])
                        if (m, hub, access, kind, "1", "cold_open") in time else "n/a" for m in MODES]
                rep.md(f"| {access} | `{hub.upper()}` | {kind} | " + " | ".join(cols) + " |")
    rep.md()
    rep.md(f"**Bytes written, Tessera, plain** (runs `{primary.name}`, `{kinds.name}`, `{ks.name}`; slope [95% CI], "
           "and the sidecars' share of the bytes at 10⁶):")
    rep.md()
    side = {}
    for run_path in (primary, kinds, ks):
        r = Run(run_path, {"bytes_written", "sidecar_bytes_written"})
        for (key, metric), forks in r.cells.items():
            cell = dict(zip(KEY, key))
            if cell["mode"] != "tessera" or cell["access_mode"] != "plain" or cell["session"] != "cold_open":
                continue
            if cell["heap_series"] != "equal" or cell["locality"] != "medium" or cell["implementation"] != "dynamic":
                continue
            n = int(cell["model_size_objects"])
            if n < 500_000 or n > N_MAX:
                continue
            k = (cell["hub_policy"], cell["change_kind"], cell["changes"])
            side.setdefault(k, {})[metric] = statistics.median(statistics.median(v) for v in forks.values())
    rep.md("| Hub | Kind | k | Slope [95% CI] | Sidecar share at 10⁶ |")
    rep.md("|---|---|--:|---|--:|")
    against = {hub: [] for hub in HUBS}
    for hub in HUBS:
        for (kind, k) in grid:
            key = ("tessera", hub, "plain", kind, k, "cold_open")
            if key not in written:
                continue
            s = written[key][0]
            sv = side.get((hub, kind, k), {})
            share = (sv["sidecar_bytes_written"] / sv["bytes_written"]) if sv.get("bytes_written") else None
            rep.md(f"| `{hub.upper()}` | {kind} | {k} | {fmt_slope(s)} | "
                   f"{'n/a' if share is None else f'{share:.0%}'} |")
            if s[1] is not None and s[1] > SLOPE_BOUND:
                against[hub].append(f"bytes written, {kind}, k = {k}: {fmt_slope(s)}")
    rep.md()
    verdicts, build_against = {}, {}
    for hub in HUBS:
        s = time[("tessera", hub, "plain", "A", "1", "cold_open")][0]
        verdicts[hub] = ([f"save time at k = 1, A {fmt_slope(s)}"] if s[1] > SLOPE_BOUND else []) + against[hub]
        rep.md(f"Primary outcome, `{hub.upper()}`: the save-time slope at k = 1, change kind A is {fmt_slope(s)}: "
               f"{'above' if s[1] > SLOPE_BOUND else 'not above'} 0.10 at its lower bound.")
        rep.md()

    # Build sessions: the registry scan. The save visits every registered partition, and in a build session every
    # partition is registered. Nothing in the run times the scan alone, so its cost is bounded by putting all of the
    # save's growth from the smallest N to 10^6 on it: (t(10^6) - t(10^4)) / (P(10^6) - P(10^4)), P the branch
    # partitions (N - 21) / 89, and that bound's share of the save at 10^6.
    rep.md(f"**Build sessions** (`{build.name}`: change kind A, k = 1 and 16, plain; every partition registered, so the "
           "save visits all of them). Nothing times the visit alone, so its cost is bounded by putting all of the save "
           "time's growth from 10⁴ to 10⁶ on it. A build-session slope does not count against H2 only if that cost is "
           "below 10% of the save time at 10⁶.")
    rep.md()
    rep.md("| Hub | k | Tessera save-time slope | Save at 10⁴ | Save at 10⁶ | Growth per registered partition (bound) | Its share at 10⁶ (bound) | Hand-split slope |")
    rep.md("|---|--:|---|--:|--:|--:|--:|---|")
    run = Run(build, {"save_time"})
    for hub in HUBS:
        reasons = []
        for k in ("1", "16"):
            where = dict(experiment="update-save", hub_policy=hub, access_mode="plain", heap_series="equal",
                         locality="medium", implementation="dynamic", change_kind="A", changes=k,
                         session="build_session")
            t = run.forks("save_time", mode="tessera", **where)
            h = run.forks("save_time", mode="hand-split", **where)
            if len(t) < 2:
                continue
            st = slope(by_size(t), rng)
            sh = slope(by_size(h), rng) if len(h) > 1 else (None, None, None)
            lo_n, hi_n = smallest_largest(t)
            t_lo, t_hi = statistics.median(t[lo_n]), statistics.median(t[hi_n])
            per_partition = (t_hi - t_lo) / ((hi_n - 21) / 89 - (lo_n - 21) / 89)
            share = max(per_partition, 0) * (hi_n - 21) / 89 / t_hi
            rep.md(f"| `{hub.upper()}` | {k} | {fmt_slope(st)} | {t_lo / 1e6:.2f} ms | {t_hi / 1e6:.2f} ms | "
                   f"{per_partition:.0f} ns | {share:.0%} | {fmt_slope(sh)} |")
            rep.row("H2", f"build-session save-time slope, A, k={k}", "tessera", hub, "plain", *st)
            rep.row("H2", f"build-session registry-scan bound (ns/partition), A, k={k}", "tessera", hub, "plain",
                    per_partition, None, None, f"share at 10^6 <= {share:.3f}")
            if st[1] is not None and st[1] > SLOPE_BOUND and share >= REGISTRY_SHARE:
                reasons.append(f"build session, k = {k}: slope {fmt_slope(st)}, and the scan's cost cannot be shown "
                               f"below 10% of the save at 10⁶ (bound {share:.0%})")
        build_against[hub] = reasons
    rep.md()
    for hub in HUBS:
        reasons = verdicts[hub] + build_against[hub]
        rep.md(f"**Verdict, H2 (Tessera, plain, `{hub.upper()}`):** "
               f"**{'Counts against H2: ' + '; '.join(reasons) if reasons else 'Consistent with H2'}.**")
        rep.md()
        rep.row("H2", "verdict", "tessera", hub, "plain", None, None, None, "against" if reasons else "consistent")


def h3_section(rep, runs, rng):
    rep.md("## H3: aggregate-sized partitions beat fine ones")
    rep.md()
    run_path = find(runs, "partition-size-sweep")
    run = Run(run_path, {"read_latency_p95", "persist_time"})
    rep.md(f"`partition-size-sweep` (`{run_path.name}`) at N = 10⁶, plain, locality medium, the read phase under the "
           "equal byte budget. The cap of 10⁵ partitions leaves s = 10 as the finest size at 10⁶. **Judged:** Tessera, "
           "each hub policy. Against H3: s = 10 has both the best p95 read latency and the lowest persist time, or the "
           "aggregate size (s ≥ 100: 1,000) is within noise (CIs overlapping) of s = 10 on both metrics.")
    for hub in HUBS:
        rep.md()
        rep.md("| Hub | Mode | s | p95 read latency [95% CI] | Persist time [95% CI] |")
        rep.md("|---|---|--:|---|---|")
        table = {}
        for mode in ("tessera", "hand-split"):
            for metric in ("read_latency_p95", "persist_time"):
                for (key, m), forks in run.cells.items():
                    cell = dict(zip(KEY, key))
                    if (m != metric or cell["mode"] != mode or cell["hub_policy"] != hub
                            or cell["access_mode"] != "plain" or cell["locality"] != "medium"):
                        continue
                    n = int(cell["model_size_objects"])
                    if n < 500_000 or n > N_MAX:
                        continue
                    vals = [statistics.median(v) for v in forks.values()]
                    table.setdefault((mode, int(cell["objects_per_partition"])), {})[metric] = median_ci(vals, rng)
        for (mode, s) in sorted(table, key=lambda t: (MODES.index(t[0]), t[1])):
            v = table[(mode, s)]
            lat, per = v.get("read_latency_p95"), v.get("persist_time")
            rep.md(f"| `{hub.upper()}` | {mode} | {s} | "
                   + (f"{lat[0] / 1e3:.0f} µs [{lat[1] / 1e3:.0f}, {lat[2] / 1e3:.0f}]" if lat else "n/a") + " | "
                   + (f"{per[0] / 1e9:.2f} s [{per[1] / 1e9:.2f}, {per[2] / 1e9:.2f}]" if per else "n/a") + " |")
            for metric, x in (("p95 read latency (ns)", lat), ("persist time (ns)", per)):
                if x:
                    rep.row("H3", f"{metric}, s={s}", mode, hub, "plain", *x)
        sizes = sorted(s for (m, s) in table if m == "tessera")
        t = {s: table[("tessera", s)] for s in sizes}
        finest = sizes[0]
        best_lat = min(sizes, key=lambda s: t[s]["read_latency_p95"][0])
        best_per = min(sizes, key=lambda s: t[s]["persist_time"][0])
        no_optimum = best_lat == finest and best_per == finest
        aggregate = [s for s in sizes if s >= 100]

        def overlaps(a, b):
            return a[1] <= b[2] and b[1] <= a[2]
        within_noise = bool(aggregate) and all(
            overlaps(t[s][m], t[finest][m]) for s in aggregate for m in ("read_latency_p95", "persist_time"))
        against = no_optimum or within_noise
        hub_rows = (f"best p95 at s = {best_lat}, lowest persist time at s = {best_per}; "
                    f"s ≥ 100 {'within' if within_noise else 'not within'} noise of s = {finest} on both")
        rep.md()
        rep.md(f"**Verdict, H3 (Tessera, plain, `{hub.upper()}`):** {hub_rows}. "
               f"**{'Counts against H3' if against else 'Consistent with H3'}.**")
        rep.row("H3", "verdict", "tessera", hub, "plain", None, None, None, "against" if against else "consistent")
    rep.md()


def overhead_section(rep, runs, rng):
    """Workstream 1's rule: where the hand-split beats Tessera by more than 25% on a primary outcome at 10^6."""
    rep.md("## Tessera against the hand-split at 10⁶")
    rep.md()
    rep.md("Workstream 1's rule: not a test of a hypothesis, but where the hand-split beats Tessera by more than 25% on a "
           "primary outcome at N = 10⁶, Tessera's overhead is a headline finding, and the term responsible is to be "
           "named from workstream 4. Plain access; Tessera ÷ hand-split, medians over forks, with a bootstrap 95% CI.")
    rep.md()
    rep.md("| Outcome | Hub | Tessera | Hand-split | Tessera ÷ hand-split [95% CI] | Headline |")
    rep.md("|---|---|--:|--:|---|---|")
    cases = []
    read_mix = {hub: Run(find(runs, "read-mix", "access_mode=plain", f"hub={hub}"), {"heap_retained_delta"})
                for hub in HUBS}
    for hub in HUBS:
        cases.append(("H1 live heap, W = 8, B = 64", hub, read_mix[hub], "heap_retained_delta",
                      dict(experiment="read-mix", working_set="8", eviction_budget="64", hub_policy=hub,
                           access_mode="plain", heap_series="equal", locality="medium", implementation="dynamic"),
                      lambda v: mib(v)))
    save = Run(find(runs, "update-save", "change=A,S", "p.changes=1", "p.session=cold_open"), {"save_time"})
    for hub in HUBS:
        cases.append(("H2 save time, A, k = 1, cold open", hub, save, "save_time",
                      dict(experiment="update-save", hub_policy=hub, access_mode="plain", heap_series="equal",
                           locality="medium", implementation="dynamic", change_kind="A", changes="1",
                           session="cold_open"), lambda v: f"{v / 1e6:.2f} ms"))
    sweep = Run(find(runs, "partition-size-sweep"), {"read_latency_p95", "persist_time"})
    for hub in HUBS:
        for size in ("10", "89", "1000"):
            for metric, label, show in (("read_latency_p95", "H3 p95 read latency", lambda v: f"{v / 1e6:.1f} ms"),
                                        ("persist_time", "H3 persist time", lambda v: f"{v / 1e9:.2f} s")):
                cases.append((f"{label}, s = {size}", hub, sweep, metric,
                              dict(experiment="partition-size-sweep", hub_policy=hub, access_mode="plain",
                                   locality="medium", objects_per_partition=size), show))
    for label, hub, run, metric, where, show in cases:
        t = run.forks(metric, mode="tessera", **where)
        h = run.forks(metric, mode="hand-split", **where)
        nt = [n for n in t if n >= 500_000]
        nh = [n for n in h if n >= 500_000]
        if not nt or not nh:
            continue
        tv, hv = t[max(nt)], h[max(nh)]
        r = ratio_ci(tv, hv, rng)
        headline = r[0] > 1 + OVERHEAD
        rep.md(f"| {label} | `{hub.upper()}` | {show(statistics.median(tv))} | {show(statistics.median(hv))} | "
               f"{r[0]:.2f} [{r[1]:.2f}, {r[2]:.2f}] | {'**yes**' if headline else 'no'} |")
        rep.row("overhead", f"{label} Tessera / hand-split", "tessera", hub, "plain", *r,
                "headline" if headline else "")
    rep.md()


def readme_section(runs, report_link, fitted):
    """The README's results section: medians over forks, plain access, SHARDED, the equal heap."""
    out = []

    def md(line):
        # Prose is wrapped at the docs' 118 columns; tables and blank lines are kept as they are.
        out.append(line if not line or line.startswith("|") else textwrap.fill(line, 118, break_long_words=False,
                                                                                    break_on_hyphens=False))

    def median_at(run, metric, n_pick, **where):
        per_size = run.forks(metric, **where)
        if not per_size:
            return None
        n = n_pick(sorted(per_size))
        return statistics.median(per_size[n])

    first, last = (lambda ns: ns[0]), (lambda ns: ns[-1])
    middle = (lambda ns: ns[len(ns) // 2])
    md("Measured on Tessera 2.0.1 (`c6d3fa2`; 2.1.0 adds only the stores' listing, which none of these paths "
       "calls), on the dedicated workstation of the [experiment plan](docs/research/experiment-plan.md): "
       "the median over forks, plain access, hub policy `SHARDED`, the equal 1 GiB heap. Each mode is a forked JVM; "
       "the hand-split is plain EMF split by hand into the same partitions, the baseline that tells what partitioning "
       f"buys from what Tessera adds. Intervals, both hub policies, EMF Transaction and the verdicts: {report_link}. "
       "This section is written by `tools/research/confirmatory_report.py`; do not edit it by hand.")
    md("")
    mix = Run(find(runs, "read-mix", "access_mode=plain", "hub=sharded"), {"heap_retained_delta"})
    md("**Memory at a fixed working set** (the steady-state read mix over W = 8 hot branches; split modes keep "
       "B = 64 partitions resident). Retained heap:")
    md("")
    md("| objects | monolith | hand-split | Tessera |")
    md("|--:|--:|--:|--:|")
    w = dict(experiment="read-mix", working_set="8", hub_policy="sharded", access_mode="plain", heap_series="equal",
             locality="medium", implementation="dynamic")
    for pick in (first, middle, last):
        vals = [median_at(mix, "heap_retained_delta", pick, mode=m, **w,
                          **({} if m == "monolith" else {"eviction_budget": "64"})) for m in reversed(MODES)]
        n = pick(sorted(mix.forks("heap_retained_delta", mode="tessera", eviction_budget="64", **w)))
        md(f"| {n:,} | " + " | ".join(mib(v) for v in vals) + " |")
    mh = Run(find(runs, "read-mix", "hub=sharded", "w=8", min_heap=True), {"min_heap"})
    mono = mh.forks("min_heap", experiment="read-mix", mode="monolith", working_set="8", hub_policy="sharded",
                    access_mode="plain", locality="medium", implementation="dynamic")
    nmax = max(mono)
    md("")
    md(f"The heap a workload needs to run at all (minimum heap, by bisection) is at most 32 MiB, the search's floor, "
       f"for Tessera and the hand-split at every size; the monolith needs {statistics.median(mono[nmax]) / 2**20:.0f} "
       f"MiB at {nmax:,} objects. The retained heap still grows with N in both split modes, by about "
       f"{fitted[('plain', 'hand-split')][3]:,.0f} B (hand-split) and {fitted[('plain', 'tessera')][3]:,.0f} B (Tessera) "
       "per partition (the heap breakdown's fit): the cost of having P partitions at all, not of the objects in "
       "them.")
    md("")
    save = Run(find(runs, "update-save", "change=A,S", "p.changes=1", "p.session=cold_open"),
               {"save_time", "bytes_written"})
    md("**Saving one changed object** (an attribute edit in one branch, then save; a session that opened the model "
       "cold):")
    md("")
    md("| objects | monolith | hand-split | Tessera | Tessera, bytes written |")
    md("|--:|--:|--:|--:|--:|")
    w = dict(experiment="update-save", hub_policy="sharded", access_mode="plain", heap_series="equal",
             locality="medium", implementation="dynamic", change_kind="A", changes="1", session="cold_open")
    for pick in (first, middle, last):
        vals = [median_at(save, "save_time", pick, mode=m, **w) for m in reversed(MODES)]
        b = median_at(save, "bytes_written", pick, mode="tessera", **w)
        n = pick(sorted(save.forks("save_time", mode="tessera", **w)))
        md(f"| {n:,} | " + " | ".join(f"{v / 1e6:,.2f} ms" for v in vals) + f" | {b / 1024:.1f} KiB |")
    md("")
    sweep = Run(find(runs, "partition-size-sweep"), {"read_latency_p95", "persist_time"})
    md("**Partition size** at 10⁶ objects (s objects a partition; reads under an equal 512 KiB budget):")
    md("")
    md("| s | hand-split p95 read | Tessera p95 read | hand-split persist | Tessera persist |")
    md("|--:|--:|--:|--:|--:|")
    for size in ("10", "89", "1000"):
        w = dict(experiment="partition-size-sweep", hub_policy="sharded", access_mode="plain", locality="medium",
                 objects_per_partition=size)
        lat = [median_at(sweep, "read_latency_p95", last, mode=m, **w) for m in ("hand-split", "tessera")]
        per = [median_at(sweep, "persist_time", last, mode=m, **w) for m in ("hand-split", "tessera")]
        md(f"| {int(size):,} | {lat[0] / 1e6:.1f} ms | {lat[1] / 1e6:.1f} ms | {per[0] / 1e9:.1f} s | "
           f"{per[1] / 1e9:.1f} s |")
    md("")
    cold = Run(find(runs, "cold-start"), {"open_first_access_time", "heap_retained_delta"})
    md("**Cold start to first access** (open a saved model, touch one object):")
    md("")
    md("| objects | monolith | hand-split | Tessera | Tessera, retained heap |")
    md("|--:|--:|--:|--:|--:|")
    w = dict(experiment="cold-start", hub_policy="sharded", access_mode="plain", heap_series="equal",
             locality="medium", implementation="dynamic")
    for pick in (first, middle, last):
        vals = [median_at(cold, "open_first_access_time", pick, mode=m, **w) for m in reversed(MODES)]
        h = median_at(cold, "heap_retained_delta", pick, mode="tessera", **w)
        n = pick(sorted(cold.forks("open_first_access_time", mode="tessera", **w)))
        md(f"| {n:,} | " + " | ".join("n/a" if v is None else f"{v / 1e6:,.0f} ms" for v in vals)
           + f" | {mib(h)} |")
    md("")
    budget = Run(find(runs, "eviction-budget"), {"read_time"})
    md("**Eviction budget** (10⁵ objects, 2,000 reads over every branch, uniform; B partitions kept resident):")
    md("")
    md("| B | hand-split | Tessera |")
    md("|--:|--:|--:|")
    budgets = sorted({dict(zip(KEY, k))["eviction_budget"] for (k, m) in budget.cells if m == "read_time"} - {""},
                     key=int)
    for b in budgets:
        w = dict(experiment="eviction-budget", hub_policy="sharded", access_mode="plain", heap_series="equal",
                 access_distribution="uniform", eviction_budget=b)
        vals = [median_at(budget, "read_time", last, mode=m, **w) for m in ("hand-split", "tessera")]
        if None in vals:
            continue
        label = f"{int(b):,} (all)" if b == budgets[-1] else f"{int(b):,}"
        md(f"| {label} | {vals[0] / 1e6:,.0f} ms | {vals[1] / 1e6:,.0f} ms |")
    md("")
    return "\n".join(out)


def write_readme(readme, section):
    text = readme.read_text()
    start, end = "<!-- confirmatory:start -->", "<!-- confirmatory:end -->"
    if text.count(start) != 1 or text.count(end) != 1:
        raise SystemExit(f"{readme}: expected one {start} and one {end}")
    head, rest = text.split(start)
    _, tail = rest.split(end)
    readme.write_text(head + start + "\n" + section + end + tail)


def main(argv):
    out = Path(argv[argv.index("--out") + 1])
    runs = [Path(a) for a in argv[1:] if Path(a).is_dir() and (Path(a) / "environment.json").exists()]
    commits = {json.loads((r / "environment.json").read_text())["git"]["commit"][:7] for r in runs}
    rng = random.Random(SEED)
    rep = Report()
    rep.md("# Confirmatory runs: the hypotheses judged")
    rep.md()
    rep.md(f"Generated by `tools/research/confirmatory_report.py` from {len(runs)} run directories, all of commit "
           f"`{', '.join(sorted(commits))}`. Do not edit by hand: change the script and run it again.")
    rep.md()
    out.mkdir(parents=True, exist_ok=True)
    monolith_per_object = h1_section(rep, runs, rng)
    fitted = h1b_section(rep, runs, out, monolith_per_object)
    h2_section(rep, runs, rng)
    h3_section(rep, runs, rng)
    overhead_section(rep, runs, rng)
    (out / "confirmatory.md").write_text("\n".join(rep.lines).rstrip() + "\n")
    section = readme_section(runs, f"[the confirmatory report]({out.as_posix()}/confirmatory.md)", fitted)
    if "--readme" in argv:
        write_readme(Path(argv[argv.index("--readme") + 1]), section)
    with open(out / "confirmatory.csv", "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["section", "outcome", "mode", "hub_policy", "access_mode", "estimate", "lo95", "hi95", "note"])
        w.writerows(rep.rows)
    print(f"wrote {out / 'confirmatory.md'} and {out / 'confirmatory.csv'}")


if __name__ == "__main__":
    main(sys.argv)
