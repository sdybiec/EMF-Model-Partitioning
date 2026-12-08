#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
#
# The confirmatory runs of the Tessera 2.0 experiment plan, on the 2.0.1 release, one step at a time, resumable.
# Runbook: docs/research/confirmatory-runs.md.
#
#   tools/research/confirmatory.sh rehearse         every step in the smoke profile, minutes, to prove the pipeline
#   tools/research/confirmatory.sh check            preflight: tree, JDK, disk, idle machine
#   tools/research/confirmatory.sh list             the steps, in order, and which are done
#   tools/research/confirmatory.sh run [STEP ...]   run the steps not yet done (all, or those named)
#   tools/research/confirmatory.sh redo STEP        run a step again, even if done
#   tools/research/confirmatory.sh status           what each finished step wrote
#   tools/research/confirmatory.sh pack             a branch-ready list of the run directories, and a tarball
#
# Every Tessera cell runs as 2.0 ships: the EMF bookkeeping and XMI sidecars (--bookkeeping emf --sidecars xmi).
# A step that is done is skipped by `run`; its record is target/confirmatory/done.tsv (under target/, so it never
# makes the tree dirty). Each step's console output is in target/confirmatory/logs/STEP.log.

set -uo pipefail

REPO="$(git rev-parse --show-toplevel 2>/dev/null)" || { echo "run this inside the repository" >&2; exit 2; }
cd "$REPO" || exit 2
PROFILE="full"
RELEASE="v2.0.1"                    # the release the runs measure; check warns if Tessera's code is not its
STATE="target/confirmatory"
if [[ "${1:-}" == "rehearse" ]]; then PROFILE="smoke"; STATE="target/confirmatory-rehearsal"; fi
DONE="$STATE/done.tsv"
mkdir -p "$STATE/logs"

T="--bookkeeping emf --sidecars xmi"
FULL="experiments,emf-transaction"   # both access modes; a full run refuses to start without EMF Transaction
PLAIN="experiments"                  # with EXPERIMENT_ACCESS=PLAIN

# name | Maven profiles | environment | runner arguments | what it gives
STEPS=(
  "01-read-mix-plain-root|$FULL||--experiment read-mix --only access_mode=plain --only hub=root $T|H1 primary (read mix), plain, ROOT"
  "02-read-mix-plain-sharded|$FULL||--experiment read-mix --only access_mode=plain --only hub=sharded $T|H1 primary (read mix), plain, SHARDED (the headline)"
  "03-read-mix-tx-root|$FULL||--experiment read-mix --only access_mode=emf_transaction --only hub=root $T|H1 primary (read mix), EMF Transaction, ROOT"
  "04-read-mix-tx-sharded|$FULL||--experiment read-mix --only access_mode=emf_transaction --only hub=sharded $T|H1 primary (read mix), EMF Transaction, SHARDED"
  "05-update-save-primary|$FULL||--experiment update-save --only change=A,S --only p.changes=1 --only p.session=cold_open $T|H2 primary: A and S, k = 1, cold open"
  "06-partition-size-sweep|$FULL||--experiment partition-size-sweep $T|H3 primary: persist and read against partition size"
  "07-min-heap-read-mix|$FULL||--experiment read-mix --min-heap --only hub=sharded --only w=8 $T|Minimum heap beside H1's primary outcome"
  "08-cold-start|$FULL||--experiment cold-start $T|Cold open and first access, 10^4 to 3*10^6"
  "09-cold-random-read|$FULL||--experiment cold-random-read $T|Cold random reads, uniform and Zipf, locality"
  "10-eviction-budget|$FULL||--experiment eviction-budget $T|The budget curve, B = 1 to all"
  "11-heap-breakdown|$FULL||--experiment heap-breakdown $T|Heap by term; H1b's fit (heap dumps: needs disk)"
  "12-update-save-kinds|$FULL||--experiment update-save --only change=X,O $T|H2 exploratory: change kinds X and O"
  "13-update-save-k|$FULL||--experiment update-save --only p.changes=4,16,64 --only p.session=cold_open $T|H2 exploratory: k = 4, 16, 64, cold open"
  "14-update-save-build|$FULL||--experiment update-save --only p.session=build_session $T|H2 exploratory: the build session (registry scan)"
  "15-fan-out|$FULL||--experiment fan-out $T|H1 exploratory: fan-out traversal"
  "16-full-traversal|$FULL||--experiment full-traversal $T|H1 exploratory: full traversal, memory bounded by B"
  "17-implementation-read-mix|$PLAIN|EXPERIMENT_ACCESS=PLAIN|--experiment read-mix --implementation dynamic --implementation generated --only hub=sharded --only w=8 --forks 5 $T|Threat: dynamic against generated objects, H1 cells"
  "18-implementation-update-save|$PLAIN|EXPERIMENT_ACCESS=PLAIN|--experiment update-save --implementation dynamic --implementation generated --only change=A --only p.changes=1 --only p.session=cold_open $T|Threat: dynamic against generated objects, H2 cells"
  "19-implementation-sweep|$PLAIN|EXPERIMENT_ACCESS=PLAIN|--experiment partition-size-sweep --implementation dynamic --implementation generated --only size>=900000 $T|Threat: dynamic against generated objects, H3 cells"
  "20-jmh|experiments,jmh|EXPERIMENT_ACCESS=PLAIN|--experiment small-update --experiment reference-hop|Microbenchmarks: build-session update and reference hop"
)

