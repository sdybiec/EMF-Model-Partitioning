// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.ENamedElement;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.util.EContentAdapter;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.benchmark.UuidXmi;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.StaleObjectException;
import com.humanfactor.emf.partitioning.core.StaleWritePolicy;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.validation.ResolvingDiagnostician;

/**
 * EMF's contracts, characterized under Tessera (docs/research/experiment-plan.md, workstream 5, Part B; the
 * results are tabulated in docs/research/compatibility-matrix.md). Each test records what an application sees
 * in each column, and asserts it, so the matrix stays true:
 * <ul>
 *   <li><b>monolith</b>: one XMI file in plain EMF, the reference;</li>
 *   <li><b>plain EMF</b>: Tessera's partition files opened in a plain {@code ResourceSet}, no manager: EMF's own
 *       cross-resource proxies, loaded lazily, never unloaded;</li>
 *   <li><b>Tessera, B = 64</b>: room for the whole model, so nothing is evicted unless asked;</li>
 *   <li><b>Tessera, B = 4</b> (and B = 2 for walks): partitions load and unload as the application reads.</li>
 * </ul>
 * The model: the extended library at {@value #OBJECTS} objects, {@code SHARDED} (the root, branches, and writer
 * regions, each library a partition), the same in every column, with the same IDs. These are characterizations,
 * not wishes: where Tessera differs from the monolith, the test asserts the difference, and the matrix says what
 * an application does about it.
 */
class ContractCharacterizationTest {

    private static final long OBJECTS = 500;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = LibraryMetamodel.dynamic();
    private List<Step> bookPath;

    /** One step of a containment path: so every arm reaches the same object by navigation alone. */
    private record Step(EReference feature, int index) {
    }

    @BeforeEach
    void choosePath() {
        bookPath = path(firstBook(monolith("path").root()));
    }

    // --- 1. Adapters ----------------------------------------------------------------------------------

    /**
     * An adapter on an object survives as long as the object does. Eviction unloads the object's partition, which
     * turns the object into a proxy and removes its adapters; the reloaded object is a new one, without them. An
     * {@code EContentAdapter} on the resource set attaches itself to the reloaded objects. A hold keeps them.
     */
    @Test
    void adaptersAcrossAnEviction() {
        Arm.Monolith monolith = monolith("m");
        EObject book = follow(monolith.root());
        AdapterImpl adapter = new AdapterImpl();
        book.eAdapters().add(adapter);
        monolith.evictNow();
        assertSame(book, follow(monolith.root()), "monolith: the same object");
        assertTrue(book.eAdapters().contains(adapter), "monolith: with its adapter");

        Arm.Tessera tessera = tessera("t", 4);
        book = follow(tessera.root());
        book.eAdapters().add(adapter);
        CountingContentAdapter content = new CountingContentAdapter(false);
        tessera.manager().resourceSet().eAdapters().add(content);
        tessera.evictNow();
        assertTrue(book.eIsProxy(), "tessera: the old object is a proxy");
        assertFalse(book.eAdapters().contains(adapter), "tessera: its adapter was removed by the unload");
        EObject reloaded = follow(tessera.root());
        assertNotSame(book, reloaded, "tessera: navigation returns a new object");
        assertFalse(reloaded.eAdapters().contains(adapter), "tessera: without the adapter");
        assertTrue(reloaded.eAdapters().contains(content), "tessera: a resource-set content adapter is on it");

        book = reloaded;
        book.eAdapters().add(adapter);
        try (DefaultEvictionManager.Hold held = tessera.manager().hold(book)) {
            tessera.evictNow();
            assertFalse(book.eIsProxy(), "tessera, held: not evicted");
            assertTrue(book.eAdapters().contains(adapter), "tessera, held: the adapter stays");
        }
    }

    // --- 2. Notifications during a load ---------------------------------------------------------------

