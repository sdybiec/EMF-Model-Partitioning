// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The concurrent equivalence property ({@link ConcurrentRun}; docs/research/proposal-thread-contract.md, section 5).
 *
 * <p>{@link #threadsOneOperationAtATimeKeepEveryModel} runs in every build: several threads share a manager, one
 * operation at a time, as the proposed contract allows. {@link #explore} runs {@code concurrent.runs} runs (default
 * 0) in mode {@code concurrent.mode} and prints what they find: today, runs {@code AS_PROMISED} and
 * {@code IN_OPERATIONS} fail.
 */
class ConcurrentEquivalenceTest {

    @TempDir
    Path tmp;

    @Test
    void threadsOneOperationAtATimeKeepEveryModel() throws Exception {
        List<String> failed = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            ConcurrentRun.Config config = new ConcurrentRun.Config(3, 66, 4, 30, 1 + i, ConcurrentRun.Mode.SERIALIZED);
            ConcurrentRun.Result result = ConcurrentRun.run(config, Files.createDirectories(tmp.resolve("run-" + i)));
            if (!result.passed()) {
                failed.add(result.report());
            }
        }
        assertTrue(failed.isEmpty(), String.join("\n", failed));
    }

    @Test
    void explore() throws Exception {
        int runs = Integer.getInteger("concurrent.runs", 0);
        ConcurrentRun.Mode mode = ConcurrentRun.Mode.valueOf(System.getProperty("concurrent.mode", "AS_PROMISED"));
        int threads = Integer.getInteger("concurrent.threads", 3);
        int ops = Integer.getInteger("concurrent.ops", 30);
        int budget = Integer.getInteger("concurrent.budget", 4);
        long firstSeed = Long.getLong("concurrent.seed", 1);
        List<String> failed = new ArrayList<>();
        for (int i = 0; i < runs; i++) {
            ConcurrentRun.Config config = new ConcurrentRun.Config(threads, 66, budget, ops, firstSeed + i, mode);
            Path dir = Files.createDirectories(tmp.resolve("run-" + i));
            ConcurrentRun.Result result = ConcurrentRun.run(config, dir);
            if (!result.passed()) {
                failed.add(result.report());
                System.out.println("CONCURRENT FAIL " + result.report());
            }
        }
        System.out.println("concurrent: " + runs + " runs, " + failed.size() + " failed, mode " + mode);
    }
}
