// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.access.PlainModelAccessStrategy;
import com.humanfactor.emf.partitioning.testutil.EvictionNotificationScenario;
import com.humanfactor.emf.partitioning.testutil.EvictionNotificationScenario.Step;

/**
 * An adapter on a partition's resource is told of each eviction and reload by EMF's own
 * {@code Resource.RESOURCE__IS_LOADED} notification, under plain access (docs/research/proposal-eviction-events.md,
 * step 1). The EMF Transaction suite checks the same under that access mode.
 */
class EvictionNotificationTest {

    @TempDir
    Path tmp;

    @Test
    void anAdapterOnEachResourceIsToldOfEveryEvictionAndReload() {
        List<Step> steps = EvictionNotificationScenario.run(URI.createFileURI(tmp.toString()),
                resourceSet -> new PlainModelAccessStrategy(), manager -> Runnable::run);

        assertTrue(steps.stream().anyMatch(step -> step.expected().stream().anyMatch(e -> e.startsWith("unloaded"))),
                "the budget evicted branches, so there was something to be told");
        for (Step step : steps) {
            assertEquals(step.expected(), step.notified(), "reading branch " + step.branch());
        }
    }
}