    /**
     * A lazy load delivers notifications to adapters on the resource set: the deserialization's ADDs and SETs on
     * the loaded objects, opposites set on objects already loaded, and the owner's RESOLVE. Plain EMF and Tessera
     * deliver the same ones; neither marks anything modified. Tessera keeps its own change tracking out of them.
     */
    @Test
    void notificationsDuringALazyLoad() {
        Arm.Tessera tessera = tessera("t", 64);
        EObject tesseraRoot = tessera.root();
        CountingContentAdapter tesseraSeen = new CountingContentAdapter(false);
        tessera.manager().resourceSet().eAdapters().add(tesseraSeen);
        follow(tesseraRoot);

        ResourceSet plain = plainEmf(tessera);
        EObject plainRoot = plain.getResources().get(0).getContents().get(0);
        CountingContentAdapter plainSeen = new CountingContentAdapter(false);
        plain.eAdapters().add(plainSeen);
        follow(plainRoot);

        assertFalse(plainSeen.modelKinds().isEmpty(), "plain EMF: the load notifies");
        assertEquals(plainSeen.modelKinds(), tesseraSeen.modelKinds(),
                "the same notifications on model objects, by class, feature and kind");
        assertTrue(plainSeen.modelKinds().keySet().stream().anyMatch(kind -> kind.endsWith(":RESOLVE")),
                "including the owner's RESOLVE");
        assertTrue(plain.getResources().stream().noneMatch(Resource::isModified), "plain EMF: nothing modified");
        assertTrue(tessera.manager().partitions().stream().noneMatch(Partition::isDirty), "tessera: nothing dirty");
    }

    /**
     * A default {@code EContentAdapter} resolves the containment proxies of what it attaches to, so attaching
     * one to a loaded model loads every partition, in plain EMF as in Tessera. Under a budget Tessera evicts as
     * it goes; with {@code resolve()} false, the adapter loads nothing.
     */
    @Test
    void attachingAContentAdapterLoadsEveryPartition() {
        Arm.Tessera tessera = tessera("t", 64);
        int partitions = partitions(tessera.root());
        assertEquals(1, resident(tessera), "tessera: the root alone before");
        tessera.manager().resourceSet().eAdapters().add(new CountingContentAdapter(false));
        assertEquals(1, resident(tessera), "tessera: a non-resolving adapter loads nothing");
        tessera.manager().resourceSet().eAdapters().add(new CountingContentAdapter(true));
        assertEquals(partitions, resident(tessera), "tessera: a default adapter loads every partition");

        ResourceSet plain = plainEmf(tessera);
        plain.eAdapters().add(new CountingContentAdapter(true));
        assertEquals(partitions, plain.getResources().size(), "plain EMF: likewise");
    }

    // --- 3. Walks under a budget ----------------------------------------------------------------------

    /**
     * {@code eAllContents} visits every object, none of them a proxy, at every budget down to B = 2, the root and
     * one partition; resident load stays within the budget plus what a walk has in hand (#32, #33).
     */
    @Test
    void eAllContentsUnderABudget() {
        int objects = walk(monolith("m").root()).visited();
        Walk plain = walk(plainEmf(tessera("p", 64)).getResources().get(0).getContents().get(0));
        assertEquals(objects, plain.visited(), "plain EMF: every object visited");
        assertEquals(0, plain.proxies(), "plain EMF: none of them a proxy");
        for (int budget : new int[] {64, 4, 2}) {
            Arm.Tessera tessera = tessera("t" + budget, budget);
            Walk walk = walk(tessera.root());
            assertEquals(objects, walk.visited(), "B = " + budget + ": every object visited");
            assertEquals(0, walk.proxies(), "B = " + budget + ": none of them a proxy");
            assertTrue(walk.maxResident() <= budget + 2, "B = " + budget + ": resident " + walk.maxResident());
        }
    }

