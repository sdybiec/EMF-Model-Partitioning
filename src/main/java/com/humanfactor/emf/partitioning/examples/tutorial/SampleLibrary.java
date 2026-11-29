// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.examples.tutorial;

import com.humanfactor.emf.partitioning.examples.extlib.Book;
import com.humanfactor.emf.partitioning.examples.extlib.BookCategory;
import com.humanfactor.emf.partitioning.examples.extlib.Borrower;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibFactory;
import com.humanfactor.emf.partitioning.examples.extlib.Library;
import com.humanfactor.emf.partitioning.examples.extlib.Loan;
import com.humanfactor.emf.partitioning.examples.extlib.Writer;

/**
 * Builds a small, deterministic <em>typed</em> extended-library model for the tutorial
 * (see {@code docs/tutorial.md}) using the generated {@link ExtlibFactory} — ordinary EMF
 * with real getters/setters, no partitioning API in sight. That is the whole point: Tessera
 * partitions a plain EMF model without the domain code knowing.
 *
 * <p>The shape is chosen to show off partitioning: a system {@link Library} owns a number of
 * <b>branch</b> sub-libraries, and each branch is a self-contained aggregate (its own writers,
 * books, borrowers, loans). One book per branch is written by branch 0's "featured author", so
 * the model contains real <b>cross-partition references</b> (branch <i>i</i> → branch 0) for the
 * tutorial to navigate.
 */
public final class SampleLibrary {

    private static final ExtlibFactory FACTORY = ExtlibFactory.eINSTANCE;
    private static final BookCategory[] CATEGORIES = BookCategory.values();

    private SampleLibrary() {
    }

    /** A system library with {@code branches} branch sub-libraries, each with a small catalog. */
    public static Library build(int branches, int booksPerBranch) {
        Library system = FACTORY.createLibrary();
        system.setName("Metropolitan Library System");

        Writer featuredAuthor = null;
        for (int b = 0; b < branches; b++) {
            Library branch = FACTORY.createLibrary();
            branch.setName("Branch " + b);
            system.getBranches().add(branch); // sets branch.parentBranch via the EMF opposite

            Writer localAuthor = FACTORY.createWriter();
            localAuthor.setName("Author B" + b);
            branch.getWriters().add(localAuthor);
            if (featuredAuthor == null) {
                featuredAuthor = localAuthor; // branch 0's author, referenced across branches below
            }

            Borrower borrower = FACTORY.createBorrower();
            borrower.setFirstName("Pat");
            borrower.setLastName("Reader-" + b);
            branch.getBorrowers().add(borrower);

            for (int k = 0; k < booksPerBranch; k++) {
                Book book = FACTORY.createBook();
                book.setTitle("Book " + b + "." + k);
                book.setPages(120 + 10 * k);
                book.setCopies(1 + (k % 3));
                book.setCategory(CATEGORIES[(b + k) % CATEGORIES.length]);
                // Last book of each branch is by the featured author in branch 0 → cross-partition.
                book.setAuthor(k == booksPerBranch - 1 ? featuredAuthor : localAuthor);
                branch.getBooks().add(book);

                if (k == 0) {
                    Loan loan = FACTORY.createLoan();
                    loan.setCheckoutDate(1_700_000_000_000L + b);
                    loan.setDueDate(1_701_000_000_000L + b);
                    loan.setReturned(false);
                    loan.setItem(book);
                    loan.setBorrower(borrower);
                    branch.getLoans().add(loan);
                }
            }
        }
        return system;
    }
}
