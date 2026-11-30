// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.util.List;

/** One row of {@code measurements.csv}: one metric from one measured iteration of one fork. */
public record MeasurementRow(String experiment, String mode, long modelSizeObjects, String granularity,
                             Integer evictionBudget, int fork, int iteration, String metric, double value,
                             String unit) {

    /** The column order of {@code measurements.csv}. */
    public static final List<String> HEADER = List.of("experiment", "mode", "model_size_objects", "granularity",
            "eviction_budget", "fork", "iteration", "metric", "value", "unit");

    static MeasurementRow of(Configuration config, int fork, Recorder.Measurement measurement) {
        return new MeasurementRow(config.experiment(), config.mode(), config.modelSizeObjects(),
                config.granularity(), config.evictionBudget(), fork, measurement.iteration(),
                measurement.metric(), measurement.value(), measurement.unit());
    }

    List<String> cells() {
        return List.of(experiment, mode, Long.toString(modelSizeObjects), granularity,
                evictionBudget == null ? "" : evictionBudget.toString(), Integer.toString(fork),
                Integer.toString(iteration), metric, Csv.number(value), unit);
    }

    static MeasurementRow parse(List<String> cells) {
        if (cells.size() != HEADER.size()) {
            throw new IllegalArgumentException("expected " + HEADER.size() + " columns, got " + cells);
        }
        return new MeasurementRow(cells.get(0), cells.get(1), Long.parseLong(cells.get(2)), cells.get(3),
                cells.get(4).isEmpty() ? null : Integer.valueOf(cells.get(4)), Integer.parseInt(cells.get(5)),
                Integer.parseInt(cells.get(6)), cells.get(7), Double.parseDouble(cells.get(8)), cells.get(9));
    }
}