    /**
     * A non-resolving traversal ({@code EcoreUtil.getAllContents(Collection)}, {@code Resource.getAllContents})
     * stops at a partition boundary: on the monolith it visits the model, under Tessera and in plain EMF the root
     * partition and a proxy for each partition below it.
     */
    @Test
    void aNonResolvingTraversalStopsAtPartitionBoundaries() {
        int objects = count(EcoreUtil.getAllContents(Collections.singleton(monolith("m").root())));
        Arm.Tessera tessera = tessera("t", 64);
        int partitions = partitions(tessera.root());
        int tesseraVisited = count(EcoreUtil.getAllContents(Collections.singleton(tessera.root())));
        EObject plainRoot = plainEmf(tessera).getResources().get(0).getContents().get(0);
        int plainVisited = count(EcoreUtil.getAllContents(Collections.singleton(plainRoot)));

        assertTrue(tesseraVisited < objects / 10, "tessera: the root partition only, " + tesseraVisited);
        assertEquals(tesseraVisited, plainVisited, "plain EMF: the same");
        assertEquals(partitions, tesseraVisited, "the root and one proxy per partition below it");
        assertEquals(objects, count(EcoreUtil.getAllContents(Collections.singleton(tessera.root()), true)),
                "resolving, the whole model");
    }

    // --- 4. Identity ----------------------------------------------------------------------------------

    /**
     * Navigating twice returns the same object until its partition is evicted; then the old reference is a proxy,
     * {@code EcoreUtil.resolve} on it returns the new object, and the ID is the same. A hold keeps {@code ==}.
     */
    @Test
    void identityAcrossAnEviction() {
        Arm.Monolith monolith = monolith("m");
        EObject book = follow(monolith.root());
        monolith.evictNow();
        assertSame(book, follow(monolith.root()), "monolith: ==");

        Arm.Tessera tessera = tessera("t", 4);
        book = follow(tessera.root());
        assertSame(book, follow(tessera.root()), "tessera: == while resident");
        String id = Arm.idOf(book);
        tessera.evictNow();
        EObject again = follow(tessera.root());
        assertNotSame(book, again, "tessera: not == after an eviction");
        assertTrue(book.eIsProxy());
        assertSame(again, EcoreUtil.resolve(book, tessera.root()), "resolving the old reference gives the new object");
        assertEquals(id, Arm.idOf(again), "the ID is the same");

        try (DefaultEvictionManager.Hold held = tessera.manager().hold(again)) {
            tessera.evictNow();
            assertSame(again, follow(tessera.root()), "tessera, held: ==");
        }
    }

    // --- 5. Validation --------------------------------------------------------------------------------

    /**
     * {@code Diagnostician.INSTANCE.validate(root)}:
     * <ul>
     *   <li>on the monolith, the reference result;</li>
     *   <li>on a model whose partitions are not all loaded, in plain EMF as in Tessera, it throws inside EMF and
     *       reports that as an error: it walks without resolving while its checks resolve, and reaches a
     *       containment proxy a check has just replaced;</li>
     *   <li>after {@code EcoreUtil.resolveAll}, the reference result, in plain EMF and in Tessera with room;</li>
     *   <li>under a budget smaller than the model, even recursive validation differs, because resolving one
     *       cross-reference evicts the previous target before it is checked;</li>
     *   <li>with eviction suspended for the pass ({@link DefaultEvictionManager#suspend()}), the reference result;</li>
     *   <li>with a {@link ResolvingDiagnostician}, which walks resolving, the reference result with nothing resolved
     *       first, in plain EMF; and through {@code DefaultPartitionManager.validate}, which also suspends eviction,
     *       the same at B = 4.</li>
     * </ul>
     */
    @Test
    void validation() {
        List<String> reference = problems(Diagnostician.INSTANCE.validate(monolith("m").root()));

        Arm.Tessera room = tessera("t64", 64);
        EObject plainRoot = plainEmf(room).getResources().get(0).getContents().get(0);
        assertTrue(threw(Diagnostician.INSTANCE.validate(plainRoot)), "plain EMF, partitions unloaded: EMF throws");
        assertTrue(threw(Diagnostician.INSTANCE.validate(room.root())), "tessera, partitions unloaded: the same");

        EcoreUtil.resolveAll(plainRoot);
        assertEquals(reference, problems(Diagnostician.INSTANCE.validate(plainRoot)), "plain EMF, resolved");
        EObject root = room.root();
        EcoreUtil.resolveAll(root);
        assertEquals(reference, problems(Diagnostician.INSTANCE.validate(root)), "tessera B = 64, resolved");

        Arm.Tessera tight = tessera("t4", 4);
        assertNotEquals(reference, problems(recursive().validate(tight.root())),
                "tessera B = 4: resolving evicts what was just resolved");

        Arm.Tessera suspended = tessera("t4s", 4);
        try (DefaultEvictionManager.Suspension whole = suspended.eviction().suspend()) {
            EObject all = suspended.root();
            EcoreUtil.resolveAll(all);
            assertEquals(reference, problems(Diagnostician.INSTANCE.validate(all)), "tessera B = 4, suspended");
        }
        assertTrue(resident(suspended) <= 4, "and back within the budget once the scope closes");

        Arm.Tessera fresh = tessera("t64v", 64);
        EObject unloaded = plainEmf(fresh).getResources().get(0).getContents().get(0);
        assertEquals(reference, problems(ResolvingDiagnostician.INSTANCE.validate(unloaded)),
                "plain EMF, partitions unloaded, a resolving walk");
        Arm.Tessera helped = tessera("t4v", 4);
        assertEquals(reference, problems(helped.manager().validate(helped.root())), "tessera B = 4, validate()");
        assertTrue(resident(helped) <= 4, "back within the budget");
    }

