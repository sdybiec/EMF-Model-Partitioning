// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.xmi.XMLResource;

import com.humanfactor.emf.partitioning.workload.LibraryDataGenerator;

/**
 * The experiments' model generator (docs/research/experiment-plan.md, "Model generator"): an extension
 * of {@link LibraryDataGenerator} that keeps its model, seed handling and skew, and adds what the
 * experiments need to control.
 *
 * <ul>
 *   <li><b>Hub policy.</b> {@link HubPolicy#ROOT} keeps the shared writers in the root library, as
 *       today. Because {@code Writer.books} is the opposite of {@code Book.author}, those writers
 *       accumulate a reference to every cross-partition book, so the always-resident root partition grows
 *       with the model. {@link HubPolicy#SHARDED} gives every {@link Config#regionSize()} consecutive
 *       branches a <i>writer region</i> of their own, a library under the root's {@code branches}, so it
 *       is a partition, holding that region's shared writers. A branch's cross-partition authors come
 *       only from its region, so no partition's size depends on the number of branches.</li>
 *   <li><b>Cross-author target.</b> {@link CrossAuthorTarget#SHARED_WRITERS} (today) or
 *       {@link CrossAuthorTarget#OTHER_BRANCHES}: a cross-partition author is a local writer of an earlier
 *       branch, so cross-partition references (and their opposites) run branch to branch. Loans' items
 *       already do.</li>
 *   <li><b>Partition size.</b> {@link Config#withObjectsPerBranch} scales a branch's writers, books,
 *       borrowers and loans together to a target size, for the partition-size sweep (H3);
 *       {@link Config#forObjects} picks the branch count for a target model size.</li>
 *   <li><b>Object implementation.</b> Dynamic EMF or the generated {@code examples.extlib} classes, by
 *       the {@link LibraryMetamodel} passed in.</li>
 *   <li><b>Deterministic IDs.</b> {@link #assignIds} gives every object an {@code xmi:id} derived from the
 *       seed. Tessera keeps an object's existing ID when it partitions a model, so every mode and every
 *       fork carries the same IDs.</li>
 * </ul>
 *
 * <p>With {@link Config#defaults} it generates exactly what {@code LibraryDataGenerator} does for
 * {@code Config.scale(seed, branches)}: the same objects, values and references, from the same sequence
 * of random draws. {@code ExtendedLibraryGeneratorTest} proves that, and every extension is off in the
 * defaults.
 */
public final class ExtendedLibraryGenerator {

    /** Where the shared writers live. */
    public enum HubPolicy {
        /** All shared writers in the root library (today's model). */
        ROOT,
        /** A writer region (its own partition) per {@link Config#regionSize()} branches. */
        SHARDED
    }

    /** What a cross-partition {@code Book.author} points at. */
    public enum CrossAuthorTarget {
        /** A shared writer, in the root or the branch's region (today's model). */
        SHARED_WRITERS,
        /** A local writer of a random earlier branch; no shared writers are generated. */
        OTHER_BRANCHES
    }

