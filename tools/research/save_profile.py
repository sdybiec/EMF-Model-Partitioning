#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Where a cold-open save's time goes: the CPU samples Java Flight Recorder took inside the timed save.

Reads the recordings of `update-save` measurement forks run with -XX:StartFlightRecording (sampling every
millisecond: `jfr configure --input profile jdk.ExecutionSample#period=1ms --output fine.jfc`, then
`--jvm-arg -XX:StartFlightRecording=filename=DIR/fork-%p.jfr,settings=fine.jfc`), keeps the execution samples whose
stack holds the timed call, `ScenarioSupport$ColdModel.save`, and prints, per group of forks, the share of those
samples in each part of the save, and the Tessera methods they pass through.

    python3 tools/research/save_profile.py LABEL=FILE.jfr[,FILE.jfr...] ...

A group is the forks of one configuration (mode and size). Standard library and the JDK's `jfr` tool only.
"""
import collections
import json
import subprocess
import sys

ANCHOR = "com.humanfactor.emf.partitioning.benchmark.ScenarioSupport$ColdModel.save"
PACKAGE = "com.humanfactor.emf.partitioning."

# The first part, in this order, that a sample's frames (callee side of the save) mention.
PARTS = [
    ("sidecar shard read", ("ShardedSidecar", "SidecarStore")),
    ("operation close and eviction pass", ("Operation.close", "enforceMemoryBudget")),
    ("maintenance at the commit boundary", ("fireCommitBoundary",)),
    ("undo-history follow-up", ("onRepartitioned",)),
    ("version stamp", ("verifyAndBump",)),
    ("writing the XML", ("XMLSaveImpl", "doSave")),
    ("the save loop, other", ("saveAll",)),
]


def events(path, kind):
    raw = subprocess.run(["jfr", "print", "--json", "--stack-depth", "200", "--events", kind, path],
                         capture_output=True, text=True, check=True).stdout
    return json.loads(raw)["recording"]["events"]


def frames(event):
    return [f'{f["method"]["type"]["name"]}.{f["method"]["name"]}'.replace("/", ".")
            for f in event["values"]["stackTrace"]["frames"]]


def part(callee):
    text = " ".join(callee)
    for name, marks in PARTS:
        if any(m in text for m in marks):
            return name
    return "other"


def main(groups):
    for group in groups:
        label, files = group.split("=", 1)
        samples = []
        for path in files.split(","):
            for e in events(path, "jdk.ExecutionSample"):
                fr = frames(e)
                if ANCHOR in fr:
                    samples.append(fr[:fr.index(ANCHOR)])
        n = len(samples)
        print(f"\n{label}: {n} samples inside the save")
        if not n:
            continue
        for name, count in collections.Counter(part(s) for s in samples).most_common():
            print(f"  {count / n:5.0%}  {name}")
        inclusive = collections.Counter()
        for s in samples:
            for f in {f for f in s if f.startswith(PACKAGE) and "$$Lambda" not in f}:
                inclusive[f] += 1
        print("  Tessera methods, share of samples passing through each:")
        for f, count in inclusive.most_common(15):
            print(f"  {count / n:5.0%}  {f[len(PACKAGE):]}")


if __name__ == "__main__":
    main(sys.argv[1:])
