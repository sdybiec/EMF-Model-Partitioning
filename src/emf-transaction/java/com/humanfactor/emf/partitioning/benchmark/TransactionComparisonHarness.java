package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * The §12.4 comparison: the same {@link DefaultPartitionManager} run under the
 * plain-EMF strategy and the EMF Transaction strategy, measuring migration time
 * and the cost of applying a batch of edits and re-partitioning at save. The plain
 * path maintains eagerly per notification; the transaction path batches per commit
 * and wraps each edit in a write transaction.
 *
 * <p>Compiled and run only under the {@code emf-transaction} Maven profile.
 */
public final class TransactionComparisonHarness {

    /** One comparison measurement. */
    public record Result(String mode, int objects, long migrateMillis, long editSaveMillis) {
        String toRow() {
            return String.format("%-14s %,10d %,12d %,14d", mode, objects, migrateMillis, editSaveMillis);
        }

        static String header() {
            return String.format("%-14s %10s %12s %14s", "mode", "objects", "migrate ms", "edit+save ms");
        }
    }

    private TransactionComparisonHarness() {
    }

    public static void main(String[] args) throws IOException {
        int branches = 200;
        int shelves = 4;
        int books = 10;
        int edits = 25;

        // Warm up, then measure.
        runPlain(freshDir(), branches, shelves, books, edits);
        runTransaction(freshDir(), branches, shelves, books, edits);

        System.out.println(Result.header());
        System.out.println(runPlain(freshDir(), branches, shelves, books, edits).toRow());
        System.out.println(runTransaction(freshDir(), branches, shelves, books, edits).toRow());
    }

    /** Plain strategy: edits applied directly, maintained eagerly. */
    public static Result runPlain(Path dir, int branches, int shelves, int books, int edits) {
        BenchmarkModel model = new BenchmarkModel();
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        prepare(mgr, model);

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
        EObject library = model.populate(mono, branches, shelves, books);

        long migrate = time(() -> mgr.partition(mono));
        long editSave = time(() -> {
            for (int i = 0; i < edits; i++) {
                BenchmarkModel.add(library, model.branches, model.create(model.branch));
            }
            mgr.save();
        });
        deleteTree(dir);
        return new Result("plain", model.objectCount(branches, shelves, books), migrate, editSave);
    }

    /** EMF Transaction strategy: model set-up and edits run inside write transactions. */
    public static Result runTransaction(Path dir, int branches, int shelves, int books, int edits) {
        BenchmarkModel model = new BenchmarkModel();
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager mgr =
                new DefaultPartitionManager(base, EmfTransactionModelAccessStrategy::over);
        prepare(mgr, model);

        Resource[] mono = new Resource[1];
        EObject[] library = new EObject[1];
        mgr.accessStrategy().write(() -> {
            mono[0] = mgr.resourceSet().createResource(base.appendSegment("source.xmi"));
            library[0] = model.populate(mono[0], branches, shelves, books);
        });

        long migrate = time(() -> mgr.partition(mono[0]));
        long editSave = time(() -> {
            for (int i = 0; i < edits; i++) {
                mgr.accessStrategy().write(() ->
                        BenchmarkModel.add(library[0], model.branches, model.create(model.branch)));
            }
            mgr.save();
        });
        deleteTree(dir);
        return new Result("transaction", model.objectCount(branches, shelves, books), migrate, editSave);
    }

    private static void prepare(DefaultPartitionManager mgr, BenchmarkModel model) {
        mgr.resourceSet().getPackageRegistry().put(model.pkg.getNsURI(), model.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(model.branches).build());
    }

    private static Path freshDir() {
        try {
            return Files.createTempDirectory("tessera-cmp");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static long time(Runnable action) {
        long start = System.nanoTime();
        action.run();
        return (System.nanoTime() - start) / 1_000_000L;
    }

    private static void deleteTree(Path dir) {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // best-effort
                }
            });
        } catch (IOException ignored) {
            // best-effort
        }
    }
}
