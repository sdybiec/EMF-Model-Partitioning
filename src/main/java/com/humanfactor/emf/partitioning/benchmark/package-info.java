// SPDX-License-Identifier: EPL-2.0

/**
 * Benchmark harness (spec §12) comparing monolithic XMI against Tessera
 * partitioning.
 *
 * <p>Measures build/persist time, cold random-access read time, and — the
 * headline metric — resident heap footprint, as a function of model size. The
 * monolith must hold the whole model to touch any part of it, so its footprint
 * grows with total size; the partitioned model, under an eviction budget, stays
 * bounded. See {@link com.humanfactor.emf.partitioning.benchmark.BenchmarkHarness}.
 *
 * <p>This is a lightweight in-process harness (forced GC + used-heap sampling),
 * not JMH; treat the numbers as indicative and run with a generous, fixed heap.
 */
package com.humanfactor.emf.partitioning.benchmark;
