// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * One point of an experiment's design: what is measured (experiment, mode), on what (model size,
 * granularity, eviction budget, hub policy, partition size, object implementation, scenario parameters), and how often inside a fork (warmup and
 * measured iterations). Every measured row carries these columns, so a row is self-describing.
 *
 * @param experiment       the scenario's name, e.g. {@code cold-start}
 * @param mode             {@link #MONOLITH}, {@link #HAND_SPLIT} or {@link #TESSERA}
 * @param modelSizeObjects total model objects
 * @param granularity      partition granularity ({@code none} for the monolith)
 * @param evictionBudget   resident budget, or {@code null} where no eviction applies
 * @param evictionBudgetUnit what the budget counts: {@link #PARTITIONS} or {@link #BYTES} (on-disk bytes
 *                         of resident partitions); {@code null} exactly when there is no budget
 * @param hubPolicy        where the model's shared writers live: {@code root} or {@code sharded}
 *                         (docs/research/experiment-plan.md, "Hub policy"), or {@code none} for a model
 *                         without them
 * @param objectsPerPartition objects in each partition at the configuration's granularity (a branch, or
 *                         a book), or {@code null} for the monolith, which is one file
 * @param implementation   {@link #DYNAMIC} or {@link #GENERATED} model objects
 * @param workingSet       W, the number of distinct partitions the workload touches, or {@code null}
 *                         where the workload does not fix one
 * @param changeKind       the plan's H2 change kind ({@code A}: an attribute edit, {@code S}: a structural
 *                         add), or {@code null} for workloads that change nothing
 * @param warmup           unrecorded iterations before the measured ones, inside each fork
 * @param iterations       recorded iterations inside each fork
 * @param params           scenario-specific parameters (sorted, so encoding is canonical)
 */
