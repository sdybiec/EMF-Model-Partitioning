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

    /**
     * Give {@code containment} a container reference as its opposite, named {@code name}, on the contained
     * class: as the extended library's {@code Library.branches} and {@code Library.parentBranch}. Call it
     * before creating instances. A partition loaded from disk then names its parent by {@code href}, and
     * linking an object into the containment notifies on the object as well as on its container.
     */
    public EReference addContainerReference(EReference containment, String name) {
        EReference container = F.createEReference();
        container.setName(name);
        container.setEType(containment.getEContainingClass());
        container.setEOpposite(containment);
        containment.setEOpposite(container);
        ((EClass) containment.getEType()).getEStructuralFeatures().add(container);
        return container;
    }

    /**
     * Add a pair of many-valued cross references between {@code owner} and {@code type}, each the other's
     * opposite, as the extended library's {@code Writer.books} and {@code Book.author}. Call it before creating
     * instances. Returns the reference on {@code owner}; its opposite is {@code getEOpposite()}.
     */
    public EReference addOppositeReferences(EClass owner, String name, EClass type, String oppositeName) {
        EReference forward = crossReference(name, owner, type);
        EReference backward = crossReference(oppositeName, type, owner);
        forward.setEOpposite(backward);
        backward.setEOpposite(forward);
        return forward;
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