    // --- 6. Opposites ---------------------------------------------------------------------------------

    /**
     * A book moved to another branch, so another partition, keeps its author, and the author's {@code books}
     * holds it once: before the save, after an eviction pass, and after a save and a cold reopen. The same in
     * every column.
     */
    @Test
    void oppositesAcrossACrossPartitionMoveAndReopen() {
        List<String> expected = null;
        for (Arm arm : List.of(monolith("m"), tessera("t64", 64), tessera("t4", 4))) {
            List<EObject> branches = branchesWithBooks(arm.root());
            String fromId = Arm.idOf(branches.get(0));
            String toId = Arm.idOf(branches.get(1));
            // The walk above loaded every branch, and under a budget evicted most: look the two up again, and hold
            // them, as an application keeping references across loads must (section 7).
            EObject to = branch(arm, toId);
            arm.hold(to);
            EObject from = branch(arm, fromId);
            arm.hold(from);
            EObject book = mm.many(from, mm.books).get(0);
            String bookId = Arm.idOf(book);
            String writerId = Arm.idOf((EObject) book.eGet(mm.bookAuthor));
            mm.many(to, mm.books).add(book);
            arm.releaseHeld();

            List<String> seen = new ArrayList<>();
            seen.add("moved: " + opposites(arm, bookId, writerId));
            arm.evictNow();
            seen.add("after eviction: " + opposites(arm, bookId, writerId));
            arm.reopen();
            seen.add("reopened: " + opposites(arm, bookId, writerId));
            if (expected == null) {
                expected = seen;
                assertEquals(List.of("moved: author ok, listed once, same object",
                        "after eviction: author ok, listed once, same object",
                        "reopened: author ok, listed once, same object"), seen, "monolith");
            } else {
                assertEquals(expected, seen, arm.name + " behaves as the monolith");
            }
        }
    }

    // --- 7. Stale references --------------------------------------------------------------------------

