// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

/**
 * One benchmark measurement (spec §12).
 *
 * @param mode           "monolith" or "partitioned(...)"
 * @param objectCount    total objects in the model
 * @param buildMillis    time to construct the in-memory model
 * @param persistMillis  time to save (monolith) or migrate+save (partitioned)
 * @param coldReadMillis time to random-access read K objects from a cold start
 * @param peakHeapBytes  resident heap held during the cold read (headline metric)
 * @param fileCount      number of persisted files
 */
public record BenchmarkResult(
        String mode,
        int objectCount,
        long buildMillis,
        long persistMillis,
        long coldReadMillis,
        long peakHeapBytes,
        int fileCount) {

    String toRow() {
        return String.format("%-22s %,10d %,9d %,10d %,10d %,14d %,8d",
                mode, objectCount, buildMillis, persistMillis, coldReadMillis, peakHeapBytes, fileCount);
    }

    static String header() {
        return String.format("%-22s %10s %9s %10s %10s %14s %8s",
                "mode", "objects", "build ms", "persist ms", "read ms", "peak heap B", "files");
    }
}
