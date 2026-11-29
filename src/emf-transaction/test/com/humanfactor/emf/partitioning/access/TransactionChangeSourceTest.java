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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.maintenance.DeltaKind;
import com.humanfactor.emf.partitioning.maintenance.DeltaSource;
import com.humanfactor.emf.partitioning.maintenance.PartitionDelta;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Suspend/resume behavior of the batched (EMF Transaction) change source (spec §6.1, §11.3).
 *
 * <p>The plain and transaction change sources must honor the same {@link DeltaSource#suspend()}
 * contract, or the framework's structural moves ({@code promoteToPartition}/{@code inlinePartition},
 * §14) would be fed back into maintenance under one strategy but not the other — breaking the
 * equivalence guarantee (§11.4) and re-opening the bulk-re-cut reconciliation hang. Because this
 * source delivers at the <em>post-commit</em> boundary, this also pins that the suspend bracket
 * (held across {@code access.write(...)}, exactly as the manager brackets a promote) still covers
 * the delta delivered synchronously during commit.
 *
 * <p>Compiled and run only under the {@code emf-transaction} Maven profile.
 */
class TransactionChangeSourceTest {

    private LibraryMetamodel mm;
    private EmfTransactionModelAccessStrategy access;
    private EObject library;
    private List<PartitionDelta> deltas;

    @BeforeEach
    void setUp() {
        mm = new LibraryMetamodel();
        ResourceSet resourceSet = new ResourceSetImpl();
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap()
                .put("*", new XMIResourceFactoryImpl());
        resourceSet.getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);

        Resource resource = resourceSet.createResource(URI.createURI("mem:/library.xmi"));
        library = mm.create(mm.library);
        resource.getContents().add(library);

        access = EmfTransactionModelAccessStrategy.over(resourceSet);
        deltas = new CopyOnWriteArrayList<>();
        access.changeSource().subscribe(deltas::add);
    }

    /** Add one branch inside a write transaction (the mutation the change source should observe). */
    private EObject addBranchInTransaction() {
        EObject branch = mm.create(mm.branch);
        access.write(() -> mm.add(library, mm.branches, branch));
        return branch;
    }

    @Test
    void emitsContainmentAddOnCommitWhenNotSuspended() {
        EObject branch = addBranchInTransaction();

        assertTrue(deltas.stream().anyMatch(
                d -> d.kind() == DeltaKind.CONTAINMENT_ADD && d.object() == branch),
                "an ordinary edit is delivered at commit");
    }

    @Test
    void suspendSuppressesEmissionAcrossTheCommitBoundary() {
        DeltaSource source = access.changeSource();

        source.suspend();
        addBranchInTransaction(); // commits (and fires the post-commit listener) while suspended
        source.resume();

        assertTrue(deltas.isEmpty(),
                "a framework-initiated move must emit no delta even though its transaction committed");
    }

    @Test
    void emissionResumesAfterResume() {
        DeltaSource source = access.changeSource();

        source.suspend();
        addBranchInTransaction();
        source.resume();
        assertEquals(0, deltas.size());

        EObject observed = addBranchInTransaction();
        assertTrue(deltas.stream().anyMatch(d -> d.object() == observed),
                "edits after resume() are observed again");
    }

    @Test
    void suspendIsNestingSafe() {
        DeltaSource source = access.changeSource();

        source.suspend();
        source.suspend(); // depth 2
        source.resume();  // depth 1 — still suspended
        addBranchInTransaction();
        assertTrue(deltas.isEmpty(), "one resume does not undo two suspends");

        source.resume(); // depth 0
        EObject observed = addBranchInTransaction();
        assertTrue(deltas.stream().anyMatch(d -> d.object() == observed),
                "emission resumes only when the suspend depth returns to zero");
    }
}
