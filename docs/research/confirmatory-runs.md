<!-- SPDX-License-Identifier: EPL-2.0 -->

# Confirmatory runs: the runbook

How to run the [experiment plan](experiment-plan.md)'s confirmatory measurements of Tessera 2.0 on the
workstation, step by step, with [`tools/research/confirmatory.sh`](../../tools/research/confirmatory.sh). The
script runs the steps in priority order, one at a time, skips what is done, and keeps a record of which run
directory each step wrote.

## What it measures, and on what

- **Tessera as 2.0 ships.** Every Tessera cell runs with the EMF bookkeeping and XMI sidecars
  (`--bookkeeping emf --sidecars xmi`): its rows carry the variant `emf_bookkeeping+xmi_sidecars`. Without
  those options the runner would measure the map bookkeeping and `.properties` sidecars, its defaults for
  continuity with earlier runs. The monolith and the hand-split have no bookkeeping or sidecars, and the JMH
  microbenchmarks run on Tessera's own defaults, which are 2.0's.
- **The code.** The `v2.1.0` tag (`b1ea4c5`): the released 2.1.0, with the fourth pilot's experiment changes
  (`read-mix` at 10 forks). The run directories carry its commit. Its `src/main` differs from 2.0.0's by the
  equivalence gate's fixes (findings 58 to 64 in the plan), on paths the timed workloads barely touch: failed
  reads and saves, the undo history, and the build of the location index's map. From 2.0.1's it differs only by
  the stores' listing (`PartitionStore.list`, `DefaultPartitionManager.storedPartitions()`): new methods that no
  workload calls, with no existing path changed. The fourth pilot's verdict and fork counts carry over. `check`
  warns if the checkout's `src/main` is not 2.1.0's.
- **The host.** The workstation of the second, third and fourth pilots: Fedora, a 4-core i5-4670K, 23 GiB,
  JDK 21. The fourth pilot passed the variance gate there and set the fork counts the runs use: cold timings
  20, warm timings 10, memory 5 to 10.

## Before you start

1. **The plan's open questions are settled** (2026-12-08) but one: Q4, the hand-split's external review, for
   which no reviewer is named yet. The runs start without it, on the plan's written commitment to re-run every
   hand-split cell that a change from the review can affect. The plan is the pre-registration: decisions made
   after confirmatory data exist are deviations. Heap dumps are not archived (Q6): the heap
   breakdown deletes each once it is classified, so step 11 needs disk only while it runs.