    /**
     * Generation parameters. {@link #defaults} reproduces {@code LibraryDataGenerator.Config.scale}.
     *
     * @param sharedWriters     writers shared across branches: in the root ({@link HubPolicy#ROOT}) or in
     *                          each writer region ({@link HubPolicy#SHARDED}); unused with
     *                          {@link CrossAuthorTarget#OTHER_BRANCHES}
     * @param regionSize        branches per writer region, for {@link HubPolicy#SHARDED}
     */
    public record Config(long seed, int branches, int sharedWriters, int writersPerBranch, int booksPerBranch,
                         int borrowersPerBranch, int loansPerBranch, double crossPartitionProbability,
                         double skew, HubPolicy hubPolicy, int regionSize, CrossAuthorTarget crossAuthorTarget) {

        /** Today's per-branch mix: 8 writers, 40 books, 15 borrowers and 25 loans, plus the branch. */
        static final int DEFAULT_OBJECTS_PER_BRANCH = 89;

        public Config {
            if (branches < 1 || regionSize < 1 || writersPerBranch < 0 || booksPerBranch < 0
                    || borrowersPerBranch < 0 || loansPerBranch < 0 || sharedWriters < 0) {
                throw new IllegalArgumentException("counts must be non-negative, branches and regionSize at least 1");
            }
            if (crossPartitionProbability < 0 || crossPartitionProbability > 1 || skew < 1) {
                throw new IllegalArgumentException("need 0 <= crossPartitionProbability <= 1 and skew >= 1");
            }
            if (crossAuthorTarget == CrossAuthorTarget.SHARED_WRITERS && sharedWriters == 0 && booksPerBranch > 0) {
                throw new IllegalArgumentException("SHARED_WRITERS needs sharedWriters > 0");
            }
            if (crossAuthorTarget == CrossAuthorTarget.OTHER_BRANCHES && writersPerBranch == 0 && booksPerBranch > 0) {
                throw new IllegalArgumentException("OTHER_BRANCHES needs writersPerBranch > 0");
            }
            if (loansPerBranch > 0 && (borrowersPerBranch == 0 || booksPerBranch == 0)) {
                throw new IllegalArgumentException("loans need borrowers and books in their branch");
            }
        }

        /** Exactly {@code LibraryDataGenerator.Config.scale(seed, branches)}, with every extension off. */
        public static Config defaults(long seed, int branches) {
            return new Config(seed, Math.max(1, branches), 20, 8, 40, 15, 25, 0.2, 1.6,
                    HubPolicy.ROOT, 16, CrossAuthorTarget.SHARED_WRITERS);
        }

        /** The defaults with the branch count that brings the model closest to {@code targetObjects}. */
        public static Config forObjects(long seed, long targetObjects) {
            return defaults(seed, 1).withObjects(targetObjects);
        }

        /**
         * This configuration with the branch count that brings the model closest to {@code targetObjects}
         * (the smaller count on a tie). Exact for every hub policy: the object count grows with the branch
         * count, writer regions included, so a binary search finds it.
         */
        public Config withObjects(long targetObjects) {
            long low = 1;
            long high = 1;
            while (expectedObjects(high) < targetObjects && high < Integer.MAX_VALUE / 2) {
                high *= 2;
            }
            while (low < high) { // the fewest branches reaching the target
                long mid = (low + high) >>> 1;
                if (expectedObjects(mid) >= targetObjects) {
                    high = mid;
                } else {
                    low = mid + 1;
                }
            }
            long best = low > 1 && targetObjects - expectedObjects(low - 1) <= expectedObjects(low) - targetObjects
                    ? low - 1 : low;
            return withBranches((int) best);
        }

        public Config withBranches(int newBranches) {
            return new Config(seed, newBranches, sharedWriters, writersPerBranch, booksPerBranch, borrowersPerBranch,
                    loansPerBranch, crossPartitionProbability, skew, hubPolicy, regionSize, crossAuthorTarget);
        }

        public Config withHubPolicy(HubPolicy policy, int newRegionSize) {
            return new Config(seed, branches, sharedWriters, writersPerBranch, booksPerBranch, borrowersPerBranch,
                    loansPerBranch, crossPartitionProbability, skew, policy, newRegionSize, crossAuthorTarget);
        }

        public Config withCrossAuthorTarget(CrossAuthorTarget target) {
            return new Config(seed, branches, sharedWriters, writersPerBranch, booksPerBranch, borrowersPerBranch,
                    loansPerBranch, crossPartitionProbability, skew, hubPolicy, regionSize, target);
        }

        public Config withCrossPartitionProbability(double probability) {
            return new Config(seed, branches, sharedWriters, writersPerBranch, booksPerBranch, borrowersPerBranch,
                    loansPerBranch, probability, skew, hubPolicy, regionSize, crossAuthorTarget);
        }

        /**
         * This configuration with each branch at exactly {@code objects} objects (the branch library
         * included), its writers, books, borrowers and loans in today's proportions of 8 : 40 : 15 : 25.
         * The split is by largest remainder, so it sums exactly; writers, books and borrowers keep at
         * least one each, so the smallest branch is 4 objects.
         */
        public Config withObjectsPerBranch(int objects) {
            if (objects < 4) {
                throw new IllegalArgumentException("a branch needs at least 4 objects (itself, a writer, a book, a borrower)");
            }
            int[] weights = {8, 40, 15, 25}; // writers, books, borrowers, loans
            int[] minimums = {1, 1, 1, 0};  // a branch always has a writer, a book and a borrower
            int[] counts = split(objects - 1, weights);
            for (int kind = 0; kind < counts.length; kind++) {
                while (counts[kind] < minimums[kind]) {
                    counts[kind]++;
                    counts[largestAboveMinimum(counts, minimums)]--;
                }
            }
            return new Config(seed, branches, sharedWriters, counts[0], counts[1], counts[2], counts[3],
                    crossPartitionProbability, skew, hubPolicy, regionSize, crossAuthorTarget);
        }

        /** {@code total} split in proportion to {@code weights}, rounded by largest remainder. */
        private static int[] split(int total, int[] weights) {
            int sum = java.util.Arrays.stream(weights).sum();
            int[] counts = new int[weights.length];
            double[] remainders = new double[weights.length];
            int assigned = 0;
            for (int i = 0; i < weights.length; i++) {
                double exact = (double) total * weights[i] / sum;
                counts[i] = (int) Math.floor(exact);
                remainders[i] = exact - counts[i];
                assigned += counts[i];
            }
            for (int left = total - assigned; left > 0; left--) {
                int best = 0;
                for (int i = 1; i < weights.length; i++) {
                    if (remainders[i] > remainders[best]) {
                        best = i;
                    }
                }
                counts[best]++;
                remainders[best] = -1;
            }
            return counts;
        }

        /** The kind with the most objects that can still give one up without going below its minimum. */
        private static int largestAboveMinimum(int[] counts, int[] minimums) {
            int best = -1;
            for (int i = 0; i < counts.length; i++) {
                if (counts[i] > minimums[i] && (best < 0 || counts[i] > counts[best])) {
                    best = i;
                }
            }
            if (best < 0) {
                throw new IllegalStateException("too few objects to give every kind its minimum");
            }
            return best;
        }

        /** Objects in one branch partition: the branch library and its writers, books, borrowers and loans. */
        public int objectsPerBranch() {
            return 1 + writersPerBranch + booksPerBranch + borrowersPerBranch + loansPerBranch;
        }

        /** Writer regions this configuration generates. */
        public int regions() {
            return regionsFor(branches);
        }

        /** Total objects this configuration generates. */
        public long expectedObjects() {
            return expectedObjects(branches);
        }

        private int regionsFor(long branchCount) {
            boolean shared = crossAuthorTarget == CrossAuthorTarget.SHARED_WRITERS;
            return shared && hubPolicy == HubPolicy.SHARDED ? (int) ((branchCount + regionSize - 1) / regionSize) : 0;
        }

        private long expectedObjects(long branchCount) {
            boolean shared = crossAuthorTarget == CrossAuthorTarget.SHARED_WRITERS;
            long hub = !shared ? 0
                    : hubPolicy == HubPolicy.ROOT ? sharedWriters
                    : (long) regionsFor(branchCount) * (1 + sharedWriters);
            return 1 + hub + branchCount * objectsPerBranch();
        }
    }

