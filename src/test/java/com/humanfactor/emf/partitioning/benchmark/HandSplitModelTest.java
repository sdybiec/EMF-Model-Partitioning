// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.InternalEList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.handsplit.HandSplitModel;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;

/**
 * The hand-split baseline's behaviour on the workloads it serves: lazy loading touches only what is read,
 * saving writes only what changed, and the LRU keeps loaded resources within budget, saving before it
 * unloads and leaving no evicted tree reachable. The model: 40 branches of 100 objects under
 * {@code SHARDED} (three writer regions), split per branch unless a test says otherwise.
 */
class HandSplitModelTest {

    @TempDir
    Path dir;

    private LibraryMetamodel mm;
    private String rootId;

    /** Generate and split the model at {@code granularity}; return a fresh, unopened hand-split model on it. */
    private HandSplitModel prepared(String granularity) throws IOException {
        ExtendedLibraryGenerator.Config model = ExtendedLibraryGenerator.Config.defaults(0, 40)
                .withHubPolicy(HubPolicy.SHARDED, ScenarioSupport.REGION_SIZE).withObjectsPerBranch(100);
        Configuration config = ScenarioSupport.configuration("test", Configuration.HAND_SPLIT, granularity, model,
                null, null, Map.of()).withParam(ExperimentRunner.DATA_SEED_PARAM, "3");
        ScenarioSupport.persist(config, dir);
        mm = LibraryMetamodel.dynamic();
        rootId = new String(Files.readAllBytes(dir.resolve("prepared.properties"))).lines()
                .filter(l -> l.startsWith("root=")).findFirst().orElseThrow().substring(5);
        return reopen(granularity);
    }

    private HandSplitModel reopen(String granularity) {
        return ScenarioSupport.handSplit(mm, dir, granularity);
    }

    /** Branch {@code b} under the SHARDED layout (a region before every 16 branches). */
    private EObject branch(EObject root, int b) {
        return mm.many(root, mm.branches).get(b + b / ScenarioSupport.REGION_SIZE + 1);
    }

    private static Set<URI> loaded(HandSplitModel model) {
        return model.resourceSet().getResources().stream().filter(Resource::isLoaded).map(Resource::getURI)
                .collect(Collectors.toSet());
    }

    @ParameterizedTest
    @CsvSource({"branch, 2", "book, 3"})
    void aColdReadLoadsOnlyTheRootAndWhatItTouches(String granularity, int resources) throws IOException {
        HandSplitModel model = prepared(granularity);
        EObject root = model.open(rootId);
        assertEquals(Set.of(model.resourceUri(rootId)), loaded(model), "opening loads the root alone");

        EObject book = mm.many(branch(root, 5), mm.books).get(3);
        assertFalse(String.valueOf(book.eGet(mm.bookTitle)).isEmpty());
        assertEquals(resources, loaded(model).size(), "the root, branch 5" + (resources == 3 ? " and the book" : ""));
        assertTrue(loaded(model).contains(branch(root, 5).eResource().getURI()));
    }

    @ParameterizedTest
    @CsvSource({"A", "S"})
    void savingWritesOnlyTheChangedResource(String kind) throws IOException {
        HandSplitModel model = prepared("branch");
        EObject root = model.open(rootId);
        EObject branch = branch(root, 5);
        mm.many(branch(root, 9), mm.books).get(0).eGet(mm.bookTitle); // loaded, but left unchanged
        Map<String, String> before = checksums();

        EObject book = mm.many(branch, mm.books).get(0);
        if (kind.equals("A")) {
            mm.set(book, mm.bookTitle, "Revised");
        } else {
            EObject loan = mm.create(mm.loan);
            mm.set(loan, mm.loanItem, book);
            mm.set(loan, mm.loanBorrower, mm.many(branch, mm.borrowers).get(0));
            mm.add(branch, mm.loans, loan);
        }
        IoCounter io = IoCounter.install(model.resourceSet());
        model.save();
        assertEquals(1, io.filesWritten(), "one file written: an unchanged file rewritten would not show in checksums");

        Map<String, String> after = checksums();
        assertEquals(before.keySet(), after.keySet(), "no file added or removed");
        Set<String> changed = before.keySet().stream().filter(f -> !before.get(f).equals(after.get(f)))
                .collect(Collectors.toSet());
        String branchFile = Path.of(branch.eResource().getURI().toFileString()).getFileName().toString();
        assertEquals(Set.of(branchFile), changed, "only branch 5's file changes");
    }

