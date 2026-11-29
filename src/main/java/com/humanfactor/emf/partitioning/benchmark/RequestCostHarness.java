// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.store.CountingS3Api;
import com.humanfactor.emf.partitioning.store.InMemoryS3Api;
import com.humanfactor.emf.partitioning.store.S3PartitionStore;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Experiment #10 — request count &amp; cost on an object store (spec §13.5-5). Object stores are
 * request-priced and every proxy resolution can be a round-trip, so <b>finer partitions cost
 * more</b> to build and traverse. This runs the same model at two granularities over a metered
 * in-memory S3, reporting the store requests for the one-time build and for a cold full
 * traversal, plus an estimated dollar cost — the economics behind the "coarser aggregates"
 * argument (§13.5-1).
 */
public final class RequestCostHarness {

    // AWS S3 Standard (us-east-1) list price, USD per request.
    private static final double GET_USD = 0.4e-6;   // GET / HEAD: $0.40 per million
    private static final double PUT_USD = 5.0e-6;   // PUT / LIST: $5.00 per million

    public record Result(String granularity, int partitions,
                         long buildPuts, long buildHeads,
                         long traverseGets, long traverseHeads,
                         double traverseCostUsdPer1k) {

        String toRow() {
            return String.format("%-16s %,10d %,10d %,10d %,12d %,12d %,14.4f",
                    granularity, partitions, buildPuts, buildHeads, traverseGets, traverseHeads,
                    traverseCostUsdPer1k);
        }

        static String header() {
            return String.format("%-16s %10s %10s %10s %12s %12s %14s",
                    "granularity", "parts", "buildPUT", "buildHEAD", "travGET", "travHEAD", "$/1k travs");
        }
    }

    private RequestCostHarness() {
    }

    public static void main(String[] args) {
        int branches = 20;
        int shelves = 5;
        int books = 10;

        System.out.println(Result.header());
        System.out.println(run(new BenchmarkModel(), branches, shelves, books, false).toRow()); // coarse
        System.out.println(run(new BenchmarkModel(), branches, shelves, books, true).toRow());  // fine
    }

    /**
     * @param fragmentShelves also fragment on {@code shelves} (finer granularity) in addition to
     *                        {@code branches}
     */
    public static Result run(BenchmarkModel model, int branches, int shelves, int books, boolean fragmentShelves) {
        CountingS3Api s3 = new CountingS3Api(new InMemoryS3Api("bench"));
        URI base = URI.createURI("s3://bench/model");

        // --- build: partition the model to the object store, metering PUT/HEAD ---
        DefaultPartitionManager builder = managerOverStore(base, s3, model, fragmentShelves);
        Resource mono = builder.resourceSet().createResource(base.appendSegment("source.xmi"));
        model.populate(mono, branches, shelves, books);
        String rootId = builder.partition(mono).id();
        int partitions = builder.partitions().size();
        long buildPuts = s3.puts();
        long buildHeads = s3.heads();

        // --- cold full traversal: fresh manager, metering GET/HEAD to load every partition ---
        s3.reset();
        DefaultPartitionManager cold = managerOverStore(base, s3, model, fragmentShelves);
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        Resource rootResource = cold.resourceSet().getResource(resolver.partitionResourceUri(rootId), true);
        traverse(model, rootResource.getContents().get(0));
        long traverseGets = s3.gets();
        long traverseHeads = s3.heads();

        double perTraversal = traverseGets * GET_USD + traverseHeads * GET_USD;
        return new Result(fragmentShelves ? "branch+shelf" : "branch", partitions,
                buildPuts, buildHeads, traverseGets, traverseHeads, perTraversal * 1_000);
    }

    private static DefaultPartitionManager managerOverStore(URI base, CountingS3Api s3, BenchmarkModel model,
                                                            boolean fragmentShelves) {
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.installStore(new S3PartitionStore(s3));
        mgr.resourceSet().getPackageRegistry().put(model.pkg.getNsURI(), model.pkg);
        PartitioningStrategy.Builder strategy = PartitioningStrategy.newBuilder().fragmentOn(model.branches);
        if (fragmentShelves) {
            strategy.fragmentOn(model.shelves);
        }
        mgr.setStrategy(strategy.build());
        return mgr;
    }

    @SuppressWarnings("unchecked")
    private static void traverse(BenchmarkModel model, EObject library) {
        long sink = 0;
        for (EObject branch : (List<EObject>) library.eGet(model.branches)) {          // loads each branch partition
            for (EObject shelf : (List<EObject>) branch.eGet(model.shelves)) {          // loads each shelf partition (fine)
                for (EObject book : (List<EObject>) shelf.eGet(model.books)) {
                    sink += String.valueOf(book.eGet(model.bookTitle)).length();
                }
            }
        }
        if (sink < 0) {
            throw new IllegalStateException("unreachable");
        }
    }
}
