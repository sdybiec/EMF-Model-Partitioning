// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workload;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * A correctness oracle for the workload (spec §12): after (or during) a run it walks every branch
 * and checks the invariants that partitioning and concurrent editing must preserve — no dangling
 * cross-partition references, and consistent {@code author ↔ books} opposites. Turns the harness
 * from a stopwatch into a <b>reliability</b> test that catches corruption from a concurrency or
 * re-home bug.
 */
public final class LibraryVerifier {

    public record Report(int booksChecked, int loansChecked, List<String> issues) {
        public boolean ok() {
            return issues.isEmpty();
        }
    }

    private final ExtendedLibraryMetamodel mm;
    private final PartitionUriResolver resolver;

    public LibraryVerifier(ExtendedLibraryMetamodel mm, URI base) {
        this.mm = mm;
        this.resolver = new DefaultPartitionUriResolver(base);
    }

    public Report verify(DefaultPartitionManager host, List<String> branchIds) {
        List<String> issues = new ArrayList<>();
        int books = 0;
        int loans = 0;
        for (String branchId : branchIds) {
            EObject branch = host.resolve(resolver.proxyUri(branchId, branchId));
            for (EObject book : mm.many(branch, mm.books)) {
                books++;
                EObject author = (EObject) mm.get(book, mm.bookAuthor);
                if (author == null || author.eIsProxy()) {
                    issues.add("book '" + mm.get(book, mm.bookTitle) + "' has an unresolved author");
                } else if (!mm.many(author, mm.writerBooks).contains(book)) {
                    issues.add("author↔books opposite broken for '" + mm.get(book, mm.bookTitle) + "'");
                }
            }
            for (EObject loan : mm.many(branch, mm.loans)) {
                loans++;
                EObject item = (EObject) mm.get(loan, mm.loanItem);
                EObject borrower = (EObject) mm.get(loan, mm.loanBorrower);
                if (item == null || item.eIsProxy()) {
                    issues.add("loan in branch " + branchId + " has an unresolved item");
                }
                if (borrower == null || borrower.eIsProxy()) {
                    issues.add("loan in branch " + branchId + " has an unresolved borrower");
                }
            }
        }
        return new Report(books, loans, issues);
    }
}
