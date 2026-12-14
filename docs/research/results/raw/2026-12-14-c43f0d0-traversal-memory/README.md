<!-- SPDX-License-Identifier: EPL-2.0 -->

# Memory after a full traversal (exploratory, 2026-12-14)

Why the confirmatory runs' full traversal (step 16) left Tessera with 137.80 MiB of live heap at 10⁶ objects, and the
hand-split with 37.86 MiB, when both keep 64 partitions resident: the experiment plan's
[Follow-up: memory after a full traversal](../../../experiment-plan.md#follow-up-memory-after-a-full-traversal).

**Not runner output, and not the workstation.** These are single runs on a cloud machine (4 cores), made with a
scratch harness that was never committed: [`ScratchTraversalDump.java.txt`](ScratchTraversalDump.java.txt). It
repeats `FullTraversalScenario.measure` (a cold open, then Tessera's `manager.walk(root)` or the hand-split's
`root.eAllContents()`, outside any operation, plain access, `SHARDED`, B = 64 partitions, the equal 1 GiB heap,
data seed 42) and reads the settled heap before the open and after the walk, the least of six readings after
`System.gc()`. With `-Dvariant=operation` it runs the walk inside `manager.operation()`; with
`-Dvariant=empty-operation-after` it opens and closes an empty operation after the walk. Given a file name, it dumps
the live heap and splits it with the repository's own analyser (`HeapBreakdown`, the heap-breakdown scenario's).

- **`measurements.csv`**: every run. `code` is `c43f0d0` (main before the fix) or `fixed` (the fix on branch
  `claude/traversal-memory`); `retained_bytes` is the settled heap after the walk less before the open;
  `sidecars_held_*` is `DefaultPartitionManager.sidecarMemoryHeld()`, the sidecars' own estimate; `walk_ms` is the
  walk alone, recorded from the timing runs on.
- **`heap-breakdown.csv`**: the dumps' terms and details at 10⁵ and 3·10⁵ objects, as the analyser names them. The
  dumps themselves were deleted.

How to repeat: copy the harness into `src/experiments/java/com/humanfactor/emf/partitioning/benchmark/`, run
`mvn -Pexperiments test-compile`, build the test classpath with `mvn -Pexperiments dependency:build-classpath
-Dmdep.includeScope=test`, then, for each mode and size,
`java -Xmx6g -cp … ScratchTraversalDump prepare tessera SHARDED 300000 DIR` once and
`java -Xms1g -Xmx1g -XX:+UseG1GC -cp … ScratchTraversalDump measure tessera SHARDED 300000 DIR [DUMP]`.