    /**
     * A reference kept across an eviction: on the monolith it stays live. Under Tessera it is a proxy and reads its
     * attributes as last loaded; a write through it throws {@link StaleObjectException}, where EMF would let it be
     * lost. With {@link StaleWritePolicy#IGNORE} it is lost, as before: not seen by navigation, not saved. A hold
     * keeps it live, and its write is saved.
     */
    @Test
    void staleReferencesAcrossAnEviction() {
        Arm.Monolith monolith = monolith("m");
        EObject handle = follow(monolith.root());
        monolith.evictNow();
        handle.eSet(mm.bookPages, 999);
        monolith.reopen();
        assertEquals(999, follow(monolith.root()).eGet(mm.bookPages), "monolith: the write is saved");

        Arm.Tessera tessera = tessera("t", 4);
        handle = follow(tessera.root());
        Object title = handle.eGet(mm.bookTitle);
        tessera.evictNow();
        assertTrue(handle.eIsProxy(), "tessera: the reference is a proxy");
        assertEquals(title, handle.eGet(mm.bookTitle), "tessera: it reads the last-loaded value");
        EObject stale = handle;
        assertThrows(StaleObjectException.class, () -> stale.eSet(mm.bookPages, 999), "tessera: the write is rejected");

        tessera.manager().setStaleWritePolicy(StaleWritePolicy.IGNORE);
        handle = follow(tessera.root());
        tessera.evictNow();
        handle.eSet(mm.bookPages, 999);
        assertNotEquals(999, follow(tessera.root()).eGet(mm.bookPages), "tessera, ignored: navigation does not see it");
        tessera.reopen();
        assertNotEquals(999, follow(tessera.root()).eGet(mm.bookPages), "tessera, ignored: nor is it saved");

        handle = follow(tessera.root());
        try (DefaultEvictionManager.Hold held = tessera.manager().hold(handle)) {
            tessera.evictNow();
            handle.eSet(mm.bookPages, 999);
        }
        tessera.reopen();
        assertEquals(999, follow(tessera.root()).eGet(mm.bookPages), "tessera, held: the write is saved");
    }

    // --- helpers --------------------------------------------------------------------------------------

    private ExtendedLibraryGenerator.Config model() {
        return ExtendedLibraryGenerator.Config.defaults(7, 1).withHubPolicy(HubPolicy.SHARDED, 16).withObjects(OBJECTS);
    }

    private Arm.Monolith monolith(String name) {
        return new Arm.Monolith(mm, tmp.resolve(name), model());
    }

    private Arm.Tessera tessera(String name, int budget) {
        return new Arm.Tessera(mm, tmp.resolve(name), model(), budget);
    }

    /** Tessera's partition files, opened in a plain resource set: the root's resource loaded, nothing else. */
    private ResourceSet plainEmf(Arm.Tessera tessera) {
        ResourceSet plain = UuidXmi.resourceSet(mm.pkg);
        plain.getResource(tessera.root().eResource().getURI(), true);
        return plain;
    }

    /** The model's partitions: the root's, and one per library below it. Read without resolving. */
    private int partitions(EObject root) {
        return 1 + ((org.eclipse.emf.ecore.util.InternalEList<?>) root.eGet(mm.branches, false)).basicList().size();
    }

    private static int resident(Arm.Tessera tessera) {
        return (int) tessera.manager().partitions().stream().filter(Partition::isLoaded).count();
    }

    private EObject firstBook(EObject root) {
        return mm.many(branchesWithBooks(root).get(0), mm.books).get(0);
    }

    /** The branch with {@code id}, navigated to from the root again. */
    private EObject branch(Arm arm, String id) {
        for (EObject branch : mm.many(arm.root(), mm.branches)) {
            if (id.equals(Arm.idOf(branch))) {
                return branch;
            }
        }
        throw new AssertionError("no branch " + id);
    }

    private List<EObject> branchesWithBooks(EObject root) {
        return mm.many(root, mm.branches).stream().filter(branch -> !mm.many(branch, mm.books).isEmpty()).toList();
    }

    private static List<Step> path(EObject object) {
        List<Step> steps = new ArrayList<>();
        for (EObject o = object; o.eContainer() != null; o = o.eContainer()) {
            EReference feature = o.eContainmentFeature();
            int index = feature.isMany() ? ((List<?>) o.eContainer().eGet(feature)).indexOf(o) : 0;
            steps.add(0, new Step(feature, index));
        }
        return steps;
    }

    /** The chosen book, reached from {@code root} by navigation. */
    private EObject follow(EObject root) {
        EObject object = root;
        for (Step step : bookPath) {
            object = step.feature().isMany() ? (EObject) ((List<?>) object.eGet(step.feature())).get(step.index())
                    : (EObject) object.eGet(step.feature());
        }
        return object;
    }