    /** What was produced. {@code regions} counts writer regions, which are not in {@code branches}. */
    public record Stats(int branches, int regions, int writers, int books, int borrowers, int loans,
                        int crossPartitionRefs, int totalObjects) {
    }

    /**
     * The generated model: the root library, its real branches in order, and its writer regions (also
     * children of the root's {@code branches}, so partitions, but not branches a workload should pick).
     */
    public record GeneratedModel(EObject system, List<EObject> branches, List<EObject> regions, Stats stats) {
    }

    // Name pools: identical to LibraryDataGenerator's, as are their sizes, so default draws match.
    private static final String[] FIRST = {"Ada", "Alan", "Grace", "Linus", "Edsger", "Barbara", "Ken",
            "Dennis", "Margaret", "John", "Donald", "Frances", "Tim", "Radia", "Leslie", "Vint"};
    private static final String[] LAST = {"Lovelace", "Turing", "Hopper", "Torvalds", "Dijkstra", "Liskov",
            "Thompson", "Ritchie", "Hamilton", "Backus", "Knuth", "Allen", "Berners-Lee", "Perlman", "Lamport"};
    private static final String[] ADJ = {"Distributed", "Concurrent", "Lazy", "Partitioned", "Persistent",
            "Reactive", "Immutable", "Elastic", "Federated", "Streaming", "Resilient", "Scalable"};
    private static final String[] NOUN = {"Systems", "Models", "Aggregates", "Graphs", "Resources", "Proxies",
            "Boundaries", "Transactions", "Caches", "Indexes", "Manifests", "Partitions"};

