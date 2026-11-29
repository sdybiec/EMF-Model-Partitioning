// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;

/** The extended-library metamodel loads from its {@code .ecore} and wires the opposites we rely on. */
class ExtendedLibraryMetamodelTest {

    private final ExtendedLibraryMetamodel mm = new ExtendedLibraryMetamodel();

    @Test
    void loadsCanonicalStructure() {
        assertEquals("http://www.eclipse.org/emf/examples/library/extlibrary/1.0.0", mm.pkg.getNsURI());
        assertNotNull(mm.library);
        assertTrue(mm.branches.isContainment(), "branches is a containment (fragmenting) boundary");
        assertSame(mm.library, mm.branches.getEType(), "branches is recursive (a Library of Libraries)");
        assertTrue(mm.bookAuthor.getEOpposite() == mm.writerBooks, "Book.author ↔ Writer.books opposite");
    }

    @Test
    void oppositesMaintainReferentialIntegrity() {
        EObject writer = mm.create(mm.writer);
        mm.set(writer, mm.writerName, "Ada");
        EObject book = mm.create(mm.book);
        mm.set(book, mm.bookTitle, "Notes");
        mm.set(book, mm.bookAuthor, writer); // setting author must populate writer.books via the opposite

        List<EObject> byAda = mm.many(writer, mm.writerBooks);
        assertEquals(List.of(book), byAda, "opposite reference kept consistent");

        EObject borrower = mm.create(mm.borrower);
        EObject loan = mm.create(mm.loan);
        mm.set(loan, mm.loanBorrower, borrower);
        assertEquals(List.of(loan), mm.many(borrower, mm.borrowerLoans), "Loan.borrower ↔ Borrower.loans");
    }
}
