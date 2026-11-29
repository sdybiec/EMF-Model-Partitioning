// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workload;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EObject;

/**
 * Generates realistic synthetic {@link ExtendedLibraryMetamodel extended-library} data (spec §12):
 * a system {@code Library} of branch sub-libraries, each stocked with books, writers, borrowers,
 * and loans. Deterministic from a seed, scaled by a factor, with <b>power-law skew</b> (hot books,
 * prolific authors, active patrons) and a <b>tunable cross-partition reference rate</b> (how often
 * a book's author or a loan's item lives in another partition) — the two properties that make the
 * data exercise the framework rather than hide its behaviour.
 */
public final class LibraryDataGenerator {

    /**
     * @param seed                      makes generation reproducible
     * @param branches                  number of branch sub-libraries (the fragmenting boundary)
     * @param systemWriters             shared authors held at the root (cross-partition when authored)
     * @param writersPerBranch          branch-local authors
     * @param booksPerBranch            books stocked per branch
     * @param borrowersPerBranch        patrons per branch
     * @param loansPerBranch            loans per branch
     * @param crossPartitionProbability chance a book's author / a loan's item is in another partition
     * @param skew                      power-law exponent (1 = uniform, higher = hotter head)
     */
    public record Config(long seed, int branches, int systemWriters, int writersPerBranch,
                         int booksPerBranch, int borrowersPerBranch, int loansPerBranch,
                         double crossPartitionProbability, double skew) {

        /** A balanced configuration scaled by {@code scaleFactor} (≈ scaleFactor × 120 objects). */
        public static Config scale(long seed, int scaleFactor) {
            int branches = Math.max(1, scaleFactor);
            return new Config(seed, branches, 20, 8, 40, 15, 25, 0.2, 1.6);
        }
    }

    /** What was produced. */
    public record Stats(int branches, int writers, int books, int borrowers, int loans,
                        int crossPartitionRefs, int totalObjects) {
    }

    /** The generated model root plus its statistics. */
    public record GeneratedModel(EObject system, Stats stats) {
    }

    private static final String[] FIRST = {"Ada", "Alan", "Grace", "Linus", "Edsger", "Barbara", "Ken",
            "Dennis", "Margaret", "John", "Donald", "Frances", "Tim", "Radia", "Leslie", "Vint"};
    private static final String[] LAST = {"Lovelace", "Turing", "Hopper", "Torvalds", "Dijkstra", "Liskov",
            "Thompson", "Ritchie", "Hamilton", "Backus", "Knuth", "Allen", "Berners-Lee", "Perlman", "Lamport"};
    private static final String[] ADJ = {"Distributed", "Concurrent", "Lazy", "Partitioned", "Persistent",
            "Reactive", "Immutable", "Elastic", "Federated", "Streaming", "Resilient", "Scalable"};
    private static final String[] NOUN = {"Systems", "Models", "Aggregates", "Graphs", "Resources", "Proxies",
            "Boundaries", "Transactions", "Caches", "Indexes", "Manifests", "Partitions"};

    private final ExtendedLibraryMetamodel mm;

    public LibraryDataGenerator(ExtendedLibraryMetamodel mm) {
        this.mm = mm;
    }

    public GeneratedModel generate(Config config) {
        Random rng = new Random(config.seed());
        int[] crossRefs = {0};
        int writers = 0;
        int books = 0;
        int borrowers = 0;
        int loans = 0;

        EObject system = mm.create(mm.library);
        mm.set(system, mm.libraryName, "Central System");

        List<EObject> systemWriters = new ArrayList<>();
        for (int i = 0; i < config.systemWriters(); i++, writers++) {
            systemWriters.add(makeWriter(system, rng));
        }

        List<List<EObject>> booksByBranch = new ArrayList<>();
        for (int b = 0; b < config.branches(); b++) {
            EObject branch = mm.create(mm.library);
            mm.set(branch, mm.libraryName, "Branch " + b);
            mm.add(system, mm.branches, branch);

            List<EObject> localWriters = new ArrayList<>();
            for (int i = 0; i < config.writersPerBranch(); i++, writers++) {
                localWriters.add(makeWriter(branch, rng));
            }

            List<EObject> branchBooks = new ArrayList<>();
            for (int i = 0; i < config.booksPerBranch(); i++, books++) {
                EObject book = mm.create(mm.book);
                mm.set(book, mm.bookTitle, ADJ[rng.nextInt(ADJ.length)] + " " + NOUN[rng.nextInt(NOUN.length)]);
                mm.set(book, mm.bookPages, 80 + rng.nextInt(800));
                mm.set(book, mm.bookCopies, 1 + rng.nextInt(5));
                mm.set(book, mm.bookCategory, category(rng));
                boolean crossAuthor = localWriters.isEmpty()
                        || rng.nextDouble() < config.crossPartitionProbability();
                EObject author = crossAuthor
                        ? skewedPick(systemWriters, rng, config.skew())
                        : skewedPick(localWriters, rng, config.skew());
                mm.set(book, mm.bookAuthor, author);
                if (crossAuthor) {
                    crossRefs[0]++; // author lives in the root partition, not this branch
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
                    crossRefs[0]++;
                }
                mm.add(branch, mm.loans, loan);
            }
        }

        int total = 1 + config.branches() + writers + books + borrowers + loans;
        return new GeneratedModel(system,
                new Stats(config.branches(), writers, books, borrowers, loans, crossRefs[0], total));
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

    private Object category(Random rng) {
        EEnum type = (EEnum) mm.bookCategory.getEType();
        return type.getELiterals().get(rng.nextInt(type.getELiterals().size())).getInstance();
    }
}
