#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
#
# Runs the Tessera Workbench bench against the study's partition-size result, as the workbench proposal's
# "Phase 2's done-criterion, written before the runs" sets out (docs/research/proposal-workbench.md).
#
#   tools/research/workbench_validation.sh <output-directory> A    # 10^5 objects: originals and scale-1 twins
#   tools/research/workbench_validation.sh <output-directory> B    # 10^6 objects: those, and twins scaled up 10x
#
# Writes the models, the twins, one bench CSV per source and size, the bench's text reports and result.md.
# The output directory must not exist yet. Run from the repository root.
set -euo pipefail

out=${1:?usage: workbench_validation.sh <output-directory> A|B}
tier=${2:?usage: workbench_validation.sh <output-directory> A|B}
case "$tier" in
  A) n=100000; forks=10; heap=1g ;;
  B) n=1000000; forks=5; heap=3g ;;
  *) echo "tier must be A or B" >&2; exit 2 ;;
esac
[ -e "$out" ] && { echo "$out exists; choose a new directory" >&2; exit 2; }
mkdir -p "$out/models" "$out/work"
out=$(cd "$out" && pwd)

mvn -q -Pexperiments -DskipTests test-compile
mvn -q -Pexperiments dependency:build-classpath -Dmdep.outputFile="$out/classpath.txt" -Dmdep.includeScope=test
cp="target/classes:target/test-classes:$(cat "$out/classpath.txt")"
ecore=src/main/resources/extlibrary.ecore
workbench() { java -Xmx6g -cp "$cp" com.humanfactor.emf.partitioning.workbench.Workbench "$@"; }

git rev-parse HEAD > "$out/commit.txt"
java -version 2> "$out/java.txt"

sizes=(10 89 1000)
java -Xmx6g -cp "$cp" com.humanfactor.emf.partitioning.benchmark.WorkbenchValidationModels \
  "$out/models" "$n" 10,89,1000 1 | tee "$out/models.txt"
sources=(original twin)
if [ "$tier" = B ]; then
  java -Xmx6g -cp "$cp" com.humanfactor.emf.partitioning.benchmark.WorkbenchValidationModels \
    "$out/models" 100000 10,89,1000 1 | tee -a "$out/models.txt"
  sources+=(twin10)
fi
for s in "${sizes[@]}"; do
  original="$out/models/library-n$n-s$s.xmi"
  cp "$original" "$out/models/original-n$n-s$s.xmi"
  workbench twin "$original" "$ecore" --out "$out/models/twin-n$n-s$s.xmi" --seed 1 \
    --fragment Library.branches > "$out/twin-n$n-s$s.txt"
  if [ "$tier" = B ]; then
    workbench twin "$out/models/library-n100000-s$s.xmi" "$ecore" --out "$out/models/twin10-n$n-s$s.xmi" \
      --scale 10 --seed 1 --fragment Library.branches > "$out/twin10-n$n-s$s.txt"
  fi
done

for source in "${sources[@]}"; do
  for s in "${sizes[@]}"; do
    name="$source-n$n-s$s"
    workbench bench "$out/models/$name.xmi" "$ecore" --work "$out/work/$name" --fragment Library.branches \
      --budget-bytes 512k --workload follow --workload persist --hot 64 --read-class Book --read-class Loan \
      --reads 200 --warmup 0 --read-by navigation --repeats "$forks" --heap "$heap" --seed 1 --csv "$out/$name.csv" \
      > "$out/$name.txt" 2> "$out/$name.log"
    echo "done: $name"
  done
done

python3 tools/research/workbench_validation.py "$out" "$out/result.md"