    @Test
    void aPartitionBudgetBoundsLoadedResourcesAndNeverUnloadsTheRoot() throws IOException {
        HandSplitModel model = prepared("branch");
        model.setBudget(3L, HandSplitModel.BudgetUnit.RESOURCES); // the root counts: two branches fit
        EObject root = model.open(rootId);
        Random random = new Random(5);
        for (int i = 0; i < 60; i++) {
            mm.many(branch(root, random.nextInt(40)), mm.books).get(0).eGet(mm.bookTitle);
            assertTrue(model.residentLoad(HandSplitModel.BudgetUnit.RESOURCES) <= 3, "read " + i);
            assertTrue(loaded(model).contains(model.resourceUri(rootId)), "the root stays loaded");
        }
        assertEquals(loaded(model).size(), model.residentResources().size(), "the LRU tracks every load and unload");
    }

    @Test
    void aByteBudgetBoundsTheBytesOfAllButTheRoot() throws IOException {
        HandSplitModel model = prepared("branch");
        model.setBudget(30_000L, HandSplitModel.BudgetUnit.BYTES); // 100-object branches are about 11.5 KB
        EObject root = model.open(rootId);
        Random random = new Random(6);
        for (int i = 0; i < 60; i++) {
            mm.many(branch(root, random.nextInt(40)), mm.books).get(0).eGet(mm.bookTitle);
            long bytes = model.residentLoad(HandSplitModel.BudgetUnit.BYTES);
            assertTrue(bytes > 0 && bytes <= 30_000, "read " + i + ": " + bytes);
        }
    }

    @Test
    void evictionSavesAChangedResourceFirstAndLeavesNoEvictedTreeReachable() throws IOException {
        HandSplitModel model = prepared("branch");
        model.setBudget(2L, HandSplitModel.BudgetUnit.RESOURCES); // the root and one branch
        EObject root = model.open(rootId);
        EObject first = branch(root, 0);
        mm.set(mm.many(first, mm.books).get(0), mm.bookTitle, "Saved by eviction");
        int slot = 1; // branch 0 sits after region 0
        mm.many(branch(root, 1), mm.books).size(); // loads branch 1; branch 0, loaded just before, stays
        mm.many(branch(root, 2), mm.books).size(); // loads branch 2, which evicts branch 0

        assertFalse(first.eResource() != null && first.eResource().isLoaded(), "branch 0 was evicted");
        Object held = ((InternalEList<?>) root.eGet(mm.branches, false)).basicGet(slot);
        assertNotSame(first, held, "the parent holds a fresh proxy, not the evicted tree");
        assertTrue(((InternalEObject) held).eIsProxy());
        assertTrue(((EObject) held).eContents().isEmpty(), "and the proxy holds nothing");
        assertFalse(model.resourceSet().getResource(model.resourceUri(rootId), false).isModified(),
                "swapping the proxy in does not dirty the root");

        HandSplitModel fresh = reopen("branch");
        EObject reread = mm.many(branch(fresh.open(rootId), 0), mm.books).get(0);
        assertEquals("Saved by eviction", reread.eGet(mm.bookTitle), "the change was saved before the unload");
        assertEquals("Branch 0", branch(root, 0).eGet(mm.libraryName), "and the evicted branch reloads on access");
    }

    /**
     * The degenerate budget, the same in both split modes: at B = 1 the root fills the budget. Neither
     * mode evicts the partition a read loads inside its own load (both once did, and the reader got an
     * empty proxy), nor the one loaded before it, which a look-ahead iterator may not have handed over yet
     * ({@link #aWalkAtABudgetOfTwoVisitsNoEvictedObject}). So each holds the root, the partition being read
     * and the one read before it, two over budget, and evicts the oldest when a third read loads another.
     */
    @ParameterizedTest
    @CsvSource({"tessera", "hand-split"})
    void atABudgetOfOneTheReadPartitionStaysForItsReader(String mode) throws IOException {
        ExtendedLibraryGenerator.Config model = ExtendedLibraryGenerator.Config.defaults(0, 40)
                .withHubPolicy(HubPolicy.SHARDED, ScenarioSupport.REGION_SIZE).withObjectsPerBranch(100);
        Configuration config = ScenarioSupport.configuration("test", mode, ScenarioSupport.BRANCH, model, 1,
                Configuration.PARTITIONS, Map.of()).withParam(ExperimentRunner.DATA_SEED_PARAM, "3");
        ScenarioSupport.persist(config, dir);
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, dir);
        EObject root = cold.open();

