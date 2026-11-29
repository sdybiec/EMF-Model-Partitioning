// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workload;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.store.CountingS3Api;
import com.humanfactor.emf.partitioning.store.InMemoryS3Api;
import com.humanfactor.emf.partitioning.store.S3PartitionStore;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.workload.LibraryDataGenerator.Config;
import com.humanfactor.emf.partitioning.workload.LibraryDataGenerator.GeneratedModel;
import com.humanfactor.emf.partitioning.workload.WorkloadDriver.Workload;

/**
 * End-to-end scalability / reliability / performance harness (spec §12): generate an
 * extended-library model at a given scale, partition it, drive a concurrent multi-host workload,
 * then verify correctness. Prints data size, workload latency/throughput, store request cost, and
 * the verification result.
 */
public final class WorkloadHarness {

    public record Result(LibraryDataGenerator.Stats data, int partitions,
                        WorkloadDriver.Result workload, LibraryVerifier.Report verification,
                        long storeRequests) {
    }

    private WorkloadHarness() {
    }

    public static void main(String[] args) {
        int scale = args.length > 0 ? Integer.parseInt(args[0]) : 40;
        Result result = runOverS3(scale, 8, 2_000, 1, /*hosts*/ 3);
        var w = result.workload();
        System.out.printf("data: %,d objects in %d branches (%,d cross-partition refs) → %d partitions%n",
                result.data().totalObjects(), result.data().branches(), result.data().crossPartitionRefs(),
                result.partitions());
        System.out.printf("workload: %,d ops in %,d ms = %,.0f ops/s, %,d conflicts, %,d errors%n",
                w.totalOps(), w.wallMillis(), w.throughputPerSec(), w.conflicts(), w.errors());
        System.out.printf("%-11s %8s %10s %10s %10s%n", "op", "count", "mean us", "p95 us", "p99 us");
        w.byOp().forEach((op, s) -> System.out.printf("%-11s %,8d %,10.0f %,10d %,10d%n",
                op, s.count(), s.meanMicros(), s.p95Micros(), s.p99Micros()));
        System.out.printf("cache hit ratio: %.1f%%   store requests: %,d%n",
                w.statistics().cacheHitRatio() * 100, result.storeRequests());
        System.out.printf("verification: %s (%,d books, %,d loans checked)%n",
                result.verification().ok() ? "OK" : "FAILED " + result.verification().issues(),
                result.verification().booksChecked(), result.verification().loansChecked());
    }

    /** Single-host run on the local filesystem. */
    public static Result runLocal(Path dir, int scale, int threads, int opsPerThread, long seed) {
        ExtendedLibraryMetamodel mm = new ExtendedLibraryMetamodel();
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager manager = manager(base, mm, null);

        Setup setup = partition(manager, mm, base, seed, scale);
        WorkloadDriver driver = new WorkloadDriver(mm, base, List.of(manager), setup.branchIds());
        WorkloadDriver.Result workload = driver.run(Workload.readHeavy(threads, opsPerThread, seed + 1));
        LibraryVerifier.Report report = new LibraryVerifier(mm, base).verify(manager, setup.branchIds());
        return new Result(setup.stats(), manager.partitions().size(), workload, report, 0);
    }

    /** Multi-host run over one (in-memory) S3 store — exercises cross-host CAS and lease paths. */
    public static Result runOverS3(int scale, int threads, int opsPerThread, long seed, int hosts) {
        ExtendedLibraryMetamodel mm = new ExtendedLibraryMetamodel();
        CountingS3Api s3 = new CountingS3Api(new InMemoryS3Api("bench"));
        URI base = URI.createURI("s3://bench/library");

        DefaultPartitionManager primary = manager(base, mm, s3);
        Setup setup = partition(primary, mm, base, seed, scale);

        List<DefaultPartitionManager> managers = new ArrayList<>();
        managers.add(primary);
        for (int h = 1; h < hosts; h++) {
            DefaultPartitionManager host = manager(base, mm, s3);
            host.attachModel(setup.rootId()); // adopt the model from the shared store
            managers.add(host);
        }

        WorkloadDriver driver = new WorkloadDriver(mm, base, managers, setup.branchIds());
        WorkloadDriver.Result workload = driver.run(Workload.readHeavy(threads, opsPerThread, seed + 1));
        LibraryVerifier.Report report = new LibraryVerifier(mm, base).verify(primary, setup.branchIds());
        return new Result(setup.stats(), primary.partitions().size(), workload, report, s3.total());
    }

    // --- setup helpers ------------------------------------------------------

    private record Setup(String rootId, List<String> branchIds, LibraryDataGenerator.Stats stats) {
    }

    private static DefaultPartitionManager manager(URI base, ExtendedLibraryMetamodel mm, CountingS3Api s3) {
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        if (s3 != null) {
            manager.installStore(new S3PartitionStore(s3));
        }
        mm.registerIn(manager.resourceSet());
        manager.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return manager;
    }

    private static Setup partition(DefaultPartitionManager manager, ExtendedLibraryMetamodel mm, URI base,
                                   long seed, int scale) {
        GeneratedModel model = new LibraryDataGenerator(mm).generate(Config.scale(seed, scale));
        Resource mono = manager.resourceSet().createResource(base.appendSegment("source.xmi"));
        mono.getContents().add(model.system());
        String rootId = manager.partition(mono).id();
        List<String> branchIds = manager.partitions().stream()
                .map(Partition::id)
                .filter(id -> !id.equals(rootId))
                .toList();
        return new Setup(rootId, branchIds, model.stats());
    }

    static Path tempDir() {
        try {
            return Files.createTempDirectory("workload");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