field() { local IFS='|'; local parts=($1); echo "${parts[$2]}"; }
names() { for s in "${STEPS[@]}"; do field "$s" 0; done; }
spec() { for s in "${STEPS[@]}"; do [[ "$(field "$s" 0)" == "$1" ]] && { echo "$s"; return 0; }; done; return 1; }
resolve() { # a step by name, or by its number (7 or 07)
  local want="$1" n
  if spec "$want" >/dev/null; then echo "$want"; return 0; fi
  for n in $(names); do [[ "${n%%-*}" == "$(printf '%02d' "$((10#$want))" 2>/dev/null)" ]] && { echo "$n"; return 0; }; done
  echo "no step $want; see: $0 list" >&2; return 1
}
is_done() { [[ -f "$DONE" ]] && cut -f1 "$DONE" | grep -qx "$1"; }

check() {
  local bad=0
  echo "== Preflight"
  if [[ -n "$(git status --porcelain --untracked-files=all -- . ':!docs/research/results' ':!target')" ]]; then
    echo "FAIL  the working tree is dirty (the full profile refuses it); commit or stash:"; git status --short | head; bad=1
  else echo "ok    clean tree at $(git rev-parse --short HEAD) ($(git log -1 --format=%s | cut -c1-60))"; fi
  if ! grep -q "WARM_FORKS" src/experiments/java/com/humanfactor/emf/partitioning/benchmark/ReadMixScenario.java; then
    echo "FAIL  this checkout predates read-mix's 10 forks; check out the $RELEASE tag"; bad=1; fi
  # The runs measure the release: Tessera's own code (src/main, and the EMF Transaction strategy) as tagged.
  if ! git rev-parse -q --verify "$RELEASE^{commit}" >/dev/null; then
    echo "WARN  no $RELEASE tag here (git fetch origin tag $RELEASE): cannot check the code is the release's"
  elif ! git diff --quiet "$RELEASE" HEAD -- src/main src/emf-transaction/java pom.xml; then
    echo "WARN  Tessera's code here differs from $RELEASE's: the runs would not measure the release"
    echo "      (git switch --detach $RELEASE, or record why in the plan)"
  else echo "ok    Tessera's code is $RELEASE's"; fi
  local jv; jv="$(mvn -v 2>/dev/null | sed -n 's/^Java version: \([0-9]*\).*/\1/p')"
  if [[ "$jv" == "21" ]]; then echo "ok    Maven runs on JDK 21 (the forks use the same JDK)"
  else echo "WARN  Maven runs on JDK ${jv:-unknown}; the pilots used 21 (set JAVA_HOME)"; fi
  local free; free="$(df --output=avail -BG . | tail -1 | tr -dc 0-9)"
  if (( free >= 60 )); then echo "ok    ${free} GB free"
  else echo "WARN  ${free} GB free; prepared models, copies and heap dumps want at least 60 GB"; fi
  local load; load="$(cut -d' ' -f1 /proc/loadavg 2>/dev/null)"
  if awk "BEGIN{exit !($load < 0.5)}"; then echo "ok    load average $load"
  else echo "WARN  load average $load: close what else runs; these are timings"; fi
  local others; others="$(pgrep -fa java | grep -v -e pgrep -e confirmatory | wc -l)"
  if (( others > 0 )); then echo "WARN  $others other Java process(es) running (IDE, Gradle or Maven daemons?): stop them"
  else echo "ok    no other Java process"; fi
  if [[ -r /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor ]]; then
    echo "info  CPU governor: $(sort /sys/devices/system/cpu/cpu*/cpufreq/scaling_governor | uniq -c | xargs)"
  fi
  command -v systemd-inhibit >/dev/null && echo "ok    systemd-inhibit present: runs keep the machine awake" \
    || echo "WARN  no systemd-inhibit: turn off suspend for the duration yourself"
  return $bad
}

list() {
  local s n
  for s in "${STEPS[@]}"; do
    n="$(field "$s" 0)"
    printf "%-4s %-32s %s\n" "$(is_done "$n" && echo done || echo -)" "$n" "$(field "$s" 4)"
  done
}

run_step() {
  local name="$1" s profiles env args log start end code line rundir failures
  s="$(spec "$name")"
  profiles="$(field "$s" 1)"; env="$(field "$s" 2)"; args="$(field "$s" 3)"
  log="$STATE/logs/$name.log"
  start="$(date -u +%FT%TZ)"
  echo; echo "=== $name  ($start)"; echo "    mvn -P$profiles ... ${env:+$env }$args"
  (
    [[ -n "$env" ]] && export "$env"
    exec mvn -q "-P$profiles" test-compile exec:exec "-Dexperiment.profile=$PROFILE" "-Dexperiment.args=$args"
  ) 2>&1 | grep --line-buffered -v "^Picked up" | tee "$log"
  code="${PIPESTATUS[0]}"
  end="$(date -u +%FT%TZ)"
  line="$(grep -E "measurement rows, [0-9]+ failed forks: " "$log" | tail -1)"
  rundir="${line##*: }"; failures="$(sed -n 's/.*rows, \([0-9]*\) failed forks.*/\1/p' <<<"$line")"
  if [[ "$PROFILE" == smoke ]] && grep -q -- "--only admits none" "$log"; then
    echo "--- $name has no cells in the smoke profile (its filter selects only full-profile cells); skipped"; return 0
  fi
  if [[ "$code" == 2 || -z "$line" ]]; then
    echo "!!! $name was refused or did not finish (exit $code); nothing recorded. See $log"; return 2
  fi
  printf "%s\t%s\t%s\t%s\t%s\t%s\n" "$name" "$code" "${failures:-?}" "$(basename "$rundir")" "$start" "$end" >> "$DONE"
  if [[ "$code" == 1 ]]; then
    echo "--- $name finished with ${failures} failed fork(s), recorded in $(basename "$rundir")/failures.csv."
    echo "    A monolith out of heap at the equal heap is expected; anything else, look before going on."
  fi
  local big; big="$(find "$rundir" -type f -size +95M -printf '%f %s\n' 2>/dev/null)"
  [[ -n "$big" ]] && echo "WARN  a file over 95 MB, too big for GitHub without LFS: $big"
  echo "=== $name done: $(basename "$rundir")"
  return 0
}

run() {
  local todo=() n
  if (( $# )); then for n in "$@"; do todo+=("$(resolve "$n")") || exit 2; done
  else for n in $(names); do is_done "$n" || todo+=("$n"); done; fi
  (( ${#todo[@]} )) || { echo "every step is done; see: $0 status"; return 0; }
  check || { echo "preflight failed; fix the FAILs above first" >&2; exit 2; }
  if [[ -z "${CONFIRMATORY_INHIBITED:-}" ]] && command -v systemd-inhibit >/dev/null; then
    CONFIRMATORY_INHIBITED=1 exec systemd-inhibit --what=sleep:idle:handle-lid-switch \
      --who="Tessera confirmatory runs" --why="timing runs in progress" "$0" run "${todo[@]}"
  fi
  echo "Steps to run: ${todo[*]}"
  for n in "${todo[@]}"; do
    if is_done "$n" && [[ -z "${CONFIRMATORY_REDO:-}" ]]; then echo "skip $n: done"; continue; fi
    run_step "$n" || { echo "stopping: $n did not complete" >&2; exit 2; }
  done
  echo; echo "All requested steps done. Next: $0 status, then $0 pack."
}

status() {
  [[ -f "$DONE" ]] || { echo "nothing done yet"; return 0; }
  printf "%-32s %-5s %-7s %-28s %s\n" STEP EXIT FAILED "RUN DIRECTORY" "START → END (UTC)"
  while IFS=$'\t' read -r n code failed dir start end; do
    printf "%-32s %-5s %-7s %-28s %s → %s\n" "$n" "$code" "$failed" "$dir" "$start" "$end"
  done < "$DONE"
}

pack() {
  [[ -f "$DONE" ]] || { echo "nothing done yet"; return 1; }
  local dirs=() d
  while IFS=$'\t' read -r _ _ _ d _; do dirs+=("docs/research/results/raw/$d"); done < "$DONE"
  local tgz="$STATE/confirmatory-results.tgz"
  tar czf "$tgz" "${dirs[@]}" "$DONE" "$STATE/logs"
  echo "Tarball: $tgz ($(du -h "$tgz" | cut -f1))"
  echo
  echo "Or commit and push the run directories (the raw data is never edited):"
  echo "  git switch -c confirmatory-runs"
  echo "  git add ${dirs[*]}"
  echo "  git commit -m 'Confirmatory runs of Tessera $RELEASE'"
  echo "  git push -u origin confirmatory-runs"
}

rehearse() {
  rm -f "$DONE"
  echo "Rehearsal: every step in the smoke profile (tiny models, one fork), results under target/; nothing is kept."
  local n failed=0
  for n in $(names); do run_step "$n" || failed=1; done
  echo; status
  (( failed )) && { echo "REHEARSAL FAILED: see $STATE/logs/"; exit 1; }
  echo "Rehearsal passed: the pipeline works on this machine. Now: $0 run"
}

case "${1:-}" in
  rehearse) rehearse ;;
  check) check ;;
  list) list ;;
  run) shift; run "$@" ;;
  redo) shift; (( $# == 1 )) || { echo "redo takes one step" >&2; exit 2; }
        step="$(resolve "$1")" || exit 2; export CONFIRMATORY_REDO=1; run "$step" ;;
  status) status ;;
  pack) pack ;;
  *) sed -n '4,15p' "$0" | sed 's/^# \{0,1\}//'; exit 2 ;;
esac
