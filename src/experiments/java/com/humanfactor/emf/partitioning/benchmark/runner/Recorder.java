// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.util.ArrayList;
import java.util.List;

/**
 * Collects a fork's measurements, one per metric per measured iteration. Values recorded during a
 * warmup iteration are discarded, so a scenario records the same way whatever the iteration is.
 */
public final class Recorder {

    /** One metric value from one measured iteration. */
    public record Measurement(int iteration, String metric, double value, String unit) {
    }

    private final List<Measurement> measurements = new ArrayList<>();
    private int iteration;
    private boolean warmup;

    void begin(int iteration, boolean warmup) {
        this.iteration = iteration;
        this.warmup = warmup;
    }

    public void record(String metric, double value, String unit) {
        if (!warmup) {
            measurements.add(new Measurement(iteration, metric, value, unit));
        }
    }

    public List<Measurement> measurements() {
        return List.copyOf(measurements);
    }
}
