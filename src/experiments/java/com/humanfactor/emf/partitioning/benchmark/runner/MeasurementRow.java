// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.util.List;

/**
 * One row of {@code measurements.csv}: one metric from one measured iteration of one fork. The columns
 * after {@code unit} were added later, at the end, so the first ten keep their positions. A file written
 * before {@code access_mode} still parses: its rows are {@link Configuration#PLAIN}; so does one written
 * before {@code changes} and {@code session}, the last two, which only {@code update-save} fills.
 */
public record MeasurementRow(String experiment, String mode, long modelSizeObjects, String granularity,
                             Integer evictionBudget, int fork, int iteration, String metric, double value,
                             String unit, String hubPolicy, Integer objectsPerPartition, String implementation,
                             String evictionBudgetUnit, Integer workingSet, String changeKind,
                             String accessDistribution, String locality, String heapSeries,
                             Integer sessionHistory, Integer applicationHeld, String variant,
                             String accessMode, Integer changes, String session) {

    /** The column order of {@code measurements.csv}. */
    public static final List<String> HEADER = List.of("experiment", "mode", "model_size_objects", "granularity",
            "eviction_budget", "fork", "iteration", "metric", "value", "unit", "hub_policy",
            "objects_per_partition", "implementation", "eviction_budget_unit", "working_set", "change_kind",
            "access_distribution", "locality", "heap_series", "session_history", "application_held",
            "variant", "access_mode", "changes", "session");

    /** A row for {@code config}, as a microbenchmark adapter builds them. */
    public static MeasurementRow of(Configuration config, int fork, int iteration, String metric, double value,
                                    String unit) {
        return new MeasurementRow(config.experiment(), config.mode(), config.modelSizeObjects(),
                config.granularity(), config.evictionBudget(), fork, iteration, metric, value, unit,
                config.hubPolicy(), config.objectsPerPartition(), config.implementation(),
                config.evictionBudgetUnit(), config.workingSet(), config.changeKind(), config.accessDistribution(),
                config.locality(), config.heapSeries(), config.sessionHistory(), config.applicationHeld(),
                config.variant(), config.accessMode(), config.changes(), config.session());
    }

    static MeasurementRow of(Configuration config, int fork, Recorder.Measurement measurement) {
        return of(config, fork, measurement.iteration(), measurement.metric(), measurement.value(),
                measurement.unit());
    }

    List<String> cells() {
        return List.of(experiment, mode, Long.toString(modelSizeObjects), granularity,
                Configuration.cell(evictionBudget), Integer.toString(fork), Integer.toString(iteration), metric,
                Csv.number(value), unit, hubPolicy, Configuration.cell(objectsPerPartition), implementation,
                Configuration.cell(evictionBudgetUnit), Configuration.cell(workingSet),
                Configuration.cell(changeKind), Configuration.cell(accessDistribution),
                Configuration.cell(locality), heapSeries, Configuration.cell(sessionHistory),
                Configuration.cell(applicationHeld), Configuration.cell(variant), accessMode,
                Configuration.cell(changes), Configuration.cell(session));
    }

    static MeasurementRow parse(List<String> cells) {
        if (cells.size() != HEADER.size() && cells.size() != HEADER.size() - 2 && cells.size() != HEADER.size() - 3) {
            throw new IllegalArgumentException("expected " + HEADER.size() + " columns, got " + cells);
        }
        return new MeasurementRow(cells.get(0), cells.get(1), Long.parseLong(cells.get(2)), cells.get(3),
                Configuration.optionalInt(cells.get(4)), Integer.parseInt(cells.get(5)),
                Integer.parseInt(cells.get(6)), cells.get(7), Double.parseDouble(cells.get(8)), cells.get(9),
                cells.get(10), Configuration.optionalInt(cells.get(11)), cells.get(12),
                Configuration.emptyToNull(cells.get(13)), Configuration.optionalInt(cells.get(14)),
                Configuration.emptyToNull(cells.get(15)), Configuration.emptyToNull(cells.get(16)),
                Configuration.emptyToNull(cells.get(17)), cells.get(18), Configuration.optionalInt(cells.get(19)),
                Configuration.optionalInt(cells.get(20)), Configuration.emptyToNull(cells.get(21)),
                cells.size() > 22 ? cells.get(22) : Configuration.PLAIN,
                cells.size() > 23 ? Configuration.optionalInt(cells.get(23)) : null,
                cells.size() > 24 ? Configuration.emptyToNull(cells.get(24)) : null);
    }
}
