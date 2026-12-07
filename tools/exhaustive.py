#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Run the exhaustive short sequences (ExhaustiveSequencesTest) in short, resumable shards.

A deep run takes from half an hour to many hours. This splits each cell into shards (its sequences by
first operation, -Dexhaustive.shard=k/n), runs them several at once, and records each finished shard on
disk. Run the same command again after an interruption and it skips the shards already done: a restart
costs at most the shards that were running.

    python3 tools/exhaustive.py run --tier 2            # before a pull request (CONTRIBUTING.md)
    python3 tools/exhaustive.py run --tier 3 --jobs 8   # every cell
    python3 tools/exhaustive.py run --tier 3 --depth 4 --only "B = 4"
    python3 tools/exhaustive.py report .exhaustive      # what the runs found so far

What runs is a snapshot of the working tree, uncommitted changes included, checked out into one git
worktree per job under the state directory (default .exhaustive/), so that no two Maven builds share a
target/ and editing the tree while a run goes on changes nothing in it. A run is identified by that
snapshot and its settings: change the code or the settings and it is a new run; change neither and it
resumes.

Each shard's result is a small JSON file under .exhaustive/runs/<run>/done/. A diverged sequence is
written as a regression case under .exhaustive/runs/<run>/failures/, and a shard's Maven log is kept
under .exhaustive/runs/<run>/logs/ when it diverged or failed. The exit code is 0 when every shard ran
and none diverged, 1 when any diverged, 2 when any shard is still to run or could not run.

The GitHub workflow .github/workflows/exhaustive.yml runs the same command, a slice of the shards on
each runner (--slice), and then the report over all of them.

Standard library only; needs git and Maven (mvn) on the path.
"""

import argparse
import concurrent.futures
import hashlib
import json
import os
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import threading
import time
from pathlib import Path

SEED_AND_SIZE = "seed 1, 66 objects"
TEST = "ExhaustiveSequencesTest#everyShortSequenceKeepsTheLogicalModel"
LINE = re.compile(r"^exhaustive: (?P<cell>.*?)(?:, shard (?P<shard>\d+/\d+))?: depth (?P<depth>\d+), "
                  r"(?P<alphabet>\d+) operations at the first step, (?P<sequences>\d+) sequences, "
                  r"(?P<fault_runs>\d+) with a failed write.*?, (?P<diverged>\d+) diverged, (?P<ms>\d+) ms")


def cell(hub, budget, storage=False, transaction=False, emf_bookkeeping=False, sidecars=None):
    """A cell as a regression case's cell: line names it. sidecars: None (.properties) or "XMI"."""
    return (f"{SEED_AND_SIZE}, {hub}, B = {budget}" + (", S3" if storage else "")
            + (", EMF_TRANSACTION" if transaction else "") + (", EMF_BOOKKEEPING" if emf_bookkeeping else "")
            + (f", {sidecars}_SIDECARS" if sidecars else ""))


# Tier 2's cells keep their sidecars in XMI, the format Tessera writes from 2.0 (ADR 0017).
TIER_2 = [cell("SHARDED", 4, sidecars="XMI"), cell("SHARDED", 4, storage=True, transaction=True, sidecars="XMI")]
TIERS = {
    # Before a pull request that changes the save, eviction, undo, transactions or failure handling.
    "2": TIER_2,
    # The same, when the change touches the bookkeeping.
    "2-bookkeeping": TIER_2 + [cell("SHARDED", 4, storage=True, transaction=True, emf_bookkeeping=True,
                                    sidecars="XMI")],
    # The same, when the change touches the sidecars' stored formats: tier 2's two cells, and each again with
    # .properties sidecars, the format a store written by Tessera 1.x is read in.
    "2-sidecars": TIER_2 + [cell("SHARDED", 4), cell("SHARDED", 4, storage=True, transaction=True)],
    # Every cell: hub policy x budget x storage x access strategy x bookkeeping, with XMI sidecars, as tier 2.
    "3": [cell(hub, budget, storage, transaction, bookkeeping, sidecars="XMI")
          for transaction in (False, True) for bookkeeping in (False, True) for storage in (False, True)
          for hub in ("ROOT", "SHARDED") for budget in (4, 64)],
}


def default_shards(depth):
    """Shards a cell is split into: each about five minutes on one core at depth 3, more at depth 4."""
    return 1 if depth <= 2 else 6 if depth == 3 else 24


def slug(text):
    return re.sub(r"[^A-Za-z0-9]+", "-", text).strip("-")


def git(repo, *args, env=None):
    result = subprocess.run(["git", "-C", str(repo), *args], capture_output=True, text=True, env=env)
    if result.returncode != 0:
        raise SystemExit(f"git {' '.join(args)} failed: {result.stderr.strip()}")
    return result.stdout.strip()


def snapshot(repo):
    """The working tree as a commit, uncommitted and untracked (not ignored) files included, without touching
    the index: (commit, tree, dirty). A clean tree's snapshot is HEAD itself."""
    head = git(repo, "rev-parse", "HEAD")
    head_tree = git(repo, "rev-parse", "HEAD^{tree}")
    with tempfile.TemporaryDirectory() as scratch:
        env = dict(os.environ, GIT_INDEX_FILE=str(Path(scratch) / "index"))
        git(repo, "read-tree", "HEAD", env=env)
        git(repo, "add", "-A", env=env)
        tree = git(repo, "write-tree", env=env)
    if tree == head_tree:
        return head, tree, False
    env = dict(os.environ, GIT_AUTHOR_NAME="exhaustive.py", GIT_AUTHOR_EMAIL="exhaustive@localhost",
               GIT_COMMITTER_NAME="exhaustive.py", GIT_COMMITTER_EMAIL="exhaustive@localhost")
    commit = git(repo, "commit-tree", tree, "-p", head, "-m", "exhaustive.py: the working tree", env=env)
    return commit, tree, True


class Slots:
    """One worktree per job, reused from run to run and moved to the snapshot under test."""

    def __init__(self, repo, state, commit, count):
        self.free = []
        self.lock = threading.Lock()
        trees = state / "trees"
        trees.mkdir(parents=True, exist_ok=True)
        git(repo, "worktree", "prune")
        for i in range(count):
            path = trees / str(i)
            marker = trees / f"{i}.commit"
            if not (path / ".git").exists():
                if path.exists():
                    shutil.rmtree(path)
                git(repo, "worktree", "add", "--detach", "--force", str(path), commit)
            elif not marker.exists() or marker.read_text().strip() != commit:
                git(path, "checkout", "--detach", "--force", commit)
                git(path, "clean", "-fdq")
                shutil.rmtree(path / "target", ignore_errors=True)  # no class from other code lingers
            marker.write_text(commit + "\n")
            self.free.append(path)

    def take(self):
        with self.lock:
            return self.free.pop()

    def give(self, path):
        with self.lock:
            self.free.append(path)


