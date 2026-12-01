// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.Enumerator;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.Config;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.CrossAuthorTarget;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.GeneratedModel;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.workload.ExtendedLibraryMetamodel;
import com.humanfactor.emf.partitioning.workload.LibraryDataGenerator;
import com.humanfactor.emf.partitioning.workload.LibraryVerifier;

class ExtendedLibraryGeneratorTest {

    /** The plan's promise: at default parameters, exactly today's model, object for object. */
    @Test
    void defaultsReproduceLibraryDataGenerator() {
        ExtendedLibraryMetamodel today = new ExtendedLibraryMetamodel();
        ExtendedLibraryGenerator extended = new ExtendedLibraryGenerator(
                LibraryMetamodel.of(LibraryMetamodel.Implementation.DYNAMIC, today.pkg));
        for (long seed : new long[] {1, 42, -7}) {
            for (int branches : new int[] {1, 5, 20}) {
                LibraryDataGenerator.GeneratedModel expected = new LibraryDataGenerator(today)
                        .generate(LibraryDataGenerator.Config.scale(seed, branches));
                GeneratedModel actual = extended.generate(Config.defaults(seed, branches));

                assertTrue(EcoreUtil.equals(expected.system(), actual.system()), "seed " + seed + ", " + branches);
                LibraryDataGenerator.Stats e = expected.stats();
                ExtendedLibraryGenerator.Stats a = actual.stats();
                assertEquals(List.of(e.branches(), e.writers(), e.books(), e.borrowers(), e.loans(),
                                e.crossPartitionRefs(), e.totalObjects()),
                        List.of(a.branches(), a.writers(), a.books(), a.borrowers(), a.loans(),
                                a.crossPartitionRefs(), a.totalObjects()));
                assertEquals(0, a.regions());
                assertEquals(Config.defaults(seed, branches).expectedObjects(), a.totalObjects());
            }
        }
    }

    @Test
    void generatedClassesProduceTheSameModelAsDynamicEmf() {
        Config config = Config.defaults(9, 6).withHubPolicy(HubPolicy.SHARDED, 4);
        GeneratedModel dynamic = new ExtendedLibraryGenerator(LibraryMetamodel.dynamic()).generate(config);
        GeneratedModel generated = new ExtendedLibraryGenerator(LibraryMetamodel.generated()).generate(config);
        assertTrue(generated.system().getClass().getName().contains("examples.extlib"), generated.system().getClass().getName());
        assertEquals(canonical(dynamic.system()), canonical(generated.system()));
        assertEquals(dynamic.stats(), generated.stats());
    }

    @Test
    void sameSeedSameModelAndIds() {
        Config config = Config.defaults(3, 4).withCrossAuthorTarget(CrossAuthorTarget.OTHER_BRANCHES);
        LibraryMetamodel mm = LibraryMetamodel.dynamic();
        List<String> first = idsOf(mm, config);
        List<String> second = idsOf(mm, config);
        assertEquals(first, second);
        assertEquals(first.size(), first.stream().distinct().count(), "IDs are unique");
        assertTrue(first.stream().allMatch(id -> id.matches("o3-[0-9a-z]+")), first.get(0));
        // IDs are positional (containment order) and seeded: another seed renames every object.
        List<String> otherSeed = idsOf(mm, new Config(4, 4, 20, 8, 40, 15, 25, 0.2, 1.6, HubPolicy.ROOT, 16,
                CrossAuthorTarget.OTHER_BRANCHES));
        assertTrue(otherSeed.stream().noneMatch(first::contains));
    }

    /** ROOT: the root's shared writers collect references from every branch. SHARDED: bounded per region. */
    @Test
    void shardedHubPolicyKeepsSharedWritersOutOfTheRootAndBounded() {
        LibraryMetamodel mm = LibraryMetamodel.dynamic();
        ExtendedLibraryGenerator generator = new ExtendedLibraryGenerator(mm);

        int rootFanInSmall = rootWriterFanIn(mm, generator.generate(Config.defaults(5, 8)));
        int rootFanInLarge = rootWriterFanIn(mm, generator.generate(Config.defaults(5, 64)));
        assertTrue(rootFanInLarge > 4 * rootFanInSmall, rootFanInSmall + " -> " + rootFanInLarge);

        Config sharded = Config.defaults(5, 64).withHubPolicy(HubPolicy.SHARDED, 8);
        GeneratedModel model = generator.generate(sharded);
        assertEquals(8, model.regions().size());
        assertEquals(8, sharded.regions());
        assertEquals(64, model.branches().size());
        assertTrue(mm.many(model.system(), mm.writers).isEmpty(), "no writers in the root");
        assertEquals(64 + 8, mm.many(model.system(), mm.branches).size(), "regions are partitions too");
        assertEquals(sharded.expectedObjects(), model.stats().totalObjects());
        for (int b = 0; b < model.branches().size(); b++) {
            EObject branch = model.branches().get(b);
            EObject region = model.regions().get(b / 8);
            for (EObject book : mm.many(branch, mm.books)) {
                EObject home = ((EObject) book.eGet(mm.bookAuthor)).eContainer();
                assertTrue(home == branch || home == region, "branch " + b + ": author outside its branch or region");
            }
        }
        for (EObject region : model.regions()) {
            int fanIn = mm.many(region, mm.writers).stream().mapToInt(w -> mm.many(w, mm.writerBooks).size()).sum();
            assertTrue(fanIn <= 8 * sharded.booksPerBranch(), "a region's fan-in is bounded by its branches");
        }
    }

