// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * Partitions load with ID references deferred: resolved once the partition's file is read, not by a search of the
 * partition for every reference met before its target. A default an application can override.
 */
class PartitionLoadOptionsTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void aManagerDefersIdReferencesByDefault() {
        DefaultPartitionManager manager = new DefaultPartitionManager(URI.createFileURI(tmp.toString()));

        assertEquals(Boolean.TRUE, manager.resourceSet().getLoadOptions().get(XMLResource.OPTION_DEFER_IDREF_RESOLUTION));
    }

    @Test
    void anApplicationsOwnChoiceStandsAndAnExplicitOptionWins() {
        DefaultPartitionManager manager = new DefaultPartitionManager(URI.createFileURI(tmp.toString()));
        manager.resourceSet().getLoadOptions().put(XMLResource.OPTION_DEFER_IDREF_RESOLUTION, Boolean.FALSE);
        PartitionResource resource = new PartitionResource(URI.createFileURI(tmp.resolve("p.xmi").toString()), manager);
        manager.resourceSet().getResources().add(resource);

        assertEquals(Boolean.FALSE, resource.withDefaults(Map.of()).get(XMLResource.OPTION_DEFER_IDREF_RESOLUTION),
                "the resource set's option, as the application set it");
        assertEquals(Boolean.TRUE, resource.withDefaults(Map.of(XMLResource.OPTION_DEFER_IDREF_RESOLUTION, Boolean.TRUE))
                .get(XMLResource.OPTION_DEFER_IDREF_RESOLUTION), "an option passed to the load wins");
    }

    @Test
    void aReferenceToAnObjectLaterInThePartitionResolvesWithinIt() {
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager writer = new DefaultPartitionManager(base);
        writer.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        writer.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        Resource mono = writer.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branch = mm.create(mm.branch);
        mm.add(library, mm.branches, branch);
        EObject shelf = mm.create(mm.shelf);
        mm.add(branch, mm.shelves, shelf);
        EObject first = mm.create(mm.book);
        EObject later = mm.create(mm.book);
        mm.setName(first, "first");
        mm.setName(later, "later");
        mm.add(shelf, mm.books, first);
        mm.add(shelf, mm.books, later);
        mm.add(first, mm.relatedBooks, later); // written before its target
        mono.getContents().add(library);
        Partition root = writer.partition(mono);

        DefaultPartitionManager reader = new DefaultPartitionManager(base);
        reader.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        Resource rootResource = reader.resourceSet()
                .getResource(new DefaultPartitionUriResolver(base).partitionResourceUri(root.id()), true);
        EObject reBranch = ((List<?>) rootResource.getContents().get(0).eGet(mm.branches)).stream()
                .map(EObject.class::cast).findFirst().orElseThrow();
        EObject reShelf = (EObject) ((List<?>) reBranch.eGet(mm.shelves)).get(0);
        List<?> books = (List<?>) reShelf.eGet(mm.books);
        EObject reFirst = (EObject) books.get(0);
        EObject reLater = (EObject) books.get(1);

        EObject related = (EObject) ((List<?>) reFirst.eGet(mm.relatedBooks)).get(0);
        assertFalse(related.eIsProxy());
        assertSame(reLater, related, "the reference names the later book of the same partition");
        assertEquals("later", mm.getName(related));
    }
}
