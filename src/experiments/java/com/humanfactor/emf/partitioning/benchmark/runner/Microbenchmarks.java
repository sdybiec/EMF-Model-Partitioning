// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * The microbenchmarks on the class path. Empty unless the build ran with {@code -Pjmh}, which adds
 * {@code src/jmh/java} and its {@code META-INF/services} registration.
 */
public final class Microbenchmarks {

    private Microbenchmarks() {
    }

    public static List<Microbenchmark> all() {
        List<Microbenchmark> found = new ArrayList<>();
        ServiceLoader.load(Microbenchmark.class, Microbenchmarks.class.getClassLoader()).forEach(found::add);
        found.sort(Comparator.comparing(Microbenchmark::name));
        return found;
    }

    public static Optional<Microbenchmark> find(String name) {
        return all().stream().filter(m -> m.name().equals(name)).findFirst();
    }

    public static Microbenchmark byName(String name) {
        return find(name).orElseThrow(() -> new IllegalArgumentException("unknown microbenchmark '" + name
                + "' (on the class path: " + all().stream().map(Microbenchmark::name).toList()
                + "; microbenchmarks need the jmh Maven profile)"));
    }
}
