// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.multitenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.testutil.OrgMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Category 7 — <b>metamodel heterogeneity</b>: many <em>different</em> domain
 * metamodels partitioned side by side in one manager (spec §10.5). Each metamodel
 * must fragment on its own boundary, coexist without cross-contamination, reload
 * correctly, and be removable independently.
 */
class HeterogeneousMetamodelTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel lib = new LibraryMetamodel();
    private final OrgMetamodel org = new OrgMetamodel();

    private DefaultPartitionManager newManager(URI base) {
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(lib.pkg.getNsURI(), lib.pkg);
        mgr.resourceSet().getPackageRegistry().put(org.pkg.getNsURI(), org.pkg);
        // One strategy fragments each metamodel on its own designated feature.
        mgr.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(lib.branches)
                .fragmentOn(org.departments)
                .build());
        return mgr;
    }

    @Test
    @SuppressWarnings("unchecked")
    void eachMetamodelFragmentsOnItsOwnBoundaryAndCoexists() {
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager mgr = newManager(base);

        // A Library model.
        Resource libMono = mgr.resourceSet().createResource(base.appendSegment("library.xmi"));
        EObject library = lib.create(lib.library);
        EObject branchA = lib.create(lib.branch);
        lib.setName(branchA, "A");
        EObject shelf = lib.create(lib.shelf);
        EObject book = lib.create(lib.book);
        lib.setName(book, "Alpha");
        lib.add(shelf, lib.books, book);
        lib.add(branchA, lib.shelves, shelf);
        lib.add(library, lib.branches, branchA);
        libMono.getContents().add(library);

        // An Org model in the SAME manager / ResourceSet.
        Resource orgMono = mgr.resourceSet().createResource(base.appendSegment("org.xmi"));
        EObject company = org.create(org.company);
        EObject dept = org.create(org.department);
        org.setName(dept, "Engineering");
        EObject team = org.create(org.team);
        EObject emp = org.create(org.employee);
        org.setName(emp, "Ada");
        org.add(team, org.employees, emp);
        org.add(dept, org.teams, team);
        org.add(company, org.departments, dept);
        orgMono.getContents().add(company);

        Partition libRoot = mgr.partition(libMono);
        Partition orgRoot = mgr.partition(orgMono);

        // Each fragmented on its own boundary: branch and department became partitions,
        // but their intra-partition children (shelf/book, team/employee) did not.
        assertNotSame(mgr.partitionOf(library), mgr.partitionOf(branchA), "Library fragmented on branches");
        assertSame(mgr.partitionOf(branchA), mgr.partitionOf(book), "shelf/book stay in the branch partition");
        assertNotSame(mgr.partitionOf(company), mgr.partitionOf(dept), "Org fragmented on departments");
        assertSame(mgr.partitionOf(dept), mgr.partitionOf(emp), "team/employee stay in the department partition");

        // The two models are different models with disjoint partitions.
        assertEquals(4, mgr.partitions().size(), "libRoot + branchA + orgRoot + department");
        assertNotSame(mgr.partitionOf(branchA), mgr.partitionOf(dept));

        // Reload cold in a fresh manager with both packages: navigate each metamodel.
        DefaultPartitionManager reloaded = newManager(base);
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);

        Resource reLib = reloaded.resourceSet().getResource(resolver.partitionResourceUri(libRoot.id()), true);
        EObject reLibrary = reLib.getContents().get(0);
        EObject reBranch = ((List<EObject>) reLibrary.eGet(lib.branches)).get(0);
        EObject reBook = ((List<EObject>) ((List<EObject>) reBranch.eGet(lib.shelves)).get(0).eGet(lib.books)).get(0);
        assertFalse(reBook.eIsProxy(), "library branch partition resolved on access");
        assertEquals("Alpha", lib.getName(reBook));

        Resource reOrg = reloaded.resourceSet().getResource(resolver.partitionResourceUri(orgRoot.id()), true);
        EObject reCompany = reOrg.getContents().get(0);
        EObject reDept = ((List<EObject>) reCompany.eGet(org.departments)).get(0);
        EObject reEmp = ((List<EObject>) ((List<EObject>) reDept.eGet(org.teams)).get(0).eGet(org.employees)).get(0);
        assertFalse(reEmp.eIsProxy(), "org department partition resolved on access");
        assertEquals("Ada", org.getName(reEmp));
        assertEquals("Engineering", org.getName(reDept));
    }

    @Test
    void deletingOneMetamodelsModelLeavesTheOtherIntact() {
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager mgr = newManager(base);

        Resource libMono = mgr.resourceSet().createResource(base.appendSegment("library.xmi"));
        EObject library = lib.create(lib.library);
        for (int i = 0; i < 3; i++) {
            EObject b = lib.create(lib.branch);
            lib.setName(b, "B" + i);
            lib.add(library, lib.branches, b);
        }
        libMono.getContents().add(library);

        Resource orgMono = mgr.resourceSet().createResource(base.appendSegment("org.xmi"));
        EObject company = org.create(org.company);
        for (int i = 0; i < 3; i++) {
            EObject d = org.create(org.department);
            org.setName(d, "D" + i);
            org.add(company, org.departments, d);
        }
        orgMono.getContents().add(company);

        Partition libRoot = mgr.partition(libMono);
        Partition orgRoot = mgr.partition(orgMono);
        assertEquals(8, mgr.partitions().size(), "2 roots + 3 branches + 3 departments");

        mgr.deleteModel(orgRoot);

        assertEquals(4, mgr.partitions().size(), "only the Library model remains");
        assertTrue(mgr.partitions().stream().allMatch(p -> mgr.partitionOf(library) != null),
                "library still managed");
        // Library still fully navigable and independently editable.
        EObject extra = lib.create(lib.branch);
        lib.setName(extra, "B3");
        lib.add(library, lib.branches, extra);
        mgr.save();
        assertEquals(5, mgr.modelPartitions(libRoot).size(), "library grew after the Org model was deleted");
    }
}
