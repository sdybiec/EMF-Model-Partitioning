// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workload;

import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.EcoreResourceFactoryImpl;

/**
 * The canonical <b>extended EMF Library</b> metamodel (spec §12 test data), loaded dynamically
 * from {@code extlibrary.ecore} on the classpath — authentic, no code generation. It carries a
 * deep containment hierarchy to fragment on ({@code Library.branches} is recursive — a system of
 * sub-libraries) and dense cross-references to resolve across partitions ({@code Book.author ↔
 * Writer.books}, {@code Loan.item → Book}, {@code Loan.borrower ↔ Borrower.loans}), plus a
 * {@code Loan} entity for checkout/return write workloads.
 *
 * <p>Typed handles to the classes and features the generator and workload driver need are exposed
 * as fields; helpers wrap dynamic {@code eGet}/{@code eSet}.
 */
public final class ExtendedLibraryMetamodel {

    public final EPackage pkg;

    public final EClass library;
    public final EClass writer;
    public final EClass book;
    public final EClass employee;
    public final EClass borrower;
    public final EClass loan;

    /** Containment {@code Library.branches} (recursive) — the primary fragmenting boundary. */
    public final EReference branches;
    public final EReference parentBranch;
    public final EReference writers;
    public final EReference books;
    public final EReference employees;
    public final EReference borrowers;
    public final EReference loans;

    public final EReference bookAuthor;   // Book.author ↔ Writer.books
    public final EReference writerBooks;
    public final EReference loanItem;      // Loan.item → Book
    public final EReference loanBorrower;  // Loan.borrower ↔ Borrower.loans
    public final EReference borrowerLoans;

    public final EAttribute libraryName;
    public final EAttribute writerName;
    public final EAttribute bookTitle;
    public final EAttribute bookPages;
    public final EAttribute bookCopies;
    public final EAttribute bookCategory;
    public final EAttribute personFirstName;
    public final EAttribute personLastName;
    public final EAttribute loanCheckoutDate;
    public final EAttribute loanDueDate;
    public final EAttribute loanReturned;

    public ExtendedLibraryMetamodel() {
        ResourceSet rs = new ResourceSetImpl();
        rs.getPackageRegistry().put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
        rs.getResourceFactoryRegistry().getExtensionToFactoryMap().put("ecore", new EcoreResourceFactoryImpl());
        java.net.URL url = ExtendedLibraryMetamodel.class.getResource("/extlibrary.ecore");
        if (url == null) {
            throw new IllegalStateException("extlibrary.ecore not found on the classpath");
        }
        Resource resource = rs.getResource(URI.createURI(url.toExternalForm()), true);
        this.pkg = (EPackage) resource.getContents().get(0);

        this.library = eClass("Library");
        this.writer = eClass("Writer");
        this.book = eClass("Book");
        this.employee = eClass("Employee");
        this.borrower = eClass("Borrower");
        this.loan = eClass("Loan");

        this.branches = ref(library, "branches");
        this.parentBranch = ref(library, "parentBranch");
        this.writers = ref(library, "writers");
        this.books = ref(library, "books");
        this.employees = ref(library, "employees");
        this.borrowers = ref(library, "borrowers");
        this.loans = ref(library, "loans");

        this.bookAuthor = ref(book, "author");
        this.writerBooks = ref(writer, "books");
        this.loanItem = ref(loan, "item");
        this.loanBorrower = ref(loan, "borrower");
        this.borrowerLoans = ref(borrower, "loans");

        this.libraryName = attr(library, "name");
        this.writerName = attr(writer, "name");
        this.bookTitle = attr(book, "title");
        this.bookPages = attr(book, "pages");
        this.bookCopies = attr(book, "copies");
        this.bookCategory = attr(book, "category");
        this.personFirstName = attr(borrower, "firstName");
        this.personLastName = attr(borrower, "lastName");
        this.loanCheckoutDate = attr(loan, "checkoutDate");
        this.loanDueDate = attr(loan, "dueDate");
        this.loanReturned = attr(loan, "returned");
    }

    /** Register this package in a {@code ResourceSet}'s package registry. */
    public void registerIn(ResourceSet resourceSet) {
        resourceSet.getPackageRegistry().put(pkg.getNsURI(), pkg);
    }

    public EObject create(EClass eClass) {
        return pkg.getEFactoryInstance().create(eClass);
    }

    public void set(EObject object, EStructuralFeature feature, Object value) {
        object.eSet(feature, value);
    }

    public Object get(EObject object, EStructuralFeature feature) {
        return object.eGet(feature);
    }

    @SuppressWarnings("unchecked")
    public List<EObject> many(EObject object, EReference reference) {
        return (List<EObject>) object.eGet(reference);
    }

    public void add(EObject owner, EReference reference, EObject child) {
        many(owner, reference).add(child);
    }

    private EClass eClass(String name) {
        EClass c = (EClass) pkg.getEClassifier(name);
        if (c == null) {
            throw new IllegalStateException("extlibrary is missing EClass " + name);
        }
        return c;
    }

    private static EReference ref(EClass owner, String name) {
        return (EReference) require(owner, name);
    }

    private static EAttribute attr(EClass owner, String name) {
        return (EAttribute) require(owner, name);
    }

    private static EStructuralFeature require(EClass owner, String name) {
        EStructuralFeature f = owner.getEStructuralFeature(name);
        if (f == null) {
            throw new IllegalStateException(owner.getName() + " is missing feature " + name);
        }
        return f;
    }
}
