// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.transaction.TransactionalEditingDomain;
import org.eclipse.emf.transaction.util.TransactionUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.testutil.EvictionNotificationScenario;
import com.humanfactor.emf.partitioning.testutil.EvictionNotificationScenario.Step;

/**
 * Under EMF Transaction, with each read in a read transaction, an adapter on a partition's resource is told of each
 * eviction and reload by EMF's own {@code Resource.RESOURCE__IS_LOADED} notification, as it is under plain access
 * ({@code EvictionNotificationTest}; docs/research/proposal-eviction-events.md, step 1).
 */
class TransactionEvictionNotificationTest {

    @TempDir
    Path tmp;

    @Test
    void anAdapterOnEachResourceIsToldOfEveryEvictionAndReloadInReadTransactions() {
        List<Step> steps = EvictionNotificationScenario.run(URI.createFileURI(tmp.toString()),
                EmfTransactionModelAccessStrategy::over, TransactionEvictionNotificationTest::readTransaction);

        assertTrue(steps.stream().anyMatch(step -> step.expected().stream().anyMatch(e -> e.startsWith("unloaded"))),
                "the budget evicted branches, so there was something to be told");
        for (Step step : steps) {
            assertEquals(step.expected(), step.notified(), "reading branch " + step.branch());
        }
    }

    private static Consumer<Runnable> readTransaction(DefaultPartitionManager manager) {
        TransactionalEditingDomain domain = TransactionUtil.getEditingDomain(manager.resourceSet());
        return read -> {
            try {
                domain.runExclusive(read);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        };
    }
}
