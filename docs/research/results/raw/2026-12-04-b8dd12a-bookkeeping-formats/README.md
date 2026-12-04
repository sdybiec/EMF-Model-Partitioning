<!-- SPDX-License-Identifier: EPL-2.0 -->

# Bookkeeping formats, 2026-12-04

Raw output of two exploratory measurements for
[ADR 0015](../../../../adr/0015-bookkeeping-as-an-emf-model.md), written up in
[bookkeeping-formats.md](../../../bookkeeping-formats.md). Not runner output: each is one JVM, with no forks.

| File | Written by | Command |
|---|---|---|
| `bookkeeping-formats.csv` | `BookkeepingFormats` | `java -Xmx8g -cp <test class path> com.humanfactor.emf.partitioning.benchmark.BookkeepingFormats out.csv 10000:branch 10000:book 100000:branch 100000:book 1000000:branch` |
| `object-implementation-cost.txt` | `ObjectImplementationCost` | `java -Xmx2g -cp <test class path> com.humanfactor.emf.partitioning.benchmark.ObjectImplementationCost` |

The test class path is `target/test-classes:target/classes` and Maven's test-scope dependencies
(`mvn dependency:build-classpath -Dmdep.includeScope=test`).

**Code.** `BookkeepingFormats` as committed in `b8dd12a`; `ObjectImplementationCost` as committed with
the write-up, the commit after it.

**Machine.** A cloud VM: 4 cores of an Intel Xeon at 2.10 GHz, 15 GB, Linux, OpenJDK 21.0.13. **Not
quiet:** a Maven test run (the L11 experiment, exhaustive depth 3) used other cores throughout, so the
timings carry its noise. The sizes on disk and the heap readings do not.

**Columns of `bookkeeping-formats.csv`:**

| Column | Meaning |
|---|---|
| `objects`, `granularity`, `partitions` | the generated model, partitioned per branch or per book, and the partitions Tessera made |
| `format` | how the records are stored (see the write-up) |
| `bytes`, `files` | on disk |
| `write_all_ms`, `read_all_ms` | median of 5 runs (3 above 50,000 partitions) |
| `heap_after_read_all` | settled heap held by everything read, bytes, one reading |
| `point_read_us`, `point_write_us` | median of 101 operations on random partitions, from nothing loaded |