class Runner:
    def __init__(self, maven, offline, maven_args):
        self.maven = maven
        self.offline = offline
        self.maven_args = maven_args
        self.processes = set()
        self.lock = threading.Lock()
        self.stopping = False

    def command(self, settings, cell_name, shard, shards, failures):
        return [self.maven, "-B", "-ntp", "-q", *(["-o"] if self.offline else []), "-Pemf-transaction", "test",
                "-Djacoco.skip=true", f"-Dtest={TEST}", "-Dsurefire.failIfNoSpecifiedTests=false",
                f"-Dexhaustive.depth={settings['depth']}", f"-Dexhaustive.faultDepth={settings['fault_depth']}",
                f"-Dexhaustive.readFaultDepth={settings['read_fault_depth']}",
                f"-Dexhaustive.shard={shard}/{shards}", f"-Dexhaustive.cells={cell_name}",
                f"-Dequivalence.failures={failures}", *self.maven_args]

    def run(self, command, cwd, log):
        with open(log, "w", encoding="utf-8", errors="replace") as out:
            kwargs = {"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP} if os.name == "nt" \
                else {"start_new_session": True}
            process = subprocess.Popen(command, cwd=cwd, stdout=out, stderr=subprocess.STDOUT,
                                       stdin=subprocess.DEVNULL, **kwargs)
            with self.lock:
                if self.stopping:
                    kill(process)
                self.processes.add(process)
            try:
                return process.wait()
            finally:
                with self.lock:
                    self.processes.discard(process)

    def stop(self):
        with self.lock:
            self.stopping = True
            for process in list(self.processes):
                kill(process)


def kill(process):
    """End a Maven process and the test JVM it forked."""
    if process.poll() is not None:
        return
    if os.name == "nt":
        subprocess.run(["taskkill", "/T", "/F", "/PID", str(process.pid)], capture_output=True)
    else:
        try:
            os.killpg(process.pid, signal.SIGTERM)
        except ProcessLookupError:
            pass


def parse(log):
    """The shard's result line, as numbers, or None if the log has none."""
    try:
        text = Path(log).read_text(encoding="utf-8", errors="replace")
    except OSError:
        return None
    for line in text.splitlines():
        match = LINE.match(line.strip())
        if match:
            return {key: int(match.group(key)) for key in ("alphabet", "sequences", "fault_runs", "diverged", "ms")}
    return None


def task_name(cell_name, shard, shards):
    return f"{slug(cell_name)}.{shard}of{shards}"


def plan(args):
    depth = args.depth
    settings = {
        "depth": depth,
        "fault_depth": args.fault_depth if args.fault_depth is not None else depth,
        "read_fault_depth": args.read_fault_depth if args.read_fault_depth is not None else min(depth, 2),
        "shards": args.shards or default_shards(depth),
    }
    cells = [c.strip() for c in args.cells.split(";") if c.strip()] if args.cells else list(TIERS[args.tier])
    for wanted in args.only or []:
        cells = [c for c in cells if wanted in c]
    if not cells:
        raise SystemExit("no cell to run: check --tier, --cells and --only")
    settings["cells"] = cells
    shards = settings["shards"]
    if args.slice:
        index, count = (int(part) for part in args.slice.split("/"))
        if not 0 <= index < count:
            raise SystemExit(f"--slice {args.slice}: want i/n with 0 <= i < n")
        # A slice takes every n-th shard counted cell by cell: each holds as many shards as any other, give or
        # take one, and a cell's shards go to different slices. (Counted shard by shard instead, a number of
        # cells divisible by n would give each slice whole cells: some all heavy, some all light.)
        chosen = {(c, k) for position, (c, k) in enumerate((c, k) for c in cells for k in range(shards))
                  if position % count == index}
    else:
        chosen = None
    # Shard-major order, so that the first jobs to start spread over the cells.
    tasks = [(c, k) for k in range(shards) for c in cells if chosen is None or (c, k) in chosen]
    return settings, tasks


def run_command(args):
    repo = Path(git(Path.cwd(), "rev-parse", "--show-toplevel"))
    state = Path(args.state_dir).resolve() if args.state_dir else repo / ".exhaustive"
    settings, tasks = plan(args)
    commit, tree, dirty = snapshot(repo)
    key_source = json.dumps({"tree": tree, **settings}, sort_keys=True)
    key = f"{tree[:10]}-{hashlib.sha256(key_source.encode()).hexdigest()[:8]}"
    run_dir = state / "runs" / key
    for sub in ("done", "logs", "failures"):
        (run_dir / sub).mkdir(parents=True, exist_ok=True)
    meta = {"key": key, "commit": git(repo, "rev-parse", "HEAD"), "snapshot": commit, "tree": tree,
            "dirty": dirty, **settings}
    (run_dir / "run.json").write_text(json.dumps(meta, indent=2) + "\n")

    shards = settings["shards"]
    todo = [(c, k) for c, k in tasks if not (run_dir / "done" / f"{task_name(c, k, shards)}.json").exists()]
    print(f"run {key}: {len(settings['cells'])} cells x {shards} shards, depth {settings['depth']}"
          f" (writes failed to {settings['fault_depth']}, reads to {settings['read_fault_depth']})"
          f"{', with uncommitted changes' if dirty else ''}")
    print(f"{len(tasks) - len(todo)} of {len(tasks)} shards already done; {len(todo)} to run")
    if args.list:
        for c, k in todo:
            print(f"  {c}, shard {k}/{shards}")
        return 0
    if todo:
        maven = shutil.which("mvn") or shutil.which("mvn.cmd")
        if not maven:
            raise SystemExit("mvn is not on the path")
        jobs = max(1, min(args.jobs, len(todo)))
        slots = Slots(repo, state, commit, jobs)
        runner = Runner(maven, args.offline, args.maven_arg or [])
        progress = {"done": 0}
        progress_lock = threading.Lock()

        def one(task):
            cell_name, k = task
            name = task_name(cell_name, k, shards)
            failures = run_dir / "failures" / name
            log = run_dir / "logs" / f"{name}.log"
            slot = slots.take()
            started = time.time()
            try:
                code = runner.run(runner.command(settings, cell_name, k, shards, failures), slot, log)
            finally:
                slots.give(slot)
            result = parse(log)
            if runner.stopping:
                return
            with progress_lock:
                progress["done"] += 1
                n = progress["done"]
            if result is None:
                print(f"[{n}/{len(todo)}] {cell_name}, shard {k}/{shards}: did not run (exit {code}); log {log}",
                      flush=True)
                return
            result.update(cell=cell_name, shard=k, shards=shards, exit=code, seconds=round(time.time() - started))
            (run_dir / "done" / f"{name}.json").write_text(json.dumps(result, indent=2) + "\n")
            if result["diverged"] == 0:
                log.unlink(missing_ok=True)
            print(f"[{n}/{len(todo)}] {cell_name}, shard {k}/{shards}: {result['sequences']} sequences, "
                  f"{result['fault_runs']} with a failure, {result['diverged']} diverged"
                  f" ({result['seconds']} s)", flush=True)

        pool = concurrent.futures.ThreadPoolExecutor(max_workers=jobs)
        try:
            futures = [pool.submit(one, task) for task in todo]
            for future in concurrent.futures.as_completed(futures):
                future.result()
        except KeyboardInterrupt:
            print("stopping: the shards done so far are kept; run the same command to resume", flush=True)
            runner.stop()
            pool.shutdown(wait=True, cancel_futures=True)
            return 2
        pool.shutdown(wait=True)
    return report([run_dir], only_tasks={task_name(c, k, shards) for c, k in tasks})


def load_runs(paths):
    """Every run under the given directories, by key: its settings and its shards' results."""
    runs = {}
    for path in paths:
        for meta_file in sorted(Path(path).rglob("run.json")):
            meta = json.loads(meta_file.read_text())
            run = runs.setdefault(meta["key"], {"meta": meta, "done": {}, "dirs": []})
            run["dirs"].append(meta_file.parent)
            for done in (meta_file.parent / "done").glob("*.json"):
                run["done"][done.stem] = json.loads(done.read_text())
    return runs


def report(paths, only_tasks=None):
    """A table of each run's cells, printed, and appended to the GitHub job summary when there is one."""
    runs = load_runs(paths)
    if not runs:
        print("no run found")
        return 2
    any_diverged = False
    any_missing = False
    lines = []
    for key, run in runs.items():
        meta = run["meta"]
        shards = meta["shards"]
        lines += [f"### Exhaustive sequences, run `{key}`", "",
                  f"Commit `{meta['commit'][:12]}`{' with uncommitted changes' if meta['dirty'] else ''}; depth "
                  f"{meta['depth']}, every write failed to depth {meta['fault_depth']} and every read to depth "
                  f"{meta['read_fault_depth']}; {shards} shards a cell.", "",
                  "| Cell | Shards done | Sequences | Replays with a failure | Diverged |", "|---|--:|--:|--:|--:|"]
        totals = [0, 0, 0]
        for cell_name in meta["cells"]:
            names = [task_name(cell_name, k, shards) for k in range(shards)]
            if only_tasks is not None:
                names = [n for n in names if n in only_tasks]
                if not names:
                    continue
            done = [run["done"][n] for n in names if n in run["done"]]
            sequences = sum(d["sequences"] for d in done)
            faults = sum(d["fault_runs"] for d in done)
            diverged = sum(d["diverged"] for d in done)
            totals = [totals[0] + sequences, totals[1] + faults, totals[2] + diverged]
            any_diverged = any_diverged or diverged > 0
            any_missing = any_missing or len(done) < len(names)
            lines.append(f"| {cell_name} | {len(done)} of {len(names)} | {sequences:,} | {faults:,} | "
                         f"{'**' + str(diverged) + '**' if diverged else 0} |")
        lines.append(f"| **All** | | {totals[0]:,} | {totals[1]:,} | {totals[2]} |")
        cases = sorted({p for d in run["dirs"] for p in (d / "failures").rglob("*.seq")})
        if cases:
            lines += ["", f"{len(cases)} regression cases of diverged sequences:", ""]
            lines += [f"- `{case}`" for case in cases[:20]]
        lines.append("")
    worst = 1 if any_diverged else 2 if any_missing else 0
    verdict = {0: "Every shard ran, and nothing diverged.",
               1: "**Sequences diverged**: each is a regression case to add, and a finding.",
               2: "Some shards have not run yet: run the same command again to finish them."}[worst]
    lines.append(verdict)
    text = "\n".join(lines) + "\n"
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as out:
            out.write(text)
    return worst


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0],
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    run = commands.add_parser("run", help="run shards, skipping those already done")
    run.add_argument("--tier", choices=sorted(TIERS), default="2",
                     help="the cells: 2, 2-bookkeeping, 2-sidecars or 3 (CONTRIBUTING.md); default 2")
    run.add_argument("--cells", help="these cells instead, as regression cases name them, separated by ;")
    run.add_argument("--only", action="append", help="only the cells containing this text (repeatable)")
    run.add_argument("--depth", type=int, default=3, help="the longest sequence (default 3)")
    run.add_argument("--fault-depth", type=int, help="the longest whose every write is failed (default: depth)")
    run.add_argument("--read-fault-depth", type=int, help="the longest whose every read is failed (default: 2)")
    run.add_argument("--shards", type=int, help="shards a cell (default 6 at depth 3, 24 at depth 4)")
    run.add_argument("--jobs", type=int, default=os.cpu_count() or 1,
                     help="shards at once, each in a worktree of its own (default: the cores)")
    run.add_argument("--slice", help="i/n: only every n-th shard from the i-th, for one of n machines")
    run.add_argument("--state-dir", help="where runs and worktrees are kept (default .exhaustive/)")
    run.add_argument("--offline", action="store_true", help="run Maven offline (-o)")
    run.add_argument("--maven-arg", action="append", help="one more argument for Maven (repeatable)")
    run.add_argument("--list", action="store_true", help="list the shards still to run, and run nothing")
    rep = commands.add_parser("report", help="summarize runs: their cells, and what diverged")
    rep.add_argument("dirs", nargs="+", help="state or run directories, searched for runs")
    args = parser.parse_args(argv)
    if args.command == "run":
        return run_command(args)
    return report(args.dirs)


if __name__ == "__main__":
    sys.exit(main())