    @Test
    void otherBranchesTargetLinksBranchesToEarlierBranches() {
        LibraryMetamodel mm = LibraryMetamodel.dynamic();
        Config config = Config.defaults(11, 12).withCrossAuthorTarget(CrossAuthorTarget.OTHER_BRANCHES)
                .withCrossPartitionProbability(0.5);
        GeneratedModel model = new ExtendedLibraryGenerator(mm).generate(config);
        assertTrue(mm.many(model.system(), mm.writers).isEmpty());
        assertTrue(model.regions().isEmpty());
        int crossAuthors = 0;
        for (int b = 0; b < model.branches().size(); b++) {
            for (EObject book : mm.many(model.branches().get(b), mm.books)) {
                int home = model.branches().indexOf(((EObject) book.eGet(mm.bookAuthor)).eContainer());
                assertTrue(home >= 0 && home <= b, "author from this or an earlier branch");
                if (home != b) {
                    crossAuthors++;
                }
            }
        }
        assertTrue(crossAuthors > 0);
        assertEquals(config.expectedObjects(), model.stats().totalObjects());
    }

    @Test
    void sizesAreControllable() {
        for (int size : new int[] {4, 5, 10, 89, 100, 1_001, 10_001}) {
            Config config = Config.defaults(1, 3).withObjectsPerBranch(size);
            assertEquals(size, config.objectsPerBranch(), "exact branch size");
            assertTrue(config.writersPerBranch() >= 1 && config.booksPerBranch() >= 1 && config.borrowersPerBranch() >= 1);
        }
        Config today = Config.defaults(1, 3);
        assertEquals(today, today.withObjectsPerBranch(89), "today's branch is 89 objects in today's mix");
        Config small = Config.defaults(1, 10).withObjectsPerBranch(10);
        assertEquals(small.expectedObjects(), new ExtendedLibraryGenerator(LibraryMetamodel.dynamic())
                .generate(small).stats().totalObjects());

        for (long target : new long[] {10_000, 100_000, 1_000_000}) {
            Config config = Config.forObjects(1, target);
            assertTrue(Math.abs(config.expectedObjects() - target) <= 45, target + " -> " + config.expectedObjects());
        }
        assertEquals(11_236, Config.forObjects(1, 1_000_000).branches(), "the plan's table");

        // Writer regions add objects per branch too, which matters for small branches: still the closest.
        for (int branchSize : new int[] {4, 10, 100, 1_000}) {
            Config base = Config.defaults(1, 1).withHubPolicy(HubPolicy.SHARDED, 16).withObjectsPerBranch(branchSize);
            for (long target : new long[] {1_000, 100_000}) {
                Config best = base.withObjects(target);
                long error = Math.abs(best.expectedObjects() - target);
                for (int b : new int[] {best.branches() - 1, best.branches() + 1}) {
                    if (b >= 1) {
                        assertTrue(error <= Math.abs(best.withBranches(b).expectedObjects() - target),
                                branchSize + "/" + target + ": " + best.branches() + " branches is not the closest");
                    }
                }
            }
        }
        assertEquals(87, Config.defaults(1, 1).withHubPolicy(HubPolicy.SHARDED, 16).withObjectsPerBranch(10)
                .withObjects(1_000).branches(), "997 objects: 87 branches of 10 and 6 regions of 21, plus the root");
    }

