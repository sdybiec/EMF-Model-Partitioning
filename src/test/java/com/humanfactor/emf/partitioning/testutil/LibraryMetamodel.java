// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.testutil;

import org.eclipse.emf.ecore.EAnnotation;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;

import com.humanfactor.emf.partitioning.strategy.PartitioningAnnotations;

/**
 * A small dynamic EMF metamodel used as a reference fixture across tests,
 * mirroring the spec's §4 example:
 *
 * <pre>
 *   Library --branches⬥frag--&gt; Branch --shelves--&gt; Shelf --books--&gt; Book
 *                              Branch --catalog⬥frag--&gt; Catalog
 *                              Book --relatedBooks (cross-ref)--&gt; Book
 * </pre>
 *
 * Built programmatically (no generated code) so tests have real {@code EReference}
 * instances to designate as fragmenting.
 */
public final class LibraryMetamodel {

    private static final EcoreFactory F = EcoreFactory.eINSTANCE;

    public final EPackage pkg;
    public final EClass library;
    public final EClass branch;
    public final EClass shelf;
    public final EClass book;
    public final EClass catalog;

    /** Containment, Library→Branch — intended fragmenting boundary. */
    public final EReference branches;
    /** Containment, Branch→Shelf — intra-partition. */
    public final EReference shelves;
    /** Containment, Branch→Catalog — intended fragmenting boundary. */
    public final EReference catalogRef;
    /** Containment, Shelf→Book — intra-partition. */
    public final EReference books;
    /** Non-containment cross-reference, Book→Book. */
    public final EReference relatedBooks;

    public LibraryMetamodel() {
        pkg = F.createEPackage();
        pkg.setName("library");
        pkg.setNsPrefix("lib");
        pkg.setNsURI("http://humanfactor.com/example/library");

        library = eClass("Library");
        branch = eClass("Branch");
        shelf = eClass("Shelf");
        book = eClass("Book");
        catalog = eClass("Catalog");

        addName(branch);
        addName(book);

        branches = containment("branches", library, branch);
        shelves = containment("shelves", branch, shelf);
        catalogRef = containment("catalog", branch, catalog);
        books = containment("books", shelf, book);
        relatedBooks = crossReference("relatedBooks", book, book);
    }

    /** Create an instance of one of this metamodel's classes. */
    public org.eclipse.emf.ecore.EObject create(EClass eClass) {
        return pkg.getEFactoryInstance().create(eClass);
    }

    /** Set the {@code name} attribute (present on Branch and Book). */
    public void setName(org.eclipse.emf.ecore.EObject object, String value) {
        object.eSet(object.eClass().getEStructuralFeature("name"), value);
    }

    /** Get the {@code name} attribute (present on Branch and Book). */
    public String getName(org.eclipse.emf.ecore.EObject object) {
        return (String) object.eGet(object.eClass().getEStructuralFeature("name"));
    }

    /** Add {@code child} to a many-valued reference of {@code owner}. */
    @SuppressWarnings("unchecked")
    public void add(org.eclipse.emf.ecore.EObject owner, EReference reference,
                    org.eclipse.emf.ecore.EObject child) {
        ((java.util.List<org.eclipse.emf.ecore.EObject>) owner.eGet(reference)).add(child);
    }

    /** The live list of a many-valued reference of {@code owner}. */
    @SuppressWarnings("unchecked")
    public java.util.List<org.eclipse.emf.ecore.EObject> many(org.eclipse.emf.ecore.EObject owner,
                                                             EReference reference) {
        return (java.util.List<org.eclipse.emf.ecore.EObject>) owner.eGet(reference);
    }

    /** Add the fragmenting {@code EAnnotation} (spec §4.1) to a containment reference. */
    public void annotateFragmenting(EReference containmentReference) {
        EAnnotation annotation = F.createEAnnotation();
        annotation.setSource(PartitioningAnnotations.SOURCE);
        annotation.getDetails().put(PartitioningAnnotations.KEY_FRAGMENTS, "true");
        containmentReference.getEAnnotations().add(annotation);
    }

    private EClass eClass(String name) {
        EClass c = F.createEClass();
        c.setName(name);
        pkg.getEClassifiers().add(c);
        return c;
    }

    private void addName(EClass owner) {
        EAttribute attr = F.createEAttribute();
        attr.setName("name");
        attr.setEType(EcorePackage.Literals.ESTRING);
        owner.getEStructuralFeatures().add(attr);
    }

    private EReference containment(String name, EClass owner, EClass type) {
        return reference(name, owner, type, true);
    }

    private EReference crossReference(String name, EClass owner, EClass type) {
        return reference(name, owner, type, false);
    }

    private EReference reference(String name, EClass owner, EClass type, boolean containment) {
        EReference ref = F.createEReference();
        ref.setName(name);
        ref.setEType(type);
        ref.setContainment(containment);
        ref.setUpperBound(-1);
        owner.getEStructuralFeatures().add(ref);
        return ref;
    }
}