2. **The equivalence gate has passed.** No result is published from a commit whose full-profile equivalence run
   has an unexplained divergence ([guardrail 6](experiment-plan.md#guardrails)). Its run on 2.1.0's
   `src/main` left no divergence (the seventeenth round in the plan's
   [findings](experiment-plan.md#findings)). Run it again only if the code under test changes.
3. **The machine.**
    - Idle: no IDE, browser, Gradle or Maven daemons, backups, indexers or updates. Log out of the desktop
      session if you can, and run over SSH.
    - Awake: the script holds `systemd-inhibit` against sleep and idle while it runs. Check that
      unattended-upgrade and dnf-automatic are off for the duration.
    - Optional, recorded by `check`: the CPU frequency governor `performance`
      (`sudo cpupower frequency-set -g performance`). The pilots ran with the default; keep whichever the pilot
      had, so the gate's verdict carries over.
    - Disk: at least 60 GB free on the repository's filesystem. Prepared models, per-fork copies and the heap
      breakdown's dumps (up to the 12 GiB heap at 3·10⁶ objects) live under `target/`.
4. **A clean checkout.** The full profile refuses a dirty working tree. Results under
   `docs/research/results/` and anything under `target/` do not count as dirty, so the runs do not dirty it.

```bash
git fetch origin
git fetch origin tag v2.1.0
git switch --detach v2.1.0          # the released 2.1.0
git status                          # nothing to commit, working tree clean
git show origin/main:tools/research/confirmatory.sh > ~/confirmatory.sh && chmod +x ~/confirmatory.sh
mvn -q -Pexperiments,emf-transaction,jmh -DskipTests test-compile   # fetch and compile everything once
```

**The script comes from `main`, the code from the tag.** The `v2.1.0` tag's own copy of
`tools/research/confirmatory.sh` predates the switch to 2.1.0: it would warn that Tessera's code is not 2.0.1's,
and `pack` would label the results 2.0.1. The copy from `main` differs from it only in naming 2.1.0. It works
on the checkout it is run from, so the commands below run `~/confirmatory.sh` from the repository, and the tree
stays the tag's, clean. Keep it outside the repository: a file at the top of the checkout makes the tree dirty.

## All the commands, in order

The steps below explain each command; this is the same sequence to copy and paste, from a terminal on the
workstation (over SSH if you can). `REPO` is where the clone is; change it if yours is elsewhere. A clone made
before the repository was renamed to Tessera is in a folder named `EMF-Model-Partitioning`: use that path, or rename
the folder.

**1. Check out the release and compile it (once).**

```bash
REPO=~/tessera-whitepaper-tests/Tessera
cd "$REPO"
git fetch origin
git fetch origin tag v2.1.0
git switch --detach v2.1.0          # if this refuses, see Troubleshooting
git status                          # HEAD detached at v2.1.0; nothing to commit, working tree clean
git show origin/main:tools/research/confirmatory.sh > ~/confirmatory.sh && chmod +x ~/confirmatory.sh
mvn -q -Pexperiments,emf-transaction,jmh -DskipTests test-compile
```

**2. Quiet the machine for the duration** (Fedora). Close the IDE, the browser and anything else first.

```bash
sudo systemctl stop dnf-makecache.timer packagekit.service
systemctl is-active dnf-automatic.timer dnf-automatic-install.timer 2>/dev/null   # want: inactive, or not found
pgrep -fa java                      # want: nothing; stop leftover Maven or Gradle daemons and IDEs
```

**3. Rehearse, then preflight** (about ten minutes).

```bash
~/confirmatory.sh rehearse   # must end with "Rehearsal passed"
~/confirmatory.sh check      # no FAIL lines; "ok    Tessera's code is v2.1.0's"
```

**4. Start the runs** in `tmux`, so that logging out or closing the terminal does not stop them.

```bash
sudo dnf install -y tmux            # once, if it is not installed
tmux new -s confirmatory
```

Inside the `tmux` session:

```bash
cd ~/tessera-whitepaper-tests/Tessera
mkdir -p target/confirmatory
~/confirmatory.sh run 2>&1 | tee -a target/confirmatory/run.out
```

Detach with `Ctrl-b` then `d`; reattach later with `tmux attach -t confirmatory`.

Or, without `tmux`:

```bash
cd ~/tessera-whitepaper-tests/Tessera
mkdir -p target/confirmatory
setsid nohup ~/confirmatory.sh run > target/confirmatory/run.out 2>&1 < /dev/null &
echo "started, PID $!"
```

**5. Follow progress**, from any shell.

```bash
cd ~/tessera-whitepaper-tests/Tessera
~/confirmatory.sh list       # which steps are done
~/confirmatory.sh status     # each step: exit status, failed forks, run directory, times
tail -f target/confirmatory/run.out       # the whole run
ls -t target/confirmatory/logs/ | head -1 # the step running now
tail -f target/confirmatory/logs/STEP.log # that step's console (put its name for STEP)
```

**6. When it has finished** (four to seven days).

```bash
~/confirmatory.sh status
~/confirmatory.sh pack       # a tarball, and the git commands to push the run directories
sudo systemctl start dnf-makecache.timer packagekit.service
```

## Step 1: rehearse (minutes)

```bash
~/confirmatory.sh rehearse
```

Every step in the smoke profile: tiny models, one fork, results under `target/`, nothing kept. It proves that
the toolchain, the class path and every filter work on this machine before days of runs depend on them. Two
steps select only full-profile cells and say they have no smoke cells: `13-update-save-k` (k = 4 to 64) and
`19-implementation-sweep` (10⁶ objects). It takes about ten minutes, and must end with "Rehearsal passed", every
Tessera row carrying the variant `emf_bookkeeping+xmi_sidecars`.

## Step 2: preflight

```bash
~/confirmatory.sh check
```

`FAIL` lines stop a run (a dirty tree, a checkout without `read-mix`'s 10 forks). `WARN` lines are for you to
judge: Tessera's code not the `v2.1.0` tag's, another Java process, a load average above 0.5, under 60 GB free, a
JDK other than 21.

## Step 3: run

```bash
~/confirmatory.sh run            # every step not yet done, in order
~/confirmatory.sh run 1 2 3 4    # or some, by number or name
~/confirmatory.sh list           # which are done
```

Run it in `tmux` or with `nohup`, so that closing the terminal does not stop it: the commands are in
[All the commands, in order](#all-the-commands-in-order), item 4. Each step's console output is in
`target/confirmatory/logs/STEP.log`; `tail -f` it to follow a step.

| # | Step | What it gives | Configurations | Forks |
|--:|---|---|--:|--:|
| 1 | `01-read-mix-plain-root` | H1 primary, the read mix: plain access, `ROOT` | 76 | 760 |
| 2 | `02-read-mix-plain-sharded` | H1 primary: plain, `SHARDED`, the headline | 76 | 760 |
| 3 | `03-read-mix-tx-root` | H1 primary: EMF Transaction, `ROOT` | 76 | 760 |
| 4 | `04-read-mix-tx-sharded` | H1 primary: EMF Transaction, `SHARDED` | 76 | 760 |
| 5 | `05-update-save-primary` | H2 primary: change kinds A and S, k = 1, cold open | 160 | 1,600 |
| 6 | `06-partition-size-sweep` | H3 primary: persist and read against partition size | 228 | 2,280 |
| 7 | `07-min-heap-read-mix` | The minimum heap beside H1's primary outcome | 30 | about 450 |
| 8 | `08-cold-start` | Cold open and first access, to 3·10⁶ objects | 88 | 1,640 |
| 9 | `09-cold-random-read` | Cold random reads, uniform and Zipf, three localities | 208 | 3,920 |
| 10 | `10-eviction-budget` | The budget curve, B = 1 to every partition | 128 | 1,280 |
| 11 | `11-heap-breakdown` | The heap by term, and H1b's fit | 96 | 288 |
| 12 | `12-update-save-kinds` | H2 exploratory: change kinds X and O | 160 | 800 |
| 13 | `13-update-save-k` | H2 exploratory: k = 4, 16 and 64 | 120 | 600 |
| 14 | `14-update-save-build` | H2 exploratory: the build session | 80 | 400 |
| 15 | `15-fan-out` | H1 exploratory: fan-out traversal | 80 | 400 |
| 16 | `16-full-traversal` | H1 exploratory: full traversal | 80 | 400 |
| 17 | `17-implementation-read-mix` | Dynamic against generated objects, H1's cells (plain) | 40 | 200 |
| 18 | `18-implementation-update-save` | The same, H2's cells | 80 | 800 |
| 19 | `19-implementation-sweep` | The same, H3's cells at 10⁶ | 48 | 480 |
| 20 | `20-jmh` | Microbenchmarks: build-session update, reference hop | | |

About 18,600 forks and the microbenchmarks. The fourth pilot averaged 16 s a fork, at two sizes; the full grid
adds 3·10⁶ objects and heavier experiments, so expect **four to seven days** of machine time in all. Steps 1 to 7
carry the primary outcomes: if time runs short, they come first.

**Why the read mix is four steps.** At 10 forks of 25 iterations, its 304 cells write about 200 MB of
`measurements.csv`, twice GitHub's limit for one file; split by access mode and hub policy, each run's file is
about 55 MB. The script warns if any file of a run passes 95 MB.

**A step with failed forks** finishes with exit status 1 and its failures in its run's `failures.csv`; the
script records it and goes on. A monolith that runs out of the 1 GiB equal heap is expected (its large-heap
series completes). Anything else: stop the script (Ctrl-C), read the step's log and `failures.csv`, and fix the
cause before going on; `redo STEP` runs a step again, keeping the earlier run directory beside the new one. A step
the runner refuses or that does not finish stops the script, and nothing is recorded for it.

**Interrupted?** Run `~/confirmatory.sh run` again (item 4's command): done steps are skipped, and
the interrupted step starts over. Its partial run directory, if it got one, is left beside the new one,
unrecorded; delete it (see [Troubleshooting](#troubleshooting)).

## Step 4: hand the results over

```bash
~/confirmatory.sh status   # each step: exit status, failed forks, run directory, times
~/confirmatory.sh pack     # a tarball, and the git commands to push the run directories
```

Push the run directories on a branch (the commands `pack` prints), or share the tarball, which also holds
`done.tsv` and the logs. The raw files are never edited: the analysis scripts read them and write
`docs/research/results/derived/`.

## Troubleshooting

**`git switch --detach v2.1.0` refuses: "untracked working tree files would be overwritten".** Result
directories from a run made on this machine before they were committed (the fourth pilot's, say) sit where the
release has the committed copies. Move them aside, switch, and compare:

```bash
mkdir -p ~/tessera-local-results
mv docs/research/results/raw/2026-12-07-9e58e25     ~/tessera-local-results/raw-2026-12-07-9e58e25
mv docs/research/results/derived/2026-12-07-9e58e25 ~/tessera-local-results/derived-2026-12-07-9e58e25
git switch --detach v2.1.0
diff -r ~/tessera-local-results/raw-2026-12-07-9e58e25 docs/research/results/raw/2026-12-07-9e58e25 && echo identical
```

Name each directory the error lists. If the copies are identical, delete the ones you moved aside; if not, keep
them and report what differs.

**`git status` lists committed result files as `deleted`.** Files the release has are missing from the working
tree. Nothing is lost: put them back from the commit.

```bash
git restore docs/research/results
git status                          # nothing to commit, working tree clean
```

**`check` fails: "the working tree is dirty".** A file the repository does not track, or a change to one it does,
outside `docs/research/results/` and `target/`: a script saved at the top of the clone, say. Move it out of the
repository (`mv confirmatory-run.sh ~/`) rather than delete it, and restore any tracked file you did not mean to
change (`git restore PATH`).

**`check` warns: "Tessera's code here differs from v2.1.0's", or "no v2.1.0 tag here".** The checkout is not the
release: `git fetch origin tag v2.1.0 && git switch --detach v2.1.0`.

**`check` warns of another Java process.** `pgrep -fa java` names it. Close the IDE; stop a Gradle daemon with
`gradle --stop`; end anything else that is not yours to keep with `kill PID`.

**An interrupted step left a run directory behind.** `status` names the run directory each done step recorded;
a directory under `docs/research/results/raw/` from the run's dates that it does not name is the interrupted
step's, unrecorded. Delete that one, by its name:

```bash
~/confirmatory.sh status
ls -dt docs/research/results/raw/*/ | head -5
rm -r docs/research/results/raw/YYYY-MM-DD-b1ea4c5    # the one status does not name
```

**The disk fills.** Prepared models, per-fork copies and the heap breakdown's dumps live under `target/`; dumps
are deleted once classified, and a full run wants about 60 GB free (`df -h .`). Stop the script, free space
outside the repository, and run item 4's command again.

## What the analysis then does

- **H1:** the read mix's Tessera live-heap slope over N at W = 8, B = 64, `SHARDED`, with its interval; the 1.5×
  ratio; the monolith's slope as the manipulation check; the minimum-heap slope beside it (step 7).
- **H1b:** the heap breakdown's a + b·N + c·P fit at `touched` under `SHARDED`
  (`tools/heap_breakdown_report.py`), Tessera's b against the bound and each fit's residual.
- **H2:** the update-save time slope at k = 1, change A, cold open; bytes written against N; the build session's
  per-partition cost against 10% of the save at 10⁶.
- **H3:** p95 latency and persist time against partition size at 10⁶, at an equal byte budget.
- **Threats:** the paired dynamic-against-generated slopes (`tools/research/paired_cost.py`).
