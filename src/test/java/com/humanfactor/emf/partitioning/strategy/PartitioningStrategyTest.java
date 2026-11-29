// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

class PartitioningStrategyTest {

    @Test
    void designatesFragmentingByApi() {
        LibraryMetamodel mm = new LibraryMetamodel();

        PartitioningStrategy strategy = PartitioningStrategy.newBuilder()
                .fragmentOn(mm.branches)
                .fragmentOn(mm.catalogRef)
                .build();

        assertTrue(strategy.isFragmenting(mm.branches), "branches designated");
        assertTrue(strategy.isFragmenting(mm.catalogRef), "catalog designated");
        assertFalse(strategy.isFragmenting(mm.shelves), "shelves not designated");
        assertFalse(strategy.isFragmenting(mm.books), "books not designated");
    }

    @Test
    void rejectsNonContainmentFeature() {
        LibraryMetamodel mm = new LibraryMetamodel();
        PartitioningStrategy.Builder builder = PartitioningStrategy.newBuilder();

        // Only containment references may be fragmenting (spec §4.3).
        assertThrows(IllegalArgumentException.class, () -> builder.fragmentOn(mm.relatedBooks));
    }

    @Test
    void unionsAnnotatedDesignations() {
        LibraryMetamodel mm = new LibraryMetamodel();
        mm.annotateFragmenting(mm.branches);

        PartitioningStrategy strategy = PartitioningStrategy.newBuilder()
                .includeAnnotated(mm.pkg)
                .build();

        assertTrue(strategy.isFragmenting(mm.branches), "annotated branches picked up (§4.1)");
        assertFalse(strategy.isFragmenting(mm.shelves), "un-annotated shelves not fragmenting");
    }

    @Test
    void apiAndAnnotationsUnion() {
        LibraryMetamodel mm = new LibraryMetamodel();
        mm.annotateFragmenting(mm.branches);

        PartitioningStrategy strategy = PartitioningStrategy.newBuilder()
                .includeAnnotated(mm.pkg)   // contributes branches
                .fragmentOn(mm.catalogRef)  // contributes catalog
                .build();

        assertEquals(Set.of(mm.branches, mm.catalogRef), strategy.fragmentingFeatures());
    }

    @Test
    void suppressionOverridesInclusion() {
        LibraryMetamodel mm = new LibraryMetamodel();

        PartitioningStrategy strategy = PartitioningStrategy.newBuilder()
                .fragmentOn(mm.branches)
                .fragmentOn(mm.catalogRef)
                .suppress(mm.branches)
                .build();

        assertFalse(strategy.isFragmenting(mm.branches), "suppressed feature is not fragmenting (§4.2)");
        assertTrue(strategy.isFragmenting(mm.catalogRef));
        assertEquals(Set.of(mm.catalogRef), strategy.fragmentingFeatures());
    }

    @Test
    void fragmentingFeaturesIsUnmodifiable() {
        LibraryMetamodel mm = new LibraryMetamodel();
        PartitioningStrategy strategy = PartitioningStrategy.newBuilder()
                .fragmentOn(mm.branches)
                .build();

        assertThrows(UnsupportedOperationException.class,
                () -> strategy.fragmentingFeatures().clear());
    }
}
