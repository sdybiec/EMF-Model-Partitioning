// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * {@link DefaultPartitionManager#validate} under EMF Transaction: it reads in a read transaction, which may load the
 * partitions it resolves, and finds the one problem the model has: a branch with no name, where one is required.
 */
class TransactionValidationTest {

    @TempDir
    Path tmp;

    @Test
    void theManagerValidatesInAReadTransaction() {
        LibraryMetamodel mm = new LibraryMetamodel();
        mm.addContainerReference(mm.branches, "library");
        ((EAttribute) mm.branch.getEStructuralFeature("name")).setLowerBound(1);
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < 3; i++) {
            EObject branch = mm.create(mm.branch);
            if (i != 1) {
                mm.setName(branch, "Branch " + i);
            }
            mm.add(library, mm.branches, branch);
        }
        monolith.getContents().add(library);
        String rootId = builder.partition(monolith).id();
        builder.save();

        DefaultPartitionManager manager =
                LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2);
        manager.installEviction(eviction);
        EObject root = manager.attachModel(rootId).root();

        Diagnostic diagnostic = manager.validate(root);
        assertEquals(1, diagnostic.getChildren().size(), "the unnamed branch, and nothing else: " + diagnostic);
        assertEquals(Diagnostic.ERROR, diagnostic.getChildren().get(0).getSeverity());
        assertTrue(manager.statistics().residentCount() <= 2, "back within the budget");
    }
}
