// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.data;

import java.util.List;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.resource.ResourceSet;

import com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage;
import com.humanfactor.emf.partitioning.workload.ExtendedLibraryMetamodel;

/**
 * Handles on the extended-library metamodel for {@link ExtendedLibraryGenerator}, over either of its
 * two implementations (docs/research/experiment-plan.md, "Model generator", object implementation):
 *
 * <ul>
 *   <li>{@link #dynamic()}: {@code extlibrary.ecore} loaded at run time, so every object is a
 *       {@code DynamicEObjectImpl} that keeps its features in a settings array. This is what
 *       {@link com.humanfactor.emf.partitioning.workload.LibraryDataGenerator} uses.</li>
 *   <li>{@link #generated()}: the {@code examples.extlib} classes generated from the same
 *       {@code .ecore} (with {@code containmentProxies="true"}), which keep features in Java fields.</li>
 * </ul>
 *
 * The two differ in memory per object, which is why the plan measures both. Everything is looked up by
 * name, so the generator's code is the same for both.
 */
public final class LibraryMetamodel {

    /** Which implementation a model's objects use; recorded with every experiment. */
    public enum Implementation {
        DYNAMIC, GENERATED
    }

    public final Implementation implementation;
    public final EPackage pkg;
    public final EClass library;
    public final EClass writer;
    public final EClass book;
    public final EClass borrower;
    public final EClass loan;
    public final EReference branches;
    public final EReference writers;
    public final EReference books;
    public final EReference borrowers;
    public final EReference loans;
    public final EReference bookAuthor;
    public final EReference writerBooks;
    public final EReference loanItem;
    public final EReference loanBorrower;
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

    /** The metamodel loaded from {@code extlibrary.ecore}, the same package {@code LibraryDataGenerator} uses. */
    public static LibraryMetamodel dynamic() {
        return new LibraryMetamodel(Implementation.DYNAMIC, new ExtendedLibraryMetamodel().pkg);
    }

    /** The generated {@code examples.extlib} package. */
    public static LibraryMetamodel generated() {
        return new LibraryMetamodel(Implementation.GENERATED, ExtlibPackage.eINSTANCE);
    }

    /** Handles over an already-loaded package, e.g. an {@link ExtendedLibraryMetamodel}'s. */
    public static LibraryMetamodel of(Implementation implementation, EPackage pkg) {
        return new LibraryMetamodel(implementation, pkg);
    }

    private LibraryMetamodel(Implementation implementation, EPackage pkg) {
        this.implementation = implementation;
        this.pkg = pkg;
        library = eClass("Library");
        writer = eClass("Writer");
        book = eClass("Book");
        borrower = eClass("Borrower");
        loan = eClass("Loan");
        branches = reference(library, "branches");
        writers = reference(library, "writers");
        books = reference(library, "books");
        borrowers = reference(library, "borrowers");
        loans = reference(library, "loans");
        bookAuthor = reference(book, "author");
        writerBooks = reference(writer, "books");
        loanItem = reference(loan, "item");
        loanBorrower = reference(loan, "borrower");
        libraryName = attribute(library, "name");
        writerName = attribute(writer, "name");
        bookTitle = attribute(book, "title");
        bookPages = attribute(book, "pages");
        bookCopies = attribute(book, "copies");
        bookCategory = attribute(book, "category");
        personFirstName = attribute(borrower, "firstName");
        personLastName = attribute(borrower, "lastName");
        loanCheckoutDate = attribute(loan, "checkoutDate");
        loanDueDate = attribute(loan, "dueDate");
        loanReturned = attribute(loan, "returned");
    }

    /** Register this package in {@code resourceSet}'s package registry. */
    public void registerIn(ResourceSet resourceSet) {
        resourceSet.getPackageRegistry().put(pkg.getNsURI(), pkg);
    }

    public EObject create(EClass eClass) {
        return pkg.getEFactoryInstance().create(eClass);
    }

    public void set(EObject object, EStructuralFeature feature, Object value) {
        object.eSet(feature, value);
    }

    @SuppressWarnings("unchecked")
    public List<EObject> many(EObject object, EReference reference) {
        return (List<EObject>) object.eGet(reference);
    }

    public void add(EObject owner, EReference reference, EObject child) {
        many(owner, reference).add(child);
    }

    /** The {@code BookCategory} literal at {@code index}, as the right kind of value for this implementation. */
    public Object category(int index) {
        EEnum type = (EEnum) bookCategory.getEType();
        return type.getELiterals().get(index).getInstance();
    }

    public int categoryCount() {
        return ((EEnum) bookCategory.getEType()).getELiterals().size();
    }

    private EClass eClass(String name) {
        if (pkg.getEClassifier(name) instanceof EClass c) {
            return c;
        }
        throw new IllegalStateException("extlibrary is missing EClass " + name);
    }

    private static EReference reference(EClass owner, String name) {
        return (EReference) feature(owner, name);
    }

    private static EAttribute attribute(EClass owner, String name) {
        return (EAttribute) feature(owner, name);
    }

    private static EStructuralFeature feature(EClass owner, String name) {
        EStructuralFeature f = owner.getEStructuralFeature(name);
        if (f == null) {
            throw new IllegalStateException(owner.getName() + " is missing feature " + name);
        }
        return f;
    }
}
