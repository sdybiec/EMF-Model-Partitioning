// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.testutil;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;

/**
 * A second, structurally different dynamic metamodel (a distinct {@link EPackage}
 * with its own nsURI), used to prove Tessera partitions <em>heterogeneous</em>
 * models — many domain metamodels in one manager (spec §10.5):
 *
 * <pre>
 *   Company --departments⬥frag--&gt; Department --teams--&gt; Team --employees--&gt; Employee
 *                                  Employee --reportsTo (cross-ref)--&gt; Employee
 * </pre>
 *
 * Deliberately different from {@link LibraryMetamodel} in class names, nsURI, and
 * fragmenting feature, so a test can confirm the strategy fragments each metamodel
 * on its own boundary.
 */
public final class OrgMetamodel {

    private static final EcoreFactory F = EcoreFactory.eINSTANCE;

    public final EPackage pkg;
    public final EClass company;
    public final EClass department;
    public final EClass team;
    public final EClass employee;

    /** Containment, Company→Department — intended fragmenting boundary. */
    public final EReference departments;
    /** Containment, Department→Team — intra-partition. */
    public final EReference teams;
    /** Containment, Team→Employee — intra-partition. */
    public final EReference employees;
    /** Non-containment cross-reference, Employee→Employee. */
    public final EReference reportsTo;

    public OrgMetamodel() {
        pkg = F.createEPackage();
        pkg.setName("org");
        pkg.setNsPrefix("org");
        pkg.setNsURI("http://humanfactor.com/example/org");

        company = eClass("Company");
        department = eClass("Department");
        team = eClass("Team");
        employee = eClass("Employee");

        addName(department);
        addName(employee);

        departments = containment("departments", company, department);
        teams = containment("teams", department, team);
        employees = containment("employees", team, employee);
        reportsTo = crossReference("reportsTo", employee, employee);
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
        ((java.util.List<EObject>) owner.eGet(reference)).add(child);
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
