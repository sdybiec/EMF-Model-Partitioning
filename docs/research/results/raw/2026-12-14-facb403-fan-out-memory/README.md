<!-- SPDX-License-Identifier: EPL-2.0 -->

# What evicted partitions leave reachable (exploratory, 2026-12-14)

The experiment plan's
[follow-up](../../../experiment-plan.md#follow-up-what-evicted-partitions-leave-reachable) on these runs.

**Not runner output, and not the workstation.** Single runs on a cloud machine (4 cores), made with a scratch harness
that was never committed: [`ScratchMemoryDump.java.txt`](ScratchMemoryDump.java.txt), and a heap-dump query tool,
[`ScratchHisto.java.txt`](ScratchHisto.java.txt). The harness repeats `FanOutScenario.measure` (8 shared writers
sampled with seed 7, each one read) or `FullTraversalScenario.measure`, in either access mode, with the split modes at
B = 64 partitions, the equal 1 GiB heap and data seed 42, and reads the settled heap before the open and after the
workload, the least of six readings after `System.gc()`. Its switches:

- `-Daccess=emf_transaction` runs the workload as the scenarios do under EMF Transaction, in read transactions.
- `-Dhalf=N` reads the settled heap after N objects of a full traversal, inside the walk (and its read transaction).
- `-DcutProxyContainers`, after the fan-out, cuts each book proxy the sampled writers' `books` lists hold from its old
  container: the counterfactual for the fix.
- `-DidMaps` prints each resource's ID map, and how many of its entries are proxies.
- After every run it also expunges EMF's static `XMLResourceImpl.DETACHED_EOBJECT_TO_ID_MAP` (by calling its
  `size()`) and reads the settled heap again.

`code` in the CSVs is `facb403` (main after #156) or `fixed` (the proxy container fix on branch
`claude/proxy-containers`). `retained_bytes` is the settled heap after the workload less before the open, except the
`mid-walk-heap` rows, which are the settled heap itself. `heap-findings.csv` holds what the dumps and queries showed;
the dumps were deleted.
