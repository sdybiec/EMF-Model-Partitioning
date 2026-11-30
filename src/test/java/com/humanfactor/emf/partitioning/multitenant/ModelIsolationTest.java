// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.multitenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Category 1 — <b>model isolation (blast-radius containment)</b> for the
 * many-models-in-one-{@code ResourceSet} server use case. One model's saves,
 * edits, and on-disk faults must not touch another model's partitions.
 */
class ModelIsolationTest {

    @TempDir
    Path tmp;

    /** Editing and saving one model must not re-save or bump versions of the others. */
    @Test
    void savingOneModelDoesNotResaveOthers() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));

        // Build all monoliths first, then partition — so maintenance (attached at the
        // first partition) never observes the others' construction.
        EObject m1 = models.buildModel("m1", 3);
        EObject m2 = models.buildModel("m2", 3);
        EObject m3 = models.buildModel("m3", 3);

        Set<String> m1Ids = idsAddedBy(models, m1);
        Set<String> m2Ids = idsAddedBy(models, m2);
        Set<String> m3Ids = idsAddedBy(models, m3);

        Map<String, Long> before = versionsById(models);

        // Edit only m1: add a fourth branch.
        EObject branch = models.mm.create(models.mm.branch);
        models.mm.setName(branch, "m1-B3");
        models.mm.add(m1, models.mm.branches, branch);
        models.mgr.save();

        Map<String, Long> after = versionsById(models);

        // Every m2/m3 partition is byte-for-byte untouched: same version, not re-saved.
        for (String id : union(m2Ids, m3Ids)) {
            assertEquals(before.get(id), after.get(id),
                    "partition " + id + " of an unedited model must not be re-saved");
        }
        // m1's root partition was dirty and bumped; a new branch partition appeared.
        assertTrue(after.values().size() > before.values().size(),
                "editing m1 added a partition");
        long bumped = m1Ids.stream().filter(id -> after.get(id) > before.get(id)).count();
        assertTrue(bumped >= 1, "m1's edited partition had its version bumped");
    }

    /** An unsaved edit to one model leaves every other model's partitions clean. */
    @Test
    void dirtyStateIsConfinedToTheEditedModel() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        EObject m1 = models.buildModel("m1", 3);
        EObject m2 = models.buildModel("m2", 3);
        Set<String> m2Ids = idsAddedBy(models, m2);
        idsAddedBy(models, m1); // partition m1 too

        // Edit m1 without saving.
        EObject branch = models.mm.create(models.mm.branch);
        models.mm.setName(branch, "m1-B3");
        models.mm.add(m1, models.mm.branches, branch);

        for (Partition p : models.mgr.partitions()) {
            if (m2Ids.contains(p.id())) {
                assertFalse(p.isDirty(), "m2 partition " + p.id() + " must stay clean while m1 is edited");
            }
        }
    }

    /** A corrupt partition file in one model must not prevent loading another model. */
    @Test
    @SuppressWarnings("unchecked")
    void corruptPartitionInOneModelDoesNotBlockAnother() throws IOException {
        URI base = URI.createFileURI(tmp.toString());
        MultiTenantModels models = new MultiTenantModels(base);
        EObject m1 = models.buildModel("m1", 3);
        EObject m2 = models.buildModel("m2", 3);

        idsAddedBy(models, m1);
        idsAddedBy(models, m2);
        models.mgr.save();

        // Ids we will navigate to after reload.
        String m1BadBranchId = models.mgr.partitionOf(models.branchesOf(m1).get(0)).id();
        String m2RootId = models.mgr.partitionOf(m2).id();

        // Corrupt one of m1's branch partition files on disk.
        Path bad = Path.of(tmp.toString(), "partitions", DefaultPartitionUriResolver.fileName(m1BadBranchId) + ".xmi");
        Files.writeString(bad, "}}} not xml at all {{{");

        // Fresh manager (a new server process) reading the same store.
        DefaultPartitionManager reloaded = new DefaultPartitionManager(base);
        reloaded.resourceSet().getPackageRegistry().put(models.mm.pkg.getNsURI(), models.mm.pkg);
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);

        // m2 loads and resolves end to end despite m1's corruption.
        Resource m2Root = reloaded.resourceSet().getResource(resolver.partitionResourceUri(m2RootId), true);
        EObject reLibrary2 = m2Root.getContents().get(0);
        List<EObject> m2Branches = (List<EObject>) reLibrary2.eGet(models.mm.branches);
        assertEquals(3, m2Branches.size(), "m2 fully navigable");
        for (EObject b : m2Branches) {
            List<EObject> shelves = (List<EObject>) b.eGet(models.mm.shelves);
            List<EObject> books = (List<EObject>) shelves.get(0).eGet(models.mm.books);
            assertFalse(books.get(0).eIsProxy(), "m2 book resolved");
        }

        // The fault surfaces only when the corrupt m1 partition is actually touched.
        assertThrows(RuntimeException.class,
                () -> reloaded.resourceSet().getResource(resolver.partitionResourceUri(m1BadBranchId), true)
                        .getContents().get(0),
                "loading the corrupt m1 partition fails in isolation");
    }

    // --- helpers ------------------------------------------------------------

    /** Partition {@code model} and return the ids of the partitions it produced. */
    private static Set<String> idsAddedBy(MultiTenantModels models, EObject model) {
        Set<String> before = new HashSet<>();
        models.mgr.partitions().forEach(p -> before.add(p.id()));
        models.mgr.partition(model.eResource());
        Set<String> added = new HashSet<>();
        for (Partition p : models.mgr.partitions()) {
            if (!before.contains(p.id())) {
                added.add(p.id());
            }
        }
        return added;
    }

    private static Map<String, Long> versionsById(MultiTenantModels models) {
        Map<String, Long> versions = new HashMap<>();
        models.mgr.partitions().forEach(p -> versions.put(p.id(), p.version()));
        return versions;
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> u = new HashSet<>(a);
        u.addAll(b);
        return u;
    }
}
