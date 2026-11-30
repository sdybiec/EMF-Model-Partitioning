// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.util.List;

import com.humanfactor.emf.partitioning.benchmark.ColdStartScenario;

/** Every scenario benchmark the runner knows, by name. Add a new scenario here. */
public final class Scenarios {

    private Scenarios() {
    }

    public static List<Scenario> all() {
        return List.of(new ColdStartScenario());
    }

    public static Scenario byName(String name) {
        return all().stream().filter(s -> s.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown experiment '" + name + "' (known: "
                        + all().stream().map(Scenario::name).toList() + ")"));
    }
}
