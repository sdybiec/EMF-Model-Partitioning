// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * The manager exposes a cheap, load-safe statistics snapshot (spec §12) that a
 * report can render for tuning.
 */
class StatisticsTest {

    @TempDir
    Path tmp;

    @Test
    void snapshotReportsSizeResidencyAndResolveHitRatio() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < 4; i++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "B" + i);
            mm.add(library, mm.branches, branch);
        }
        mono.getContents().add(library);

        Partition root = mgr.partition(mono);

        PartitioningStatistics stats = mgr.statistics();
        assertEquals(5, stats.partitionCount(), "root + 4 branches");
        assertTrue(stats.totalFileBytes() > 0, "partitions persisted with size");
        assertTrue(stats.partitionsCreated() >= 5);
        // Snapshot did not force any loads: it is safe to call on a cold model.
        assertFalse(stats.partitions().isEmpty());

        // Cold, then resolve a branch by proxy URI -> a miss (reload).
        for (Partition p : mgr.partitions()) {
            if (!p.id().equals(root.id())) {
                p.resource().unload();
            }
        }
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        String branchId = mgr.partitions().stream()
                .filter(p -> !p.id().equals(root.id()))
                .findFirst().orElseThrow().id();
        mgr.resolve(resolver.proxyUri(branchId, branchId)); // miss
        mgr.resolve(resolver.proxyUri(branchId, branchId)); // hit (now resident)

        PartitioningStatistics after = mgr.statistics();
        assertEquals(2, after.resolves());
        assertEquals(1, after.resolveMisses());
        assertEquals(0.5, after.cacheHitRatio(), 0.001);

        String report = StatisticsReport.text(after);
        assertTrue(report.contains("cache hit ratio"), "report renders");
        assertTrue(StatisticsReport.html(after).contains("<table"), "html renders");
    }
}