        EObject read = cold.branch(root, 5);
        assertFalse(((InternalEObject) read).eIsProxy(), mode + ": the reader is handed the loaded branch");
        assertFalse(cold.mm().many(read, cold.mm().books).isEmpty(), mode + ": and reads its books");
        assertEquals(2, cold.loadedResources(), mode + ": the root and the branch being read");

        EObject next = cold.branch(root, 6);
        assertFalse(cold.mm().many(next, cold.mm().books).isEmpty(), mode + ": the next read");
        assertEquals(3, cold.loadedResources(), mode + ": keeps the branch read just before");

        EObject third = cold.branch(root, 7);
        assertFalse(cold.mm().many(third, cold.mm().books).isEmpty(), mode + ": a third read");
        assertEquals(3, cold.loadedResources(), mode + ": evicts the first branch read");
        assertTrue(((InternalEObject) read).eIsProxy(), mode + ": the first branch read is the one evicted");
        assertEquals(43, cold.mm().many(root, cold.mm().branches).size(), mode + ": the root keeps every branch");
    }

    /**
     * A whole-model walk at B = 2, the root and one branch, in both split modes. EMF's content iterators
     * resolve one element ahead: returning a branch, the walk's iterator resolves the next, whose load must
     * not evict the branch about to be returned, or the walk visits its evicted tree, every object a proxy
     * with its last-loaded values.
     */
    @ParameterizedTest
    @CsvSource({"tessera", "hand-split"})
    void aWalkAtABudgetOfTwoVisitsNoEvictedObject(String mode) throws IOException {
        ExtendedLibraryGenerator.Config model = ExtendedLibraryGenerator.Config.defaults(0, 8)
                .withHubPolicy(HubPolicy.SHARDED, ScenarioSupport.REGION_SIZE).withObjectsPerBranch(100);
        Configuration config = ScenarioSupport.configuration("test", mode, ScenarioSupport.BRANCH, model, 2,
                Configuration.PARTITIONS, Map.of()).withParam(ExperimentRunner.DATA_SEED_PARAM, "3");
        ScenarioSupport.persist(config, dir);
        EObject root = ScenarioSupport.coldModel(config, dir).open();

        int visited = 0;
        int proxies = 0;
        for (var walk = root.eAllContents(); walk.hasNext(); visited++) {
            if (walk.next().eIsProxy()) {
                proxies++;
            }
        }
        assertTrue(visited > 8 * 100, mode + ": the walk visits the whole model, " + visited);
        assertEquals(0, proxies, mode + ": and no object of an evicted branch");
    }

    @Test
    void onlyContainmentReferencesThatResolveProxiesCanFragment() {
        EReference noProxies = EcoreFactory.eINSTANCE.createEReference();
        noProxies.setName("children");
        noProxies.setContainment(true);
        noProxies.setResolveProxies(false);
        assertThrows(IllegalArgumentException.class, () -> new HandSplitModel(URI.createFileURI(dir.toString()),
                List.of(noProxies), XmiOptions.LOAD, XmiOptions.SAVE));
        LibraryMetamodel generated = LibraryMetamodel.generated();
        assertTrue(generated.branches.isResolveProxies() && generated.books.isResolveProxies(),
                "the generated classes were generated with containmentProxies=\"true\"");
        assertTrue(LibraryMetamodel.dynamic().branches.isResolveProxies());
    }

    @Test
    void everyModeSavesWithTheSameEmptyOptionsAsTessera() {
        assertTrue(XmiOptions.SAVE.isEmpty(), "Tessera saves with Collections.emptyMap(); the other modes must too");
        assertEquals(Boolean.TRUE, XmiOptions.LOAD.get(org.eclipse.emf.ecore.xmi.XMLResource.OPTION_DEFER_IDREF_RESOLUTION));
    }

    private Map<String, String> checksums() throws IOException {
        Map<String, String> sums = new TreeMap<>();
        try (Stream<Path> files = Files.list(dir.resolve("partitions"))) {
            for (Path file : files.toList()) {
                sums.put(file.getFileName().toString(), sha256(Files.readAllBytes(file)));
            }
        }
        return sums;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
