// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.util.List;

import com.humanfactor.emf.partitioning.benchmark.ColdRandomReadScenario;
import com.humanfactor.emf.partitioning.benchmark.ColdStartScenario;
import com.humanfactor.emf.partitioning.benchmark.EvictionBudgetScenario;
import com.humanfactor.emf.partitioning.benchmark.FanOutScenario;
import com.humanfactor.emf.partitioning.benchmark.FullTraversalScenario;
import com.humanfactor.emf.partitioning.benchmark.HeapBreakdownScenario;
import com.humanfactor.emf.partitioning.benchmark.PartitionSizeSweepScenario;
import com.humanfactor.emf.partitioning.benchmark.ReadMixScenario;
import com.humanfactor.emf.partitioning.benchmark.UpdateSaveScenario;
import com.humanfactor.emf.partitioning.benchmark.equivalence.EquivalenceScenario;
import com.humanfactor.emf.partitioning.benchmark.equivalence.ExhaustiveScenario;

/** Every scenario benchmark the runner knows, by name. Add a new scenario here. */
public final class Scenarios {

    private Scenarios() {
    }

    public static List<Scenario> all() {
        return List.of(new ColdStartScenario(), new ColdRandomReadScenario(), new PartitionSizeSweepScenario(),
                new EvictionBudgetScenario(), new ReadMixScenario(), new UpdateSaveScenario(),
                new FanOutScenario(), new FullTraversalScenario(),
                new HeapBreakdownScenario(), new EquivalenceScenario(), new ExhaustiveScenario());
    }

    public static Scenario byName(String name) {
        return all().stream().filter(s -> s.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown experiment '" + name + "' (known: "
                        + all().stream().map(Scenario::name).toList() + ")"));
    }
}