    private final LibraryMetamodel mm;

    public ExtendedLibraryGenerator(LibraryMetamodel mm) {
        this.mm = mm;
    }

    public GeneratedModel generate(Config config) {
        // The sequence of draws on `rng` is LibraryDataGenerator's whenever the extensions are off: change
        // its order and the defaults stop reproducing today's model (ExtendedLibraryGeneratorTest).
        Random rng = new Random(config.seed());
        boolean sharedAuthors = config.crossAuthorTarget() == CrossAuthorTarget.SHARED_WRITERS;
        boolean sharded = sharedAuthors && config.hubPolicy() == HubPolicy.SHARDED;
        int crossRefs = 0;
        int writers = 0;
        int books = 0;
        int borrowers = 0;
        int loans = 0;

        EObject system = mm.create(mm.library);
        mm.set(system, mm.libraryName, "Central System");
        List<EObject> rootWriters = new ArrayList<>();
        if (sharedAuthors && !sharded) {
            for (int i = 0; i < config.sharedWriters(); i++, writers++) {
                rootWriters.add(makeWriter(system, rng));
            }
        }

        List<EObject> branchList = new ArrayList<>();
        List<EObject> regions = new ArrayList<>();
        List<EObject> regionWriters = List.of();
        List<List<EObject>> booksByBranch = new ArrayList<>();
        List<List<EObject>> writersByBranch = new ArrayList<>();
        for (int b = 0; b < config.branches(); b++) {
            if (sharded && b % config.regionSize() == 0) {
                EObject region = mm.create(mm.library);
                mm.set(region, mm.libraryName, "Writer region " + regions.size());
                mm.add(system, mm.branches, region);
                regions.add(region);
                regionWriters = new ArrayList<>();
                for (int i = 0; i < config.sharedWriters(); i++, writers++) {
                    regionWriters.add(makeWriter(region, rng));
                }
            }
            List<EObject> sharedPool = sharded ? regionWriters : rootWriters;

            EObject branch = mm.create(mm.library);
            mm.set(branch, mm.libraryName, "Branch " + b);
            mm.add(system, mm.branches, branch);
            branchList.add(branch);
            List<EObject> localWriters = new ArrayList<>();
            for (int i = 0; i < config.writersPerBranch(); i++, writers++) {
                localWriters.add(makeWriter(branch, rng));
            }
            writersByBranch.add(localWriters);

            List<EObject> branchBooks = new ArrayList<>();
            for (int i = 0; i < config.booksPerBranch(); i++, books++) {
                EObject book = mm.create(mm.book);
                mm.set(book, mm.bookTitle, ADJ[rng.nextInt(ADJ.length)] + " " + NOUN[rng.nextInt(NOUN.length)]);
                mm.set(book, mm.bookPages, 80 + rng.nextInt(800));
                mm.set(book, mm.bookCopies, 1 + rng.nextInt(5));
                mm.set(book, mm.bookCategory, mm.category(rng.nextInt(mm.categoryCount())));
                boolean crossAuthor = localWriters.isEmpty() || rng.nextDouble() < config.crossPartitionProbability();
                EObject author;
                if (!crossAuthor) {
                    author = skewedPick(localWriters, rng, config.skew());
                } else if (sharedAuthors) {
                    author = skewedPick(sharedPool, rng, config.skew());
                } else if (b > 0) {
                    author = skewedPick(writersByBranch.get(rng.nextInt(b)), rng, config.skew()); // branch to branch
                } else {
                    author = skewedPick(localWriters, rng, config.skew()); // no earlier branch yet
                    crossAuthor = false;
                }
                mm.set(book, mm.bookAuthor, author);
                if (crossAuthor) {
                    crossRefs++;
                }
                mm.add(branch, mm.books, book);
                branchBooks.add(book);
            }
            booksByBranch.add(branchBooks);

            List<EObject> branchBorrowers = new ArrayList<>();
            for (int i = 0; i < config.borrowersPerBranch(); i++, borrowers++) {
                EObject borrower = mm.create(mm.borrower);
                mm.set(borrower, mm.personFirstName, FIRST[rng.nextInt(FIRST.length)]);
                mm.set(borrower, mm.personLastName, LAST[rng.nextInt(LAST.length)]);
                mm.add(branch, mm.borrowers, borrower);
                branchBorrowers.add(borrower);
            }
            for (int i = 0; i < config.loansPerBranch(); i++, loans++) {
                EObject loan = mm.create(mm.loan);
                long checkout = 1_700_000_000_000L + rng.nextInt(1_000_000) * 1000L;
                mm.set(loan, mm.loanCheckoutDate, checkout);
                mm.set(loan, mm.loanDueDate, checkout + 21L * 24 * 3600 * 1000);
                mm.set(loan, mm.loanReturned, rng.nextBoolean());
                mm.set(loan, mm.loanBorrower, skewedPick(branchBorrowers, rng, config.skew()));
                boolean crossItem = b > 0 && rng.nextDouble() < config.crossPartitionProbability();
                EObject item = crossItem
                        ? skewedPick(booksByBranch.get(rng.nextInt(b)), rng, config.skew()) // inter-branch loan
                        : skewedPick(branchBooks, rng, config.skew());
                mm.set(loan, mm.loanItem, item);
                if (crossItem) {
                    crossRefs++;
                }
                mm.add(branch, mm.loans, loan);
            }
        }

        int total = 1 + config.branches() + regions.size() + writers + books + borrowers + loans;
        return new GeneratedModel(system, List.copyOf(branchList), List.copyOf(regions),
                new Stats(config.branches(), regions.size(), writers, books, borrowers, loans, crossRefs, total));
    }

