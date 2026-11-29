// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.maintenance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Direct unit tests for the strategy-neutral maintenance core (spec §6): how a normalized delta is
 * classified into pending new-roots / removals / reference-updates, and — critically — that draining
 * a pending set <b>clears</b> it so the next enforcement pass does not reprocess the same objects.
 */
class DefaultMaintenanceCoreTest {

    private LibraryMetamodel mm;
    private DefaultMaintenanceCore core;

    @BeforeEach
    void setUp() {
        mm = new LibraryMetamodel();
        PartitioningStrategy strategy = PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build();
        core = new DefaultMaintenanceCore(() -> strategy);
    }

    private PartitionDelta containmentAdd(EObject object, org.eclipse.emf.ecore.EReference feature) {
        return new PartitionDelta(DeltaKind.CONTAINMENT_ADD, object, feature, null);
    }

    // --- classification (§6.2) ------------------------------------------------------------------

    @Test
    void addUnderAFragmentingEdgeBecomesANewRootAndAReferenceUpdate() {
        EObject branch = mm.create(mm.branch);
        core.onDelta(containmentAdd(branch, mm.branches)); // branches is fragmenting

        assertEquals(List.of(branch), core.drainNewFragmentRoots(), "a fragmenting add is a new partition root");
        assertEquals(List.of(branch), core.drainReferenceUpdates(),
                "any add may be a reparent, so referrers may need proxy rewrites");
    }

    @Test
    void addUnderANonFragmentingEdgeIsAReferenceUpdateButNotANewRoot() {
        EObject shelf = mm.create(mm.shelf);
        core.onDelta(containmentAdd(shelf, mm.shelves)); // shelves is NOT fragmenting

        assertTrue(core.drainNewFragmentRoots().isEmpty(), "a non-fragmenting add creates no partition");
        assertEquals(List.of(shelf), core.drainReferenceUpdates(), "but it is still a possible reparent");
    }

    @Test
    void containmentRemoveBecomesAPendingRemoval() {
        EObject branch = mm.create(mm.branch);
        core.onDelta(new PartitionDelta(DeltaKind.CONTAINMENT_REMOVE, branch, mm.branches, null));

        assertEquals(List.of(branch), core.drainRemovals(), "a removed containment child is a candidate orphan");
    }

    @Test
    void crossReferenceDeltasContributeNoPendingWork() {
        EObject book = mm.create(mm.book);
        core.onDelta(new PartitionDelta(DeltaKind.CROSS_REFERENCE_SET, book, mm.relatedBooks, null));
        core.onDelta(new PartitionDelta(DeltaKind.CROSS_REFERENCE_UNSET, book, mm.relatedBooks, null));

        assertFalse(core.hasPendingReconciliation(),
                "cross-reference changes are handled by EMF serialization, not membership reconciliation");
    }

    // --- drain semantics: draining must CLEAR the pending set (§6.3) -----------------------------

    @Test
    void drainingClearsPendingSoASecondDrainIsEmpty() {
        EObject branch = mm.create(mm.branch);
        EObject removed = mm.create(mm.branch);
        core.onDelta(containmentAdd(branch, mm.branches));
        core.onDelta(new PartitionDelta(DeltaKind.CONTAINMENT_REMOVE, removed, mm.branches, null));
        assertTrue(core.hasPendingReconciliation());

        // First drain returns the work...
        assertEquals(List.of(branch), core.drainNewFragmentRoots());
        assertEquals(List.of(removed), core.drainRemovals());
        assertEquals(List.of(branch), core.drainReferenceUpdates());

        // ...and clears it: nothing is re-enforced on the next pass.
        assertFalse(core.hasPendingReconciliation(), "draining clears all pending sets");
        assertTrue(core.drainNewFragmentRoots().isEmpty(), "new-roots cleared after drain");
        assertTrue(core.drainRemovals().isEmpty(), "removals cleared after drain (no double-processing)");
        assertTrue(core.drainReferenceUpdates().isEmpty(), "reference-updates cleared after drain");
    }

    @Test
    void hasPendingReconciliationTracksEachPendingSetIndependently() {
        assertFalse(core.hasPendingReconciliation(), "nothing pending initially");

        EObject shelf = mm.create(mm.shelf);
        core.onDelta(containmentAdd(shelf, mm.shelves)); // only a reference-update
        assertTrue(core.hasPendingReconciliation(), "a pending reference-update alone counts");

        core.drainReferenceUpdates();
        assertFalse(core.hasPendingReconciliation(), "cleared once the only pending set is drained");
    }

    // --- batched delivery (spec §11.3): onBatch applies every delta -----------------------------

    @Test
    void onBatchAppliesEveryDeltaInTheBatch() {
        EObject b1 = mm.create(mm.branch);
        EObject b2 = mm.create(mm.branch);
        core.onBatch(List.of(containmentAdd(b1, mm.branches), containmentAdd(b2, mm.branches)));

        assertEquals(List.of(b1, b2), core.drainNewFragmentRoots(),
                "a batch reconciles the same as the individual deltas would");
    }
}