public record Configuration(String experiment, String mode, long modelSizeObjects, String granularity,
                            Integer evictionBudget, String evictionBudgetUnit, String hubPolicy, Integer objectsPerPartition,
                            String implementation, Integer workingSet, String changeKind, int warmup,
                            int iterations,
                            Map<String, String> params) {

    public static final String MONOLITH = "monolith";
    public static final String HAND_SPLIT = "hand-split";
    public static final String TESSERA = "tessera";

    /** Dynamic EMF objects ({@code DynamicEObjectImpl}). */
    public static final String DYNAMIC = "dynamic";
    /** The generated {@code examples.extlib} classes. */
    public static final String GENERATED = "generated";
    public static final List<String> IMPLEMENTATIONS = List.of(DYNAMIC, GENERATED);

    /** A budget counting resident partitions. */
    public static final String PARTITIONS = "partitions";
    /** A budget counting the on-disk bytes of resident partitions. */
    public static final String BYTES = "bytes";

    public Configuration {
        params = Collections.unmodifiableMap(new TreeMap<>(params));
        if (warmup < 0 || iterations < 1) {
            throw new IllegalArgumentException("need warmup >= 0 and iterations >= 1");
        }
        if ((evictionBudget == null) != (evictionBudgetUnit == null)
                || (evictionBudgetUnit != null && !List.of(PARTITIONS, BYTES).contains(evictionBudgetUnit))) {
            throw new IllegalArgumentException("a budget needs a unit (" + PARTITIONS + " or " + BYTES
                    + "), and only a budget has one: " + evictionBudget + " " + evictionBudgetUnit);
        }
        if (!IMPLEMENTATIONS.contains(implementation)) {
            throw new IllegalArgumentException("implementation must be one of " + IMPLEMENTATIONS + ": " + implementation);
        }
    }

    public String param(String key) {
        String value = params.get(key);
        if (value == null) {
            throw new IllegalArgumentException(experiment + " configuration has no parameter '" + key + "'");
        }
        return value;
    }

    public int intParam(String key) {
        return Integer.parseInt(param(key));
    }

    /** The same point with warmup and iteration counts replaced where given. */
    public Configuration withIterations(Integer newWarmup, Integer newIterations) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet,
                changeKind, newWarmup == null ? warmup : newWarmup,
                newIterations == null ? iterations : newIterations, params);
    }

    /** The same point with scenario parameter {@code key} set to {@code value}. */
    public Configuration withParam(String key, String value) {
        Map<String, String> newParams = new TreeMap<>(params);
        newParams.put(key, value);
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet, changeKind, warmup,
                iterations, newParams);
    }

    /** The same point with its model objects of {@code newImplementation}. */
    public Configuration withImplementation(String newImplementation) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, newImplementation, workingSet, changeKind,
                warmup, iterations, params);
    }

    /** The same point with working set {@code w}. */
    public Configuration withWorkingSet(Integer w) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, w, changeKind, warmup,
                iterations, params);
    }

    /** The same point with change kind {@code kind}. */
    public Configuration withChangeKind(String kind) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet, kind, warmup,
                iterations, params);
    }

    /** A short human-readable name for logs and failure rows. */
    public String label() {
        return experiment + "/" + mode + "/" + modelSizeObjects + "/" + granularity
                + (objectsPerPartition == null ? "" : "/s=" + objectsPerPartition)
                + (evictionBudget == null ? "" : "/budget=" + evictionBudget + (BYTES.equals(evictionBudgetUnit) ? "B" : ""))
                + (workingSet == null ? "" : "/W=" + workingSet) + (changeKind == null ? "" : "/change=" + changeKind)
                + "/hub=" + hubPolicy + "/" + implementation;
    }

    /** Identifies the prepared model on disk: everything except how often it is measured. */
    public String cacheKey() {
        Map<String, String> fields = fields();
        fields.remove("warmup");
        fields.remove("iterations");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(join(fields).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every JDK", e);
        }
    }

    /** A single command-line token that {@link #decode} turns back into an equal configuration. */
    public String encode() {
        return join(fields());
    }

    public static Configuration decode(String encoded) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (String pair : encoded.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) {
                throw new IllegalArgumentException("malformed configuration: " + encoded);
            }
            fields.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        Map<String, String> params = new TreeMap<>();
        fields.forEach((key, value) -> {
            if (key.startsWith("p.")) {
                params.put(key.substring(2), value);
            }
        });
        return new Configuration(fields.get("experiment"), fields.get("mode"), Long.parseLong(fields.get("size")),
                fields.get("granularity"), optionalInt(fields.get("budget")), emptyToNull(fields.get("budget_unit")),
                fields.get("hub"),
                optionalInt(fields.get("per_partition")), fields.get("implementation"), optionalInt(fields.get("w")),
                emptyToNull(fields.get("change")),
                Integer.parseInt(fields.get("warmup")), Integer.parseInt(fields.get("iterations")), params);
    }

    /** A CSV or encoded cell for a value that may be absent. */
    static String cell(Integer value) {
        return value == null ? "" : value.toString();
    }

    static String emptyToNull(String cell) {
        return cell == null || cell.isEmpty() ? null : cell;
    }

    static String cell(String value) {
        return value == null ? "" : value;
    }

    static Integer optionalInt(String cell) {
        return cell == null || cell.isEmpty() ? null : Integer.valueOf(cell);
    }

    private Map<String, String> fields() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("experiment", experiment);
        fields.put("mode", mode);
        fields.put("size", Long.toString(modelSizeObjects));
        fields.put("granularity", granularity);
        fields.put("budget", cell(evictionBudget));
        fields.put("budget_unit", cell(evictionBudgetUnit));
        fields.put("hub", hubPolicy);
        fields.put("per_partition", cell(objectsPerPartition));
        fields.put("implementation", implementation);
        fields.put("w", cell(workingSet));
        fields.put("change", cell(changeKind));
        fields.put("warmup", Integer.toString(warmup));
        fields.put("iterations", Integer.toString(iterations));
        params.forEach((key, value) -> fields.put("p." + key, value));
        return fields;
    }

    private static String join(Map<String, String> fields) {
        StringBuilder out = new StringBuilder();
        fields.forEach((key, value) -> {
            if (out.length() > 0) {
                out.append('&');
            }
            out.append(URLEncoder.encode(key, StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(value, StandardCharsets.UTF_8));
        });
        return out.toString();
    }
}
