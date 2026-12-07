// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * {@code summary.csv}: per configuration and metric, the count, median, quartiles, extremes and a 95%
 * bootstrap confidence interval for the median, over every measured iteration of every fork.
 *
 * <p>Quantiles use linear interpolation between order statistics (Hyndman–Fan type 7, the default of
 * R and NumPy). The interval is a percentile bootstrap: {@value #RESAMPLES} resamples with
 * replacement, each resample's median, and the 2.5th and 97.5th percentiles of those medians, from a
 * seeded generator so the summary is reproducible. With few values the interval is coarse (with five,
 * the resampled medians can only take the observed values) and with one value it is that value.
 */
final class Summary {

    static final int RESAMPLES = 10_000;

    static final List<String> HEADER = List.of("experiment", "mode", "model_size_objects", "granularity",
            "eviction_budget", "metric", "unit", "count", "median", "p25", "p75", "min", "max",
            "ci95_low", "ci95_high", "hub_policy", "objects_per_partition", "implementation",
            "eviction_budget_unit", "working_set", "change_kind", "access_distribution", "locality", "heap_series",
            "session_history", "application_held", "variant", "access_mode", "changes", "session");

    private Summary() {
    }

    /** Group key: a configuration's columns plus the metric and its unit. */
    private record Key(String experiment, String mode, long size, String granularity, Integer budget,
                       String metric, String unit, String hubPolicy, Integer objectsPerPartition,
                       String implementation, String budgetUnit, Integer workingSet, String changeKind,
                       String accessDistribution, String locality, String heapSeries, Integer sessionHistory,
                       Integer applicationHeld, String variant, String accessMode, Integer changes,
                       String session) {
    }

    static List<List<String>> rows(List<MeasurementRow> measurements, long bootstrapSeed) {
        Map<Key, List<Double>> groups = new LinkedHashMap<>();
        for (MeasurementRow row : measurements) {
            Key key = new Key(row.experiment(), row.mode(), row.modelSizeObjects(), row.granularity(),
                    row.evictionBudget(), row.metric(), row.unit(), row.hubPolicy(), row.objectsPerPartition(),
                    row.implementation(), row.evictionBudgetUnit(), row.workingSet(), row.changeKind(),
                    row.accessDistribution(), row.locality(), row.heapSeries(), row.sessionHistory(),
                    row.applicationHeld(), row.variant(), row.accessMode(), row.changes(), row.session());
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(row.value());
        }
        Random random = new Random(bootstrapSeed);
        List<List<String>> rows = new ArrayList<>();
        groups.forEach((key, values) -> {
            double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
            double[] ci = bootstrapMedianInterval(sorted, random);
            rows.add(List.of(key.experiment(), key.mode(), Long.toString(key.size()), key.granularity(),
                    Configuration.cell(key.budget()), key.metric(), key.unit(),
                    Integer.toString(sorted.length), Csv.number(quantile(sorted, 0.5)),
                    Csv.number(quantile(sorted, 0.25)), Csv.number(quantile(sorted, 0.75)),
                    Csv.number(sorted[0]), Csv.number(sorted[sorted.length - 1]),
                    Csv.number(ci[0]), Csv.number(ci[1]), key.hubPolicy(),
                    Configuration.cell(key.objectsPerPartition()), key.implementation(),
                    Configuration.cell(key.budgetUnit()), Configuration.cell(key.workingSet()),
                    Configuration.cell(key.changeKind()), Configuration.cell(key.accessDistribution()),
                    Configuration.cell(key.locality()), key.heapSeries(), Configuration.cell(key.sessionHistory()),
                    Configuration.cell(key.applicationHeld()), Configuration.cell(key.variant()), key.accessMode(),
                    Configuration.cell(key.changes()), Configuration.cell(key.session())));
        });
        return rows;
    }

    /** Type-7 quantile of already sorted values. */
    static double quantile(double[] sorted, double p) {
        if (sorted.length == 1) {
            return sorted[0];
        }
        double h = (sorted.length - 1) * p;
        int lower = (int) Math.floor(h);
        int upper = Math.min(lower + 1, sorted.length - 1);
        return sorted[lower] + (h - lower) * (sorted[upper] - sorted[lower]);
    }

    static double[] bootstrapMedianInterval(double[] sorted, Random random) {
        int n = sorted.length;
        if (n == 1) {
            return new double[] {sorted[0], sorted[0]};
        }
        double[] medians = new double[RESAMPLES];
        double[] resample = new double[n];
        for (int b = 0; b < RESAMPLES; b++) {
            for (int i = 0; i < n; i++) {
                resample[i] = sorted[random.nextInt(n)];
            }
            Arrays.sort(resample);
            medians[b] = quantile(resample, 0.5);
        }
        Arrays.sort(medians);
        return new double[] {quantile(medians, 0.025), quantile(medians, 0.975)};
    }
}
