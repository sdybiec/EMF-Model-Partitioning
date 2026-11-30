// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.examples.tutorial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.URIHandler;
import org.eclipse.emf.ecore.resource.impl.URIHandlerImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.examples.extlib.Library;
import com.humanfactor.emf.partitioning.store.InMemoryS3Api;

/**
 * Doc-test for the "Integrating an existing model" section of the configuration guide. Verifies the
 * three integration paths on {@link IntegrateExistingModel}: loading an on-disk model preserves ids,
 * adopting an in-memory model keeps cross-partition references, and re-attaching stays lazy.
 */
class IntegrateExistingModelTest {

    @TempDir
    Path tmp;

    @Test
    void commonSetupWiresTheStoreTheStrategyAndCustomHandlers() {
        InMemoryS3Api s3 = new InMemoryS3Api("library");
        URI base = URI.createURI("s3://library/integrated");
        URIHandler auth = new URIHandlerImpl() {
            @Override
            public boolean canHandle(URI uri) {
                return "auth".equals(uri.scheme()); // only its own scheme, like a real auth handler
            }
        };

        DefaultPartitionManager manager = IntegrateExistingModel.commonSetup(base, s3, auth);
        assertSame(auth, manager.resourceSet().getURIConverter().getURIHandlers().get(0),
                "the custom handler is consulted before the built-in ones");
        Resource monolith = manager.resourceSet().createResource(base.appendSegment("library.xmi"));
        monolith.getContents().add(SampleLibrary.build(4, 3));
        String rootId = manager.partition(monolith).id();
        assertEquals(5, manager.partitions().size(), "root + one partition per branch (the strategy)");

        // A fresh manager with the same setup re-opens the model from the object store alone.
        DefaultPartitionManager reopened = IntegrateExistingModel.commonSetup(base, s3, auth);
        Library system = (Library) reopened.attachModel(rootId).root();
        assertEquals(4, system.getBranches().size(), "the partitions were persisted to the store");
    }

    @Test
    void loadingAnOnDiskModelPartitionsAndPreservesIds() {
        IntegrateExistingModel.FromFile r = IntegrateExistingModel.byLoadingFromFile(tmp);
        assertEquals(5, r.partitions(), "root + 4 branch partitions");
        assertTrue(r.idsPreserved(), "each branch partition keeps the source model's xmi:id");
    }

    @Test
    void adoptingAnInMemoryModelPartitionsAndKeepsCrossReferences() {
        IntegrateExistingModel.Adopted r = IntegrateExistingModel.byAdoptingInMemoryModel(tmp);
        assertEquals(5, r.partitions(), "root + 4 branch partitions");
        assertEquals("Author B0", r.crossPartitionAuthor(),
                "the cross-partition author reference resolved after adoption");
    }

    @Test
    void reattachingAnAlreadyPartitionedModelStaysLazy() {
        IntegrateExistingModel.Reopened r = IntegrateExistingModel.byReattaching(tmp);
        assertEquals(1, r.residentAfterAttach(), "attach loads only the root");
        assertEquals("Author B0", r.crossPartitionAuthor(),
                "navigating the re-attached model resolves across partitions");
    }
}
