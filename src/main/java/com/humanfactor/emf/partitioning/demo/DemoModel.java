// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.demo;

import java.util.List;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;

/**
 * A small sample Library metamodel (Library → Branch → Shelf → Book, with a
 * Book→Book cross-reference), built dynamically for the demo.
 */
public final class DemoModel {

    private static final EcoreFactory F = EcoreFactory.eINSTANCE;

    public final EPackage pkg;
    public final EClass library;
    public final EClass branch;
    public final EClass shelf;
    public final EClass book;
    public final EReference branches;
    public final EReference shelves;
    public final EReference books;
    public final EReference relatedBooks;
    public final EAttribute name;

    public DemoModel() {
        pkg = F.createEPackage();
        pkg.setName("library");
        pkg.setNsPrefix("lib");
        pkg.setNsURI("http://humanfactor.com/demo/library");

        library = eClass("Library");
        branch = eClass("Branch");
        shelf = eClass("Shelf");
        book = eClass("Book");

        name = attribute("name", book);
        attributeOn("name", branch, name.getEType());

        branches = containment("branches", library, branch);
        shelves = containment("shelves", branch, shelf);
        books = containment("books", shelf, book);
        relatedBooks = crossReference("relatedBooks", book, book);
    }

    public EObject create(EClass eClass) {
        return pkg.getEFactoryInstance().create(eClass);
    }

    public void setName(EObject object, String value) {
        object.eSet(object.eClass().getEStructuralFeature("name"), value);
    }

    public String getName(EObject object) {
        return (String) object.eGet(object.eClass().getEStructuralFeature("name"));
    }

    @SuppressWarnings("unchecked")
    public void add(EObject owner, EReference reference, EObject child) {
        ((List<EObject>) owner.eGet(reference)).add(child);
    }

    private EClass eClass(String className) {
        EClass c = F.createEClass();
        c.setName(className);
        pkg.getEClassifiers().add(c);
        return c;
    }

    private EAttribute attribute(String attrName, EClass owner) {
        return attributeOn(attrName, owner, EcorePackage.Literals.ESTRING);
    }

    private EAttribute attributeOn(String attrName, EClass owner, org.eclipse.emf.ecore.EClassifier type) {
        EAttribute attr = F.createEAttribute();
        attr.setName(attrName);
        attr.setEType(type);
        owner.getEStructuralFeatures().add(attr);
        return attr;
    }

    private EReference containment(String refName, EClass owner, EClass type) {
        return reference(refName, owner, type, true);
    }

    private EReference crossReference(String refName, EClass owner, EClass type) {
        return reference(refName, owner, type, false);
    }

    private EReference reference(String refName, EClass owner, EClass type, boolean containment) {
        EReference ref = F.createEReference();
        ref.setName(refName);
        ref.setEType(type);
        ref.setContainment(containment);
        ref.setUpperBound(-1);
        owner.getEStructuralFeatures().add(ref);
        return ref;
    }
}
