// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.maintenance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.impl.ENotificationImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Direct unit tests for the plain-path change source (spec §6.1). Two things are pinned here that
 * previously had only end-to-end coverage:
 *
 * <ul>
 *   <li>{@link NotificationDeltaSource#normalize} — every EMF event type maps to the right
 *       {@link PartitionDelta} (the events→actions table, §6.2), including the single-valued
 *       {@code SET}/{@code UNSET} branches a many-valued fixture can't fire naturally.</li>
 *   <li>The maintenance-vs-framework-churn guardrails from the bulk re-cut fix: notifications fired
 *       while a resource is not yet {@code isLoaded()} are dropped, and {@link DeltaSource#suspend()}
 *       / {@link DeltaSource#resume()} suppress emission (nesting-safe) while the framework moves
 *       objects itself.</li>
 * </ul>
 */
class NotificationDeltaSourceTest {

    private LibraryMetamodel mm;

    @BeforeEach
    void setUp() {
        mm = new LibraryMetamodel();
    }

    /** Collect every delta a source emits, in order. */
    private static List<PartitionDelta> collectorFor(NotificationDeltaSource source) {
        List<PartitionDelta> deltas = new ArrayList<>();
        source.subscribe(deltas::add);
        return deltas;
    }

    /**
     * Attach a live source to a detached in-memory tree (no resource → the isLoaded guard passes, so
     * genuine edits flow). Returns the collected-deltas list.
     */
    private List<PartitionDelta> attach(NotificationDeltaSource source, EObject root) {
        List<PartitionDelta> deltas = collectorFor(source);
        root.eAdapters().add(source); // EContentAdapter adapts the whole subtree
        return deltas;
    }

    // ---- notifyChanged path: real EMF edits through a live adapter (§6.2) --------------------------

    @Test
    void containmentAddEmitsContainmentAdd() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject library = mm.create(mm.library);
        List<PartitionDelta> deltas = attach(source, library);

        EObject branch = mm.create(mm.branch);
        mm.add(library, mm.branches, branch);

        assertEquals(1, deltas.size());
        PartitionDelta d = deltas.get(0);
        assertEquals(DeltaKind.CONTAINMENT_ADD, d.kind());
        assertSame(branch, d.object());
        assertSame(mm.branches, d.feature());
        assertSame(library, d.relatedContainer());
    }

    @Test
    void crossReferenceAddEmitsCrossReferenceSet() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject book = mm.create(mm.book);
        List<PartitionDelta> deltas = attach(source, book);

        EObject related = mm.create(mm.book);
        mm.add(book, mm.relatedBooks, related);

        assertEquals(1, deltas.size());
        assertEquals(DeltaKind.CROSS_REFERENCE_SET, deltas.get(0).kind());
        assertSame(related, deltas.get(0).object());
    }

    @Test
    void containmentRemoveEmitsContainmentRemove() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject library = mm.create(mm.library);
        EObject branch = mm.create(mm.branch);
        mm.add(library, mm.branches, branch);
        List<PartitionDelta> deltas = attach(source, library); // attach AFTER setup: only the remove is observed

        libraryBranches(library).remove(branch);

        assertEquals(1, deltas.size());
        assertEquals(DeltaKind.CONTAINMENT_REMOVE, deltas.get(0).kind());
        assertSame(branch, deltas.get(0).object());
    }

    @Test
    void crossReferenceRemoveEmitsCrossReferenceUnset() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject book = mm.create(mm.book);
        EObject related = mm.create(mm.book);
        mm.add(book, mm.relatedBooks, related);
        List<PartitionDelta> deltas = attach(source, book);

        related(book).remove(related);

        assertEquals(1, deltas.size());
        assertEquals(DeltaKind.CROSS_REFERENCE_UNSET, deltas.get(0).kind());
    }

    @Test
    void addManyEmitsOneDeltaPerElement() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject library = mm.create(mm.library);
        List<PartitionDelta> deltas = attach(source, library);

        EObject b1 = mm.create(mm.branch);
        EObject b2 = mm.create(mm.branch);
        libraryBranches(library).addAll(List.of(b1, b2)); // ADD_MANY

        assertEquals(2, deltas.size());
        assertTrue(deltas.stream().allMatch(d -> d.kind() == DeltaKind.CONTAINMENT_ADD));
        assertEquals(List.of(b1, b2), deltas.stream().map(PartitionDelta::object).toList());
    }

    @Test
    void removeManyEmitsOneDeltaPerElement() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject library = mm.create(mm.library);
        EObject b1 = mm.create(mm.branch);
        EObject b2 = mm.create(mm.branch);
        libraryBranches(library).addAll(List.of(b1, b2));
        List<PartitionDelta> deltas = attach(source, library);

        libraryBranches(library).clear(); // REMOVE_MANY

        assertEquals(2, deltas.size());
        assertTrue(deltas.stream().allMatch(d -> d.kind() == DeltaKind.CONTAINMENT_REMOVE));
    }

    @Test
    void moveEmitsMoveDelta() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject library = mm.create(mm.library);
        EObject b1 = mm.create(mm.branch);
        EObject b2 = mm.create(mm.branch);
        libraryBranches(library).addAll(List.of(b1, b2));
        List<PartitionDelta> deltas = attach(source, library);

        libraryBranches(library).move(0, b2); // MOVE b2 to the front

        assertEquals(1, deltas.size());
        assertEquals(DeltaKind.MOVE, deltas.get(0).kind());
        assertSame(b2, deltas.get(0).object());
    }

    @Test
    void attributeChangeIsIgnored() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject branch = mm.create(mm.branch);
        List<PartitionDelta> deltas = attach(source, branch);

        mm.setName(branch, "Central"); // EAttribute, not an EReference

        assertTrue(deltas.isEmpty(), "attribute edits are not partition-affecting");
    }

    // ---- suspend / resume: framework churn must not feed maintenance (the bulk re-cut fix) --------

    @Test
    void suspendSuppressesAndResumeRestoresEmission() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject library = mm.create(mm.library);
        List<PartitionDelta> deltas = attach(source, library);

        source.suspend();
        mm.add(library, mm.branches, mm.create(mm.branch));
        assertTrue(deltas.isEmpty(), "no delta while suspended");

        source.resume();
        mm.add(library, mm.branches, mm.create(mm.branch));
        assertEquals(1, deltas.size(), "emission resumes after resume()");
    }

    @Test
    void suspendIsNestingSafe() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject library = mm.create(mm.library);
        List<PartitionDelta> deltas = attach(source, library);

        source.suspend();
        source.suspend(); // depth 2
        source.resume();  // depth 1 — still suspended
        mm.add(library, mm.branches, mm.create(mm.branch));
        assertTrue(deltas.isEmpty(), "one resume does not undo two suspends");

        source.resume(); // depth 0
        mm.add(library, mm.branches, mm.create(mm.branch));
        assertEquals(1, deltas.size(), "emission resumes only when suspend depth returns to zero");
    }

    @Test
    void extraResumeDoesNotUnderflowTheCounter() {
        NotificationDeltaSource source = new NotificationDeltaSource();
        EObject library = mm.create(mm.library);
        List<PartitionDelta> deltas = attach(source, library);

        source.resume(); // depth already 0 — must clamp, not go to -1
        source.suspend(); // if the counter had underflowed to -1, this would land on 0 and emit
        mm.add(library, mm.branches, mm.create(mm.branch));

        assertTrue(deltas.isEmpty(), "a stray resume() must not leave the source unsuppressable");
    }

    // ---- normalize(): precise branch coverage via synthetic notifications (§6.2) ------------------

    @Nested
    class NormalizeBranches {

        @Test
        void setOnContainmentEmitsRemoveThenAdd() {
            EObject container = mm.create(mm.library);
            EObject oldChild = mm.create(mm.branch);
            EObject newChild = mm.create(mm.branch);
            List<PartitionDelta> got = new ArrayList<>();

            NotificationDeltaSource.normalize(
                    set(container, mm.branches, oldChild, newChild), got::add);

            assertEquals(2, got.size());
            assertEquals(DeltaKind.CONTAINMENT_REMOVE, got.get(0).kind());
            assertSame(oldChild, got.get(0).object());
            assertEquals(DeltaKind.CONTAINMENT_ADD, got.get(1).kind());
            assertSame(newChild, got.get(1).object());
        }

        @Test
        void setOnCrossReferenceEmitsCrossReferenceSet() {
            EObject source = mm.create(mm.book);
            EObject target = mm.create(mm.book);
            List<PartitionDelta> got = new ArrayList<>();

            NotificationDeltaSource.normalize(
                    set(source, mm.relatedBooks, null, target), got::add);

            assertEquals(1, got.size());
            assertEquals(DeltaKind.CROSS_REFERENCE_SET, got.get(0).kind());
            assertSame(target, got.get(0).object());
        }

        @Test
        void clearingASingleValuedCrossReferenceEmitsUnset() {
            EObject source = mm.create(mm.book);
            EObject oldTarget = mm.create(mm.book);
            List<PartitionDelta> got = new ArrayList<>();

            NotificationDeltaSource.normalize(
                    set(source, mm.relatedBooks, oldTarget, null), got::add);

            assertEquals(1, got.size());
            assertEquals(DeltaKind.CROSS_REFERENCE_UNSET, got.get(0).kind());
            assertSame(oldTarget, got.get(0).object());
        }

        @Test
        void unsetEventOnContainmentEmitsContainmentRemove() {
            EObject container = mm.create(mm.library);
            EObject oldChild = mm.create(mm.branch);
            List<PartitionDelta> got = new ArrayList<>();

            NotificationDeltaSource.normalize(
                    new ENotificationImpl((InternalEObject) container, Notification.UNSET,
                            mm.branches, oldChild, null),
                    got::add);

            assertEquals(1, got.size());
            assertEquals(DeltaKind.CONTAINMENT_REMOVE, got.get(0).kind());
        }

        @Test
        void moveWithoutAnEObjectPayloadEmitsNothing() {
            EObject container = mm.create(mm.library);
            List<PartitionDelta> got = new ArrayList<>();

            // A MOVE whose newValue is the old index (an Integer), not an EObject.
            NotificationDeltaSource.normalize(
                    new ENotificationImpl((InternalEObject) container, Notification.MOVE,
                            mm.branches, Integer.valueOf(0), Integer.valueOf(1)),
                    got::add);

            assertTrue(got.isEmpty());
        }

        @Test
        void nonReferenceFeatureEmitsNothing() {
            EObject branch = mm.create(mm.branch);
            List<PartitionDelta> got = new ArrayList<>();

            // The feature is an EAttribute (name), not an EReference — normalize returns immediately.
            NotificationDeltaSource.normalize(
                    new ENotificationImpl((InternalEObject) branch, Notification.SET,
                            branch.eClass().getEStructuralFeature("name"), "old", "new"),
                    got::add);

            assertTrue(got.isEmpty(), "attribute (non-EReference) features produce no delta");
        }
    }

    // ---- the isLoaded guard: notifications during (de)serialization are dropped ------------------

    @Nested
    class LoadGuard {

        /** A resource whose loaded state the test controls, to simulate mid-deserialization. */
        private static final class ToggleResource extends XMIResourceImpl {
            private boolean loaded;

            ToggleResource() {
                super(URI.createURI("mem://toggle.xmi"));
            }

            @Override
            public boolean isLoaded() {
                return loaded;
            }
        }

        @Test
        void notificationsDuringLoadAreDropped() {
            ToggleResource resource = new ToggleResource();
            EObject library = mm.create(mm.library);
            resource.getContents().add(library); // now library.eResource() == resource

            EObject branch = mm.create(mm.branch);
            Notification add = new ENotificationImpl((InternalEObject) library, Notification.ADD,
                    mm.branches, null, branch);

            List<PartitionDelta> got = new ArrayList<>();
            resource.loaded = false; // the XMI loader is still rebuilding the graph
            NotificationDeltaSource.normalize(add, got::add);
            assertTrue(got.isEmpty(), "a notification fired before the resource finished loading is churn, not an edit");

            resource.loaded = true; // load complete: this is now a real user edit
            NotificationDeltaSource.normalize(add, got::add);
            assertEquals(1, got.size());
            assertEquals(DeltaKind.CONTAINMENT_ADD, got.get(0).kind());
        }
    }

    @Test
    void adaptsOnResolveOnlyDoesNotForceLoading() {
        // resolve() must be false so attaching maintenance to a cold model doesn't resolve every
        // proxy (which would defeat lazy loading, spec §7). Verify the contract directly.
        NotificationDeltaSource source = new NotificationDeltaSource();
        assertFalse(new ResolveProbe(source).resolvesEagerly(),
                "the change source must adapt on resolve, not eagerly resolve proxies");
    }

    /** Exposes the protected {@code resolve()} hook for the adapt-on-resolve assertion. */
    private static final class ResolveProbe {
        private final NotificationDeltaSource source;

        ResolveProbe(NotificationDeltaSource source) {
            this.source = source;
        }

        boolean resolvesEagerly() {
            // resolve() is protected in EContentAdapter; reach it reflectively to assert the override.
            try {
                var m = org.eclipse.emf.ecore.util.EContentAdapter.class.getDeclaredMethod("resolve");
                m.setAccessible(true);
                return (boolean) m.invoke(source);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private static ENotificationImpl set(EObject notifier, EReference feature, Object oldV, Object newV) {
        return new ENotificationImpl((InternalEObject) notifier, Notification.SET, feature, oldV, newV);
    }

    @SuppressWarnings("unchecked")
    private org.eclipse.emf.common.util.EList<EObject> libraryBranches(EObject library) {
        return (org.eclipse.emf.common.util.EList<EObject>) library.eGet(mm.branches);
    }

    @SuppressWarnings("unchecked")
    private org.eclipse.emf.common.util.EList<EObject> related(EObject book) {
        return (org.eclipse.emf.common.util.EList<EObject>) book.eGet(mm.relatedBooks);
    }
}
