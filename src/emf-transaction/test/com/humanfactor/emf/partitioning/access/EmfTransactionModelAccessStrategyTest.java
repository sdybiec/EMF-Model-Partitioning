// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.maintenance.DeltaKind;
import com.humanfactor.emf.partitioning.maintenance.PartitionDelta;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Runs the EMF Transaction access strategy end to end (spec §11): a write executes
 * inside a transaction, a read returns a result from a read transaction, and the
 * change source delivers the transaction's batched deltas at commit.
 *
 * <p>Compiled and run only under the {@code emf-transaction} Maven profile.
 */
class EmfTransactionModelAccessStrategyTest {

    @Test
    void writeInTransactionEmitsBatchedDeltasAndReadReturnsResult() {
        LibraryMetamodel mm = new LibraryMetamodel();
        ResourceSet resourceSet = new ResourceSetImpl();
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap()
                .put("*", new XMIResourceFactoryImpl());
        resourceSet.getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);

        // Set up the model before wrapping the resource set in an editing domain,
        // so no transaction is needed for the initial attach.
        Resource resource = resourceSet.createResource(URI.createURI("mem:/library.xmi"));
        EObject library = mm.create(mm.library);
        resource.getContents().add(library);

        EmfTransactionModelAccessStrategy access =
                EmfTransactionModelAccessStrategy.over(resourceSet);
        assertEquals(AccessMode.EMF_TRANSACTION, access.mode());

        List<PartitionDelta> deltas = new CopyOnWriteArrayList<>();
        access.changeSource().subscribe(deltas::add);

        EObject branch = mm.create(mm.branch);
        mm.setName(branch, "A");

        // Structural mutation must run inside a write transaction.
        access.write(() -> mm.add(library, mm.branches, branch));

        // Reads run inside a read transaction.
        int branchCount = access.read(() -> ((List<?>) library.eGet(mm.branches)).size());
        assertEquals(1, branchCount, "write committed inside the transaction");

        // The post-commit listener delivered the batched delta for the added branch.
        assertTrue(
                deltas.stream().anyMatch(d -> d.kind() == DeltaKind.CONTAINMENT_ADD && d.object() == branch),
                "batched change source emitted the containment-add delta (§11.3)");
    }
}