    /** The IDs survive partitioning: Tessera names partitions after them and keeps them on every object. */
    @ParameterizedTest
    @EnumSource(LibraryMetamodel.Implementation.class)
    void idsSurviveTesseraPartitioning(LibraryMetamodel.Implementation implementation, @TempDir Path dir)
            throws Exception {
        ExtendedLibraryMetamodel dynamicPackage = new ExtendedLibraryMetamodel();
        LibraryMetamodel mm = implementation == LibraryMetamodel.Implementation.DYNAMIC
                ? LibraryMetamodel.of(implementation, dynamicPackage.pkg) : LibraryMetamodel.generated();
        URI base = URI.createFileURI(dir.toString());
        DefaultPartitionManager manager = manager(base, mm);
        XMLResource source = (XMLResource) manager.resourceSet().createResource(base.appendSegment("source.xmi"));
        GeneratedModel model = new ExtendedLibraryGenerator(mm).generate(
                Config.defaults(21, 4).withHubPolicy(HubPolicy.SHARDED, 2));
        source.getContents().add(model.system());
        int assigned = ExtendedLibraryGenerator.assignIds(source, 21);
        assertEquals(model.stats().totalObjects(), assigned);
        List<String> branchIds = model.branches().stream().map(source::getID).toList();
        String bookId = source.getID(mm.many(model.branches().get(2), mm.books).get(0));
        manager.partition(source);

        // Cold: a fresh manager finds branch 2 by its generated ID, and its first book keeps its ID.
        DefaultPartitionManager cold = manager(base, mm);
        Resource branchPartition = cold.resourceSet()
                .getResource(new DefaultPartitionUriResolver(base).partitionResourceUri(branchIds.get(2)), true);
        EObject branch = branchPartition.getContents().get(0);
        assertEquals(branchIds.get(2), ((XMLResource) branchPartition).getID(branch));
        assertEquals("Branch 2", branch.eGet(mm.libraryName));
        assertEquals(bookId, ((XMLResource) branchPartition).getID(mm.many(branch, mm.books).get(0)));

        if (implementation == LibraryMetamodel.Implementation.DYNAMIC) {
            // The workload's own correctness oracle agrees: every cross-partition reference resolves.
            LibraryVerifier.Report report = new LibraryVerifier(dynamicPackage, base).verify(cold, branchIds);
            assertTrue(report.ok(), report.issues().toString());
            assertFalse(report.booksChecked() == 0);
        }
    }

    // --- helpers ---------------------------------------------------------------------------------------

    private static DefaultPartitionManager manager(URI base, LibraryMetamodel mm) {
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        mm.registerIn(manager.resourceSet());
        manager.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return manager;
    }

    private static List<String> idsOf(LibraryMetamodel mm, Config config) {
        XMLResource resource = (XMLResource) new org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl()
                .createResource(URI.createURI("memory:/ids.xmi"));
        resource.getContents().add(new ExtendedLibraryGenerator(mm).generate(config).system());
        ExtendedLibraryGenerator.assignIds(resource, config.seed());
        List<String> ids = new ArrayList<>();
        ids.add(resource.getID(resource.getContents().get(0)));
        resource.getContents().get(0).eAllContents().forEachRemaining(o -> ids.add(resource.getID(o)));
        return ids;
    }

    private static int rootWriterFanIn(LibraryMetamodel mm, GeneratedModel model) {
        return mm.many(model.system(), mm.writers).stream().mapToInt(w -> mm.many(w, mm.writerBooks).size()).sum();
    }

    /**
     * A model as text, independent of its classes' implementation: one line per object in containment
     * order, with its class name, attributes, and references as containment-order indices.
     */
    private static List<String> canonical(EObject root) {
        List<EObject> objects = new ArrayList<>();
        objects.add(root);
        root.eAllContents().forEachRemaining(objects::add);
        Map<EObject, Integer> index = new IdentityHashMap<>();
        for (int i = 0; i < objects.size(); i++) {
            index.put(objects.get(i), i);
        }
        List<String> lines = new ArrayList<>();
        for (EObject object : objects) {
            StringBuilder line = new StringBuilder(object.eClass().getName());
            for (EStructuralFeature feature : object.eClass().getEAllStructuralFeatures()) {
                Object value = object.eGet(feature);
                line.append(' ').append(feature.getName()).append('=');
                if (feature instanceof EAttribute) {
                    line.append(value instanceof Enumerator e ? e.getLiteral() : String.valueOf(value));
                } else if (feature instanceof EReference && feature.isMany()) {
                    @SuppressWarnings("unchecked")
                    List<EObject> targets = (List<EObject>) value;
                    line.append(targets.stream().map(index::get).toList());
                } else {
                    line.append(value == null ? "null" : index.get(value));
                }
            }
            lines.add(line.toString());
        }
        assertNotNull(lines.get(0));
        return lines;
    }
}
