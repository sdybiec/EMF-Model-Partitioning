<!-- SPDX-License-Identifier: EPL-2.0 -->

# A long read under EMF Transaction, with unrecorded loads (exploratory, 2026-12-14)

The experiment plan's
[follow-up](../../../experiment-plan.md#follow-up-what-evicted-partitions-leave-reachable) on these runs.

**Not runner output, and not the workstation.** Single runs on a cloud machine (4 cores), with the scratch harness
archived in [`2026-12-14-facb403-fan-out-memory`](../2026-12-14-facb403-fan-out-memory/README.md): a full traversal of
Tessera, `SHARDED`, B = 64 partitions, the equal 1 GiB heap (2 GiB for the runs that read the heap mid-walk), data
seed 42, in one read transaction under EMF Transaction. `-Dhalf=N` reads the settled heap after N objects, inside the
walk and its transaction (`settled_heap_mid_walk_bytes`, the heap itself, not a delta); `retained_after_walk_bytes` is
the settled heap after the walk less before the open. `walk` is Tessera's `manager.walk` or EMF's `eAllContents()`.

`code` is `6d4ef09` (branch `claude/proxy-containers`, before the change), `experiment-A` (a scratch change that only
turned delivery off during the unload), or `fixed` (branch `claude/unload-notifications`: loads, unloads and the
walk's resolves in a read-only child transaction that collects no notifications).