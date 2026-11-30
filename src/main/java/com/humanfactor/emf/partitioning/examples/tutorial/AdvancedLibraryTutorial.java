// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.examples.tutorial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.examples.extlib.Book;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage;
import com.humanfactor.emf.partitioning.examples.extlib.Library;
import com.humanfactor.emf.partitioning.examples.extlib.Writer;
import com.humanfactor.emf.partitioning.observability.PartitionStat;
import com.humanfactor.emf.partitioning.observability.PartitioningStatistics;
import com.humanfactor.emf.partitioning.observability.StatisticsReport;
import com.humanfactor.emf.partitioning.store.CountingS3Api;
import com.humanfactor.emf.partitioning.store.InMemoryS3Api;
import com.humanfactor.emf.partitioning.store.S3PartitionStore;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * Part 2 of the developer tutorial (see {@code docs/tutorial.md}) — the advanced capabilities, each
 * a runnable, tested chapter driven against the generated extended-library model: run over a remote
 * object store, stay correct under concurrent edits, traverse the whole model within a memory
 * budget, observe and tune, split/merge partitions live, and re-partition at a different granularity
 * while measuring the trade-off. Every {@code chapter…} method returns a small result the companion
 * test asserts, so the prose cannot drift from the code.
 */
public final class AdvancedLibraryTutorial {

    private AdvancedLibraryTutorial() {
    }

    // The "// snippet:" comments mark the code docs/tutorial.md shows (tools/mkdocs/snippets.py).

    // --- Chapter 5: run over a remote object store (S3) --------------------------------------

    public record S3Result(int partitionFiles, long storeRequests, String bookTitleReadBack) {
    }

    /**
     * The <em>same</em> partitioning code runs over an S3 object store instead of the filesystem —
     * only the base URI and one {@code installStore(...)} change. Here an in-memory S3 stands in for
     * AWS (no credentials), and a counting decorator meters the requests.
     */
    public static S3Result chapterS3ObjectStore() {
        // snippet:start s3
        CountingS3Api s3 = new CountingS3Api(new InMemoryS3Api("library"));
        URI base = URI.createURI("s3://library/catalog");
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.installStore(new S3PartitionStore(s3));                 // <-- the only backend wiring
        register(manager);   // the package and the strategy, exactly as in Part 1
        // snippet:end s3

        Partition root = partition(manager, base, 5, 4);
        int partitionFiles = manager.partitions().size();

        // Cold read from the object store: drop everything but the root, then navigate.
        evictAllExcept(manager, root);
        Library system = (Library) root.root();
        Book book = system.getBranches().get(2).getBooks().get(0);     // loads branch 2's object from S3
        String title = book.getTitle();

        return new S3Result(partitionFiles, s3.total(), title);
    }

    // --- Chapter 6: stay correct under concurrent edits --------------------------------------

    public record ConcurrencyResult(boolean conflictDetected, boolean retrySucceeded, String finalTitle) {
    }

    /**
     * Two managers share one store (two "hosts"). Both edit the same partition; the second save
     * loses the optimistic compare-and-set and gets a {@link ConflictException}. Re-reading the
     * fresh state and re-applying the edit then succeeds — no lost update.
     */
    public static ConcurrencyResult chapterOptimisticConcurrency() {
        InMemoryS3Api shared = new InMemoryS3Api("library");
        URI base = URI.createURI("s3://library/catalog");

        DefaultPartitionManager hostA = new DefaultPartitionManager(base);
        hostA.installStore(new S3PartitionStore(shared));
        register(hostA);
        Partition root = partition(hostA, base, 3, 3);

        DefaultPartitionManager hostB = new DefaultPartitionManager(base);
        hostB.installStore(new S3PartitionStore(shared));
        register(hostB);
        // snippet:start concurrency
        // Two managers over one store = two hosts. Host B attaches the same model by id and gets its
        // own object graph — that independent view (systemB) is what races against host A.
        Partition rootB = hostB.attachModel(root.id());
        Library systemB = (Library) rootB.root();
        // Host B reads branch 1 now — this is the version its later save is checked against.
        Library branchB = systemB.getBranches().get(1);
        branchB.getBooks().get(0).getTitle();

        // Host A edits the same book and saves — wins, advancing that partition's ETag.
        Library systemA = (Library) root.root();
        systemA.getBranches().get(1).getBooks().get(0).setTitle("A-edit");
        hostA.save();

        // Host B edits its now-stale copy and saves — loses the CAS.
        branchB.getBooks().get(0).setTitle("B-edit");
        boolean conflictDetected = false;                    // snippet:hide
        boolean retrySucceeded = false;                      // snippet:hide
        try {
            hostB.save();
        } catch (ConflictException conflict) {
            conflictDetected = true;                         // snippet:hide
            // Refresh just the contended partition from the store, re-apply on the fresh state, save.
            hostB.refresh(hostB.partitionOf(branchB));
            systemB.getBranches().get(1).getBooks().get(0).setTitle("B-edit");
            hostB.save();                                    // now succeeds — no lost update
            retrySucceeded = true;                           // snippet:hide
        }
        // snippet:end concurrency

        // Confirm the winning value is durable and readable by a third cold reader.
        DefaultPartitionManager reader = new DefaultPartitionManager(base);
        reader.installStore(new S3PartitionStore(shared));
        register(reader);
        Library systemR = (Library) reader.attachModel(root.id()).root();
        String finalTitle = systemR.getBranches().get(1).getBooks().get(0).getTitle();

        return new ConcurrencyResult(conflictDetected, retrySucceeded, finalTitle);
    }

    // --- Chapter 7: bounded whole-model traversal -------------------------------------------

    public record TraversalResult(int booksVisited, int authorsResolved, long peakResident, int budget) {
    }

    /**
     * Visit every book in the model — following each book's cross-partition {@code author} — while a
     * small eviction budget keeps the resident set bounded. Whole-model work at bounded memory.
     */
    public static TraversalResult chapterBoundedTraversal(Path dir) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        register(manager);
        Partition root = partition(manager, base, 8, 5);

        int books = 0;
        int authors = 0;
        long peakResident = 0;
        // No pin needed: the model's root is auto-protected while the model is in use, so the
        // navigation hub stays resident through the traversal (see setProtectRoots).
        // snippet:start traversal
        int budget = 2;
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(budget);
        manager.installEviction(eviction);  // the in-use model root is auto-protected — no manual pin

        Library system = (Library) root.root();
        for (Library branch : system.getBranches()) {
            for (Book book : branch.getBooks()) {
                Writer author = book.getAuthor();      // cross-partition, resolves on demand
                // snippet:hide:start (the test's bookkeeping)
                books++;
                if (author != null && !author.eIsProxy()) {
                    authors++;
                }
                peakResident = Math.max(peakResident, resident(manager));
                // snippet:hide:end
            }
        }
        // visits all 40 books (and resolves all 40 cross-partition authors) with peak resident = 2
        // snippet:end traversal
        return new TraversalResult(books, authors, peakResident, budget);
    }

    // --- Chapter 8: observe & tune -----------------------------------------------------------

    public record ObservabilityResult(int partitionCount, double cacheHitRatio, long totalFileBytes,
                                      String largestPartitionId, String reportText) {
    }

    /**
     * After some cold reads, {@link DefaultPartitionManager#statistics()} gives a load-safe snapshot
     * — cache-hit ratio, on-disk bytes, and per-partition rows — and {@link StatisticsReport} renders
     * it with advisory tuning hints. This is how you find the granularity sweet spot in practice.
     */
    public static ObservabilityResult chapterObservability(Path dir) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        register(manager);
        Partition root = partition(manager, base, 6, 5);

        // Generate some access history: a couple of cold navigations (hits and misses).
        evictAllExcept(manager, root);
        Library system = (Library) root.root();
        system.getBranches().get(1).getBooks().get(0).getTitle();
        system.getBranches().get(1).getBooks().get(0).getAuthor().getName();

        // snippet:start observe
        PartitioningStatistics stats = manager.statistics();              // load-safe: forces no loads
        double hitRatio = stats.cacheHitRatio();     // fraction of boundary crossings served without a reload
        List<PartitionStat> splitCandidates = stats.largestPartitions(3);  // the largest partitions
        String report = StatisticsReport.text(stats);                      // summary + rankings + advice
        // snippet:end observe
        String largest = splitCandidates.isEmpty() ? "" : splitCandidates.get(0).id();
        return new ObservabilityResult(stats.partitionCount(), hitRatio, stats.totalFileBytes(), largest, report);
    }

    // --- Chapter 9: split & merge partitions live -------------------------------------------

    public record SplitMergeResult(int before, int afterSplit, int afterMerge, boolean stillConsistent) {
    }

    /**
     * Adjust the partitioning at runtime on a live model: promote one book into its own partition
     * (split), then inline it back (merge). Identity and cross-partition references survive both.
     */
    public static SplitMergeResult chapterLiveSplitMerge(Path dir) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        register(manager);
        Partition root = partition(manager, base, 4, 4);

        int before = manager.partitions().size();
        Library system = (Library) root.root();
        // snippet:start split-merge
        Book hotBook = system.getBranches().get(0).getBooks().get(0);
        Writer authorBefore = hotBook.getAuthor();

        Partition promoted = manager.promoteToPartition(hotBook);   // SPLIT: +1 partition
        manager.save();
        int afterSplit = manager.partitions().size();               // snippet:hide

        manager.inlinePartition(promoted);                          // MERGE: −1 partition
        manager.save();
        int afterMerge = manager.partitions().size();               // snippet:hide

        // The book's cross-partition author still resolves to the same live writer after both moves.
        boolean consistent = hotBook.getAuthor() == authorBefore && !hotBook.getAuthor().eIsProxy();
        // snippet:end split-merge
        return new SplitMergeResult(before, afterSplit, afterMerge, consistent);
    }

    // --- Chapter 10: re-partition at a different granularity, and benchmark ------------------

    public record GranularityBenchmark(int coarsePartitions, long coarseAvgBytes, int coarseColdLoads,
                                       int finePartitions, long fineAvgBytes, int fineColdLoads) {
    }

    /**
     * Changing the boundary set is an offline rebuild (spec §14.8): load the model whole and
     * re-partition with a new strategy. Here the same model is cut two ways — coarse (per branch) and
     * fine (per branch <b>and</b> per book) — and measured, showing the trade-off finer partitioning
     * makes: many more, smaller files, and more loads to reach the same object.
     */
    public static GranularityBenchmark chapterRepartitionAndBenchmark(Path dir) {
        // Coarse: fragment on branches only.
        Measured coarse = partitionAndMeasure(dir.resolve("coarse"), false);
        // Fine: fragment on branches AND books — each book becomes its own partition.
        Measured fine = partitionAndMeasure(dir.resolve("fine"), true);
        return new GranularityBenchmark(
                coarse.partitions, coarse.avgBytes, coarse.coldLoads,
                fine.partitions, fine.avgBytes, fine.coldLoads);
    }

    private record Measured(int partitions, long avgBytes, int coldLoads) {
    }

    private static Measured partitionAndMeasure(Path dir, boolean alsoFragmentBooks) {
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
        PartitioningStrategy.Builder strategy = PartitioningStrategy.newBuilder()
                .fragmentOn(ExtlibPackage.eINSTANCE.getLibrary_Branches());
        if (alsoFragmentBooks) {
            strategy.fragmentOn(ExtlibPackage.eINSTANCE.getLibrary_Books());
        }
        manager.setStrategy(strategy.build());

        Library system = SampleLibrary.build(5, 4);
        Resource monolith = manager.resourceSet().createResource(base.appendSegment("mono.xmi"));
        monolith.getContents().add(system);
        Partition root = manager.partition(monolith);

        PartitioningStatistics stats = manager.statistics();
        long avg = stats.partitionCount() == 0 ? 0 : stats.totalFileBytes() / stats.partitionCount();

        // Cold-load cost: partitions loaded to reach one book from a cold cache.
        evictAllExcept(manager, root);
        long before = resident(manager);
        ((Library) root.root()).getBranches().get(2).getBooks().get(0).getTitle();
        int coldLoads = (int) (resident(manager) - before);

        return new Measured(stats.partitionCount(), avg, coldLoads);
    }

    // --- shared helpers ----------------------------------------------------------------------

    private static void register(DefaultPartitionManager manager) {
        manager.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
        manager.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(ExtlibPackage.eINSTANCE.getLibrary_Branches())
                .build());
    }

    private static Partition partition(DefaultPartitionManager manager, URI base, int branches, int booksPerBranch) {
        Library system = SampleLibrary.build(branches, booksPerBranch);
        Resource monolith = manager.resourceSet().createResource(base.appendSegment("mono.xmi"));
        monolith.getContents().add(system);
        return manager.partition(monolith);
    }

    private static long resident(DefaultPartitionManager manager) {
        return manager.partitions().stream().filter(Partition::isLoaded).count();
    }

    private static void evictAllExcept(DefaultPartitionManager manager, Partition keep) {
        for (Partition p : manager.partitions()) {
            if (!p.id().equals(keep.id())) {
                p.resource().unload();
            }
        }
    }

    public static void main(String[] args) throws IOException {
        Path dir = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("advanced-tutorial");
        System.out.println("=== Tessera tutorial, Part 2: advanced ===");
        S3Result s3 = chapterS3ObjectStore();
        System.out.printf("  [S3] %d partitions over s3://, %d store requests, read '%s'%n",
                s3.partitionFiles(), s3.storeRequests(), s3.bookTitleReadBack());
        ConcurrencyResult c = chapterOptimisticConcurrency();
        System.out.printf("  [concurrency] conflict detected=%s, retry ok=%s, final='%s'%n",
                c.conflictDetected(), c.retrySucceeded(), c.finalTitle());
        TraversalResult t = chapterBoundedTraversal(dir.resolve("traversal"));
        System.out.printf("  [traversal] visited %d books / %d authors, peak resident %d (budget %d)%n",
                t.booksVisited(), t.authorsResolved(), t.peakResident(), t.budget());
        ObservabilityResult o = chapterObservability(dir.resolve("observability"));
        System.out.printf("  [observability] %d partitions, cache hit ratio %.2f, %d bytes on disk%n",
                o.partitionCount(), o.cacheHitRatio(), o.totalFileBytes());
        SplitMergeResult sm = chapterLiveSplitMerge(dir.resolve("splitmerge"));
        System.out.printf("  [split/merge] partitions %d → %d (split) → %d (merge), consistent=%s%n",
                sm.before(), sm.afterSplit(), sm.afterMerge(), sm.stillConsistent());
        GranularityBenchmark g = chapterRepartitionAndBenchmark(dir.resolve("granularity"));
        System.out.printf("  [granularity] coarse: %d parts, %d avg bytes, %d cold loads | "
                        + "fine: %d parts, %d avg bytes, %d cold loads%n",
                g.coarsePartitions(), g.coarseAvgBytes(), g.coarseColdLoads(),
                g.finePartitions(), g.fineAvgBytes(), g.fineColdLoads());
        System.out.println("=== Done ===");
    }
}
