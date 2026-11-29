// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;

/**
 * A synthetic Library metamodel and model generator for the benchmark
 * (Library → Branch → Shelf → Book), built dynamically so no code generation is
 * needed.
 */
final class BenchmarkModel {

    private static final EcoreFactory F = EcoreFactory.eINSTANCE;

    final EPackage pkg;
    final EClass library;
    final EClass branch;
    final EClass shelf;
    final EClass book;
    final EReference branches;
    final EReference shelves;
    final EReference books;
    final EReference relatedBooks;
    final EAttribute bookTitle;

    BenchmarkModel() {
        pkg = F.createEPackage();
        pkg.setName("library");
        pkg.setNsPrefix("lib");
        pkg.setNsURI("http://humanfactor.com/benchmark/library");

        library = eClass("Library");
        branch = eClass("Branch");
        shelf = eClass("Shelf");
        book = eClass("Book");

        branches = containment("branches", library, branch);
        shelves = containment("shelves", branch, shelf);
        books = containment("books", shelf, book);
        bookTitle = attribute("title", book);
        relatedBooks = crossReference("relatedBooks", book, book);
    }

    /** Populate {@code into} with a Library of the given dimensions; return the root. */
    EObject populate(Resource into, int branchCount, int shelvesPerBranch, int booksPerShelf) {
        EObject lib = create(library);
        for (int b = 0; b < branchCount; b++) {
            EObject aBranch = create(branch);
            add(lib, branches, aBranch);
            for (int s = 0; s < shelvesPerBranch; s++) {
                EObject aShelf = create(shelf);
                add(aBranch, shelves, aShelf);
                for (int k = 0; k < booksPerShelf; k++) {
                    EObject aBook = create(book);
                    aBook.eSet(bookTitle, "Title " + b + "." + s + "." + k);
                    add(aShelf, books, aBook);
                }
            }
        }
        into.getContents().add(lib);
        return lib;
    }

    int objectCount(int branchCount, int shelvesPerBranch, int booksPerShelf) {
        return 1 + branchCount * (1 + shelvesPerBranch * (1 + booksPerShelf));
    }

    private EClass eClass(String name) {
        EClass c = F.createEClass();
        c.setName(name);
        pkg.getEClassifiers().add(c);
        return c;
    }

    private EReference containment(String name, EClass owner, EClass type) {
        EReference ref = F.createEReference();
        ref.setName(name);
        ref.setEType(type);
        ref.setContainment(true);
        ref.setUpperBound(-1);
        owner.getEStructuralFeatures().add(ref);
        return ref;
    }

    private EReference crossReference(String name, EClass owner, EClass type) {
        EReference ref = F.createEReference();
        ref.setName(name);
        ref.setEType(type);
        ref.setContainment(false);
        ref.setUpperBound(-1);
        owner.getEStructuralFeatures().add(ref);
        return ref;
    }

    private EAttribute attribute(String name, EClass owner) {
        EAttribute attr = F.createEAttribute();
        attr.setName(name);
        attr.setEType(EcorePackage.Literals.ESTRING);
        owner.getEStructuralFeatures().add(attr);
        return attr;
    }

    EObject create(EClass eClass) {
        return pkg.getEFactoryInstance().create(eClass);
    }

    @SuppressWarnings("unchecked")
    static void add(EObject owner, EReference ref, EObject child) {
        ((java.util.List<EObject>) owner.eGet(ref)).add(child);
    }
}