    /** The moved book's author and the author's books, as an application reads them after re-navigating. */
    private String opposites(Arm arm, String bookId, String writerId) {
        EObject book = null;
        for (EObject branch : branchesWithBooks(arm.root())) {
            for (EObject candidate : mm.many(branch, mm.books)) {
                if (bookId.equals(Arm.idOf(candidate))) {
                    book = candidate;
                }
            }
        }
        if (book == null) {
            return "book missing";
        }
        EObject writer = (EObject) book.eGet(mm.bookAuthor);
        if (writer == null || !writerId.equals(Arm.idOf(writer))) {
            return "author " + (writer == null ? null : Arm.idOf(writer));
        }
        List<EObject> listed = mm.many(writer, mm.writerBooks).stream()
                .filter(listedBook -> bookId.equals(Arm.idOf(listedBook))).toList();
        return "author ok, listed " + (listed.size() == 1 ? "once" : listed.size() + " times")
                + (listed.size() == 1 && listed.get(0) == book ? ", same object" : ", not the same object");
    }

    private record Walk(int visited, int proxies, long maxResident) {
    }

    private Walk walk(EObject root) {
        int visited = 0;
        int proxies = 0;
        long maxResident = 0;
        for (TreeIterator<EObject> it = root.eAllContents(); it.hasNext(); visited++) {
            EObject object = it.next();
            if (object.eIsProxy()) {
                proxies++;
            }
            maxResident = Math.max(maxResident, root.eResource().getResourceSet().getResources().stream()
                    .filter(Resource::isLoaded).count());
        }
        return new Walk(visited, proxies, maxResident);
    }

    private static int count(TreeIterator<?> iterator) {
        int count = 0;
        for (; iterator.hasNext(); iterator.next()) {
            count++;
        }
        return count;
    }

    private static Diagnostician recursive() {
        return new Diagnostician() {
            @Override
            protected boolean isValidateContentsRecursively() {
                return true;
            }
        };
    }

    private static boolean threw(Diagnostic diagnostic) {
        return diagnostic.getChildren().stream().anyMatch(child -> child.getCode() == -1
                && child.getData().stream().anyMatch(Throwable.class::isInstance));
    }

    /** A validation's problems, by severity, source and code, sorted: object labels hold identity hashes. */
    private static List<String> problems(Diagnostic diagnostic) {
        List<String> problems = new ArrayList<>();
        for (Diagnostic child : diagnostic.getChildren()) {
            problems.add(child.getSeverity() + " " + child.getSource() + "#" + child.getCode());
        }
        Collections.sort(problems);
        return problems;
    }

    /** A content adapter counting the notifications on model objects by class, feature and kind. */
    private static final class CountingContentAdapter extends EContentAdapter {

        private final boolean resolve;
        private final Map<String, Integer> kinds = new TreeMap<>();

        CountingContentAdapter(boolean resolve) {
            this.resolve = resolve;
        }

        @Override
        protected boolean resolve() {
            return resolve;
        }

        @Override
        public void notifyChanged(Notification notification) {
            super.notifyChanged(notification);
            if (notification.getNotifier() instanceof EObject object
                    && notification.getFeature() instanceof ENamedElement feature) {
                kinds.merge(object.eClass().getName() + "." + feature.getName() + ":" + kind(notification), 1,
                        Integer::sum);
            }
        }

        Map<String, Integer> modelKinds() {
            return kinds;
        }

        private static String kind(Notification notification) {
            return switch (notification.getEventType()) {
                case Notification.SET -> "SET";
                case Notification.UNSET -> "UNSET";
                case Notification.ADD -> "ADD";
                case Notification.REMOVE -> "REMOVE";
                case Notification.ADD_MANY -> "ADD_MANY";
                case Notification.REMOVE_MANY -> "REMOVE_MANY";
                case Notification.MOVE -> "MOVE";
                case Notification.RESOLVE -> "RESOLVE";
                default -> "type " + notification.getEventType();
            };
        }
    }
}
