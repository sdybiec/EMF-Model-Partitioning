// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.impl.ENotificationImpl;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.transaction.impl.InternalTransactionalEditingDomain;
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

    /**
     * What the manager loads, unloads and resolves inside an application's read transaction is unrecorded: adapters
     * still get each notification as it is raised, but the read keeps none of them until it closes, as they would keep
     * each partition alive until then. Outside a transaction it just runs.
     */
    @Test
    void unrecordedNotificationsReachAdaptersButTheReadKeepsNone() {
        LibraryMetamodel mm = new LibraryMetamodel();
        ResourceSet resourceSet = new ResourceSetImpl();
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", new XMIResourceFactoryImpl());
        resourceSet.getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        Resource resource = resourceSet.createResource(URI.createURI("mem:/library.xmi"));
        EObject library = mm.create(mm.library);
        EObject branch = mm.create(mm.branch);
        mm.add(library, mm.branches, branch);
        resource.getContents().add(library);
        EmfTransactionModelAccessStrategy access = EmfTransactionModelAccessStrategy.over(resourceSet);
        InternalTransactionalEditingDomain domain = (InternalTransactionalEditingDomain) access.editingDomain();

        List<Notification> adapted = new ArrayList<>();
        library.eAdapters().add(new AdapterImpl() {
            @Override
            public void notifyChanged(Notification notification) {
                adapted.add(notification);
            }
        });
        // A resolve notification, as a list raises when it resolves a proxy: one a read transaction allows.
        Runnable resolve = () -> library.eNotify(new ENotificationImpl((InternalEObject) library, Notification.RESOLVE,
                mm.branches, branch, branch, 0));

        int[] kept = access.read(() -> {
            List<Notification> read = domain.getActiveTransaction().getNotifications();
            int before = read.size();
            access.unrecorded(resolve);
            int afterUnrecorded = read.size();
            resolve.run();
            return new int[] {afterUnrecorded - before, read.size() - afterUnrecorded};
        });
        assertEquals(2, adapted.size(), "the adapter got both");
        assertEquals(0, kept[0], "the read kept none of the unrecorded one");
        assertEquals(1, kept[1], "and kept the one raised in it, as EMF Transaction does");

        access.unrecorded(resolve); // no transaction: just runs
        assertEquals(3, adapted.size());
    }
}
