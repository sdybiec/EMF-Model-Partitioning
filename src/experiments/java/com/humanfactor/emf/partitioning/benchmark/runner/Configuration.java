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
 * granularity, eviction budget, hub policy, partition size, object implementation, working set, change
 * kind, access distribution, locality, scenario parameters), at which heap, and how often inside a fork
 * (warmup and measured iterations). Every measured row carries these columns, so a row is self-describing.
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
 * @param accessDistribution how a read workload picks what it reads: {@link #UNIFORM} or {@link #ZIPF}, or
 *                         {@code null} for workloads that do not sample
 * @param locality         the model's reference locality: {@link #LOCALITY_HIGH}, {@link #LOCALITY_MEDIUM} or
 *                         {@link #LOCALITY_LOW}, the share of the generator's cross-referable references
 *                         (a book's author, a loan's item) that stay inside their partition; {@code null}
 *                         for a model the generator's locality does not apply to
 * @param sessionHistory   H, the distinct partitions the session touched before its checkpoint (heap
 *                         breakdown), or {@code null}
 * @param applicationHeld  R, the objects the application keeps references to across evictions (heap
 *                         breakdown), or {@code null}
 * @param heapSeries       which heap the fork runs at: {@link #HEAP_EQUAL}, the one heap every mode runs at,
 *                         or {@link #HEAP_LARGE}, the monolith series at a heap large enough to complete
 * @param accessMode       how the workload reaches the model (spec §11, §12.4): {@link #PLAIN}, directly, or
 *                         {@link #EMF_TRANSACTION}, in an EMF Transaction editing domain, its reads in read
 *                         transactions and its edits as commands, in every mode
 * @param warmup           unrecorded iterations before the measured ones, inside each fork
 * @param iterations       recorded iterations inside each fork
 * @param params           scenario-specific parameters (sorted, so encoding is canonical)
 */
public record Configuration(String experiment, String mode, long modelSizeObjects, String granularity,
                            Integer evictionBudget, String evictionBudgetUnit, String hubPolicy, Integer objectsPerPartition,
                            String implementation, Integer workingSet, String changeKind,
                            String accessDistribution, String locality, Integer sessionHistory,
                            Integer applicationHeld, String heapSeries, String accessMode, int warmup,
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

    /** Reads drawn uniformly. */
    public static final String UNIFORM = "uniform";
    /** Reads drawn from a Zipf distribution over a seeded ranking. */
    public static final String ZIPF = "zipf";
    public static final List<String> DISTRIBUTIONS = List.of(UNIFORM, ZIPF);

    /** 95% of cross-referable references inside their partition (cross-partition probability 0.05). */
    public static final String LOCALITY_HIGH = "high";
    /** 80% inside (probability 0.2, the generator's default). */
    public static final String LOCALITY_MEDIUM = "medium";
    /** 50% inside (probability 0.5). */
    public static final String LOCALITY_LOW = "low";
    public static final List<String> LOCALITIES = List.of(LOCALITY_HIGH, LOCALITY_MEDIUM, LOCALITY_LOW);

    /** The one heap every mode runs at. */
    public static final String HEAP_EQUAL = "equal";
    /** The monolith series at a heap large enough to complete, labelled as such. */
    public static final String HEAP_LARGE = "large";
    public static final List<String> HEAP_SERIES = List.of(HEAP_EQUAL, HEAP_LARGE);

    /** The workload reaches the model directly, as plain EMF code does. */
    public static final String PLAIN = "plain";
    /**
     * The workload runs in an EMF Transaction editing domain over the model's resource set: reads in read
     * transactions, edits as commands on the domain's command stack. Needs {@code -Pemf-transaction}.
     */
    public static final String EMF_TRANSACTION = "emf_transaction";
    public static final List<String> ACCESS_MODES = List.of(PLAIN, EMF_TRANSACTION);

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
        if (accessDistribution != null && !DISTRIBUTIONS.contains(accessDistribution)) {
            throw new IllegalArgumentException("access distribution must be one of " + DISTRIBUTIONS + ": "
                    + accessDistribution);
        }
        if (locality != null && !LOCALITIES.contains(locality)) {
            throw new IllegalArgumentException("locality must be one of " + LOCALITIES + ": " + locality);
        }
        if (!ACCESS_MODES.contains(accessMode)) {
            throw new IllegalArgumentException("access mode must be one of " + ACCESS_MODES + ": " + accessMode);
        }
        if (!HEAP_SERIES.contains(heapSeries)) {
            throw new IllegalArgumentException("heap series must be one of " + HEAP_SERIES + ": " + heapSeries);
        }
    }

    /**
     * A configuration without an access distribution or locality, at the equal heap, with plain access: the
     * shape every configuration had before those columns existed.
     */
    public Configuration(String experiment, String mode, long modelSizeObjects, String granularity,
                         Integer evictionBudget, String evictionBudgetUnit, String hubPolicy,
                         Integer objectsPerPartition, String implementation, Integer workingSet, String changeKind,
                         int warmup, int iterations, Map<String, String> params) {
        this(experiment, mode, modelSizeObjects, granularity, evictionBudget, evictionBudgetUnit, hubPolicy,
                objectsPerPartition, implementation, workingSet, changeKind, null, null, null, null, HEAP_EQUAL,
                PLAIN, warmup, iterations, params);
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
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet, changeKind,
                accessDistribution, locality, sessionHistory, applicationHeld, heapSeries, accessMode,
                newWarmup == null ? warmup : newWarmup, newIterations == null ? iterations : newIterations, params);
    }

    /** The same point with scenario parameter {@code key} set to {@code value}. */
    public Configuration withParam(String key, String value) {
        Map<String, String> newParams = new TreeMap<>(params);
        newParams.put(key, value);
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet, changeKind,
                accessDistribution, locality, sessionHistory, applicationHeld, heapSeries, accessMode, warmup, iterations, newParams);
    }

    /** The same point with its model objects of {@code newImplementation}. */
    public Configuration withImplementation(String newImplementation) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, newImplementation, workingSet, changeKind,
                accessDistribution, locality, sessionHistory, applicationHeld, heapSeries, accessMode, warmup, iterations, params);
    }

    /** The same point with working set {@code w}. */
    public Configuration withWorkingSet(Integer w) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, w, changeKind,
                accessDistribution, locality, sessionHistory, applicationHeld, heapSeries, accessMode, warmup, iterations, params);
    }

    /** The same point with change kind {@code kind}. */
    public Configuration withChangeKind(String kind) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet, kind,
                accessDistribution, locality, sessionHistory, applicationHeld, heapSeries, accessMode, warmup, iterations, params);
    }

    /** The same point with reads drawn from {@code distribution}. */
    public Configuration withAccessDistribution(String distribution) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet, changeKind,
                distribution, locality, sessionHistory, applicationHeld, heapSeries, accessMode, warmup, iterations, params);
    }

    /** The same point on a model of reference locality {@code newLocality}. */
    public Configuration withLocality(String newLocality) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet, changeKind,
                accessDistribution, newLocality, sessionHistory, applicationHeld, heapSeries, accessMode, warmup, iterations, params);
    }

    /** The same point with session history {@code h} and {@code r} objects held by the application. */
    public Configuration withHistoryAndHeld(Integer h, Integer r) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet, changeKind,
                accessDistribution, locality, h, r, heapSeries, accessMode, warmup, iterations, params);
    }

    /** The same point with the workload reaching the model by {@code mode} ({@link #ACCESS_MODES}). */
    public Configuration withAccessMode(String mode) {
        return new Configuration(experiment, this.mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet, changeKind,
                accessDistribution, locality, sessionHistory, applicationHeld, heapSeries, mode, warmup, iterations,
                params);
    }

    /** Whether the workload runs in an EMF Transaction editing domain. */
    public boolean transactional() {
        return EMF_TRANSACTION.equals(accessMode);
    }

    /** The same point at heap series {@code series}. */
    public Configuration withHeapSeries(String series) {
        return new Configuration(experiment, mode, modelSizeObjects, granularity, evictionBudget,
                evictionBudgetUnit, hubPolicy, objectsPerPartition, implementation, workingSet, changeKind,
                accessDistribution, locality, sessionHistory, applicationHeld, series, accessMode, warmup, iterations, params);
    }

    /**
     * The scenario parameter that names a configuration's <em>variant</em>: a dimension of the scenario's own cells
     * that has no column of its own, such as the exhaustive sequences' storage and access strategy. It is written
     * to the {@code variant} column of every result file, so cells that differ only in it stay apart.
     */
    public static final String VARIANT_PARAM = "variant";

    /**
     * The scenario parameter holding k, the branches {@code update-save} changes before a save, written to the
     * {@code changes} column of every result file.
     */
    public static final String CHANGES_PARAM = "changes";

    /**
     * The scenario parameter holding {@code update-save}'s session type, {@code cold_open} or {@code build_session},
     * written to the {@code session} column.
     */
    public static final String SESSION_PARAM = "session";

    /** k ({@link #CHANGES_PARAM}), or {@code null} for the scenarios that change nothing. */
    public Integer changes() {
        return optionalInt(params.get(CHANGES_PARAM));
    }

    /** The session type ({@link #SESSION_PARAM}), or {@code null} for the scenarios that have none. */
    public String session() {
        return params.get(SESSION_PARAM);
    }

    /** This configuration's variant ({@link #VARIANT_PARAM}), or {@code null}: most scenarios have none. */
    public String variant() {
        return params.get(VARIANT_PARAM);
    }

    /**
     * The bookkeepings a Tessera cell can run under: the Java maps, or the EMF model, Tessera's default since ADR 0016.
     * A cell runs under the maps unless {@code --bookkeeping emf} asks for the model, so that a run's unlabelled Tessera
     * rows mean the same as in every run before it.
     */
    public static final List<String> BOOKKEEPINGS = List.of("map", "emf");

    /**
     * The variant of a Tessera cell whose manager keeps its bookkeeping in the EMF model of ADR 0015
     * ({@code -Dtessera.bookkeeping=emf}) rather than the maps. A cell under the maps has no variant, as before.
     */
    public static final String EMF_BOOKKEEPING = "emf_bookkeeping";

    /** Whether this configuration's Tessera manager keeps its bookkeeping in the EMF model. */
    public boolean emfBookkeeping() {
        return variantTokens().contains(EMF_BOOKKEEPING);
    }

    /**
     * The formats a Tessera cell's sidecars can be stored in (ADR 0017, step 2): {@code .properties}, as before 2.0, or
     * the stored sidecar model as XMI, 2.0's. A cell's sidecars are {@code .properties} unless {@code --sidecars} asks
     * for XMI, so that a run's unlabelled Tessera rows mean the same as before.
     */
    public static final List<String> SIDECAR_FORMATS = List.of("properties", "xmi");

    /** The suffix of the variant token that names a sidecar format other than {@code .properties}: {@code xmi_sidecars}. */
    public static final String SIDECARS_SUFFIX = "_sidecars";

    /**
     * The format this configuration's Tessera store keeps its sidecars in ({@code -Dtessera.sidecars}): its variant's
     * {@code <format>_sidecars} token, or {@code properties}.
     */
    public String sidecars() {
        for (String token : variantTokens()) {
            if (token.endsWith(SIDECARS_SUFFIX)) {
                return token.substring(0, token.length() - SIDECARS_SUFFIX.length());
            }
        }
        return "properties";
    }

    /**
     * The variant's tokens: a Tessera cell's variant names each dimension it differs in from the defaults, its
     * bookkeeping and its sidecar format, joined by {@code +}, as {@code emf_bookkeeping+xmi_sidecars}.
     */
    public List<String> variantTokens() {
        String variant = variant();
        return variant == null || variant.isEmpty() ? List.of() : List.of(variant.split("\\+"));
    }

    /** This configuration with {@code token} added to its variant ({@link #variantTokens}). */
    public Configuration withVariantToken(String token) {
        String variant = variant();
        return withParam(VARIANT_PARAM, variant == null || variant.isEmpty() ? token : variant + "+" + token);
    }

    /** A short human-readable name for logs and failure rows. */
    public String label() {
        return experiment + "/" + mode + "/" + modelSizeObjects + "/" + granularity
                + (objectsPerPartition == null ? "" : "/s=" + objectsPerPartition)
                + (evictionBudget == null ? "" : "/budget=" + evictionBudget + (BYTES.equals(evictionBudgetUnit) ? "B" : ""))
                + (workingSet == null ? "" : "/W=" + workingSet) + (changeKind == null ? "" : "/change=" + changeKind)
                + (changes() == null ? "" : "/k=" + changes()) + (session() == null ? "" : "/" + session())
                + (accessDistribution == null ? "" : "/" + accessDistribution)
                + (locality == null ? "" : "/locality=" + locality)
                + (sessionHistory == null ? "" : "/H=" + sessionHistory)
                + (applicationHeld == null ? "" : "/R=" + applicationHeld)
                + (variant() == null ? "" : "/" + variant())
                + "/hub=" + hubPolicy + "/" + implementation + (HEAP_LARGE.equals(heapSeries) ? "/large-heap" : "")
                + (transactional() ? "/" + accessMode : "");
    }

    /**
     * Identifies the prepared model on disk: everything except how often and at which heap it is
     * measured, how many forks measure it, how its reads are drawn, whether the workload runs in an
     * EMF Transaction editing domain, how Tessera keeps its bookkeeping, and what an update changes and in which
     * session. So a monolith's two heap series, a read workload's two access distributions, the two access modes, the
     * two bookkeepings and every change of {@code update-save} share one prepared model. The sidecar format stays in
     * the key: it is how the prepared store is written.
     */
    public String cacheKey() {
        Map<String, String> fields = fields();
        fields.remove("warmup");
        fields.remove("iterations");
        fields.remove("heap");
        fields.remove("access");
        fields.remove("access_mode");
        fields.remove("p." + ExperimentRunner.FORKS_PARAM);
        fields.remove("change");
        fields.remove("p." + CHANGES_PARAM);
        fields.remove("p." + SESSION_PARAM);
        if (emfBookkeeping()) {
            List<String> stored = variantTokens().stream().filter(t -> !t.equals(EMF_BOOKKEEPING)).toList();
            if (stored.isEmpty()) {
                fields.remove("p." + VARIANT_PARAM);
            } else {
                fields.put("p." + VARIANT_PARAM, String.join("+", stored));
            }
        }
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
                emptyToNull(fields.get("change")), emptyToNull(fields.get("access")),
                emptyToNull(fields.get("locality")), optionalInt(fields.get("h")), optionalInt(fields.get("r")),
                fields.get("heap"), fields.getOrDefault("access_mode", PLAIN),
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

    /** The configuration as its named fields, the experiment's parameters as {@code p.}name: what a run filters on. */
    Map<String, String> fields() {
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
        fields.put("access", cell(accessDistribution));
        fields.put("locality", cell(locality));
        fields.put("h", cell(sessionHistory));
        fields.put("r", cell(applicationHeld));
        fields.put("heap", heapSeries);
        fields.put("access_mode", accessMode);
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