    /**
     * Give every object under {@code resource}'s roots an {@code xmi:id} derived from {@code seed}, in
     * containment order: {@code o<seed in base 36>-<index in base 36>}. The same model and seed always get
     * the same IDs, so monolith, hand-split and Tessera runs, and every fork, agree on them. IDs contain
     * only {@code [0-9a-z-]}, which every partition naming scheme accepts.
     *
     * @return how many objects were given an ID
     */
    public static int assignIds(XMLResource resource, long seed) {
        String prefix = "o" + Long.toUnsignedString(seed, 36) + "-";
        int next = 0;
        for (EObject root : List.copyOf(resource.getContents())) {
            resource.setID(root, prefix + Integer.toString(next++, 36));
            for (var it = root.eAllContents(); it.hasNext(); ) {
                resource.setID(it.next(), prefix + Integer.toString(next++, 36));
            }
        }
        return next;
    }

    private EObject makeWriter(EObject owner, Random rng) {
        EObject writer = mm.create(mm.writer);
        mm.set(writer, mm.writerName, LAST[rng.nextInt(LAST.length)] + ", " + FIRST[rng.nextInt(FIRST.length)]);
        mm.add(owner, mm.writers, writer);
        return writer;
    }

    /** Power-law selection: with {@code skew > 1}, low indices (the "head") are hit far more often. */
    private static EObject skewedPick(List<EObject> pool, Random rng, double skew) {
        int index = (int) (pool.size() * Math.pow(rng.nextDouble(), skew));
        return pool.get(Math.min(index, pool.size() - 1));
    }
}
