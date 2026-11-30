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
import java.util.Map;
import java.util.TreeMap;

/**
 * One point of an experiment's design: what is measured (experiment, mode), on what (model size,
 * granularity, eviction budget, scenario parameters), and how often inside a fork (warmup and
 * measured iterations). Every measured row carries these columns, so a row is self-describing.
 *
 * @param experiment       the scenario's name, e.g. {@code cold-start}
 * @param mode             {@link #MONOLITH}, {@link #HAND_SPLIT} or {@link #TESSERA}
 * @param modelSizeObjects total model objects
 * @param granularity      partition granularity ({@code none} for the monolith)
 * @param evictionBudget   resident-partition budget, or {@code null} where no eviction applies
 * @param warmup           unrecorded iterations before the measured ones, inside each fork
 * @param iterations       recorded iterations inside each fork
 * @param params           scenario-specific parameters (sorted, so encoding is canonical)
 */
public record Configuration(String experiment, String mode, long modelSizeObjects, String granularity,
                            Integer evictionBudget, int warmup, int iterations, Map<String, String> params) {

    public static final String MONOLITH = "monolith";
    public static final String HAND_SPLIT = "hand-split";
    public static final String TESSERA = "tessera";

    public Configuration {
        params = Collections.unmodifiableMap(new TreeMap<>(params));
        if (warmup < 0 || iterations < 1) {
            throw new IllegalArgumentException("need warmup >= 0 and iterations >= 1");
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
                newWarmup == null ? warmup : newWarmup, newIterations == null ? iterations : newIterations, params);
    }

    /** A short human-readable name for logs and failure rows. */
    public String label() {
        return experiment + "/" + mode + "/" + modelSizeObjects + "/" + granularity
                + (evictionBudget == null ? "" : "/budget=" + evictionBudget);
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
        String budget = fields.get("budget");
        return new Configuration(fields.get("experiment"), fields.get("mode"), Long.parseLong(fields.get("size")),
                fields.get("granularity"), budget == null || budget.isEmpty() ? null : Integer.valueOf(budget),
                Integer.parseInt(fields.get("warmup")), Integer.parseInt(fields.get("iterations")), params);
    }

    private Map<String, String> fields() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("experiment", experiment);
        fields.put("mode", mode);
        fields.put("size", Long.toString(modelSizeObjects));
        fields.put("granularity", granularity);
        fields.put("budget", evictionBudget == null ? "" : evictionBudget.toString());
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
