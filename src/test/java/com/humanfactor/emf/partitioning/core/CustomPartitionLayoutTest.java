// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.access.PlainModelAccessStrategy;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriProvider;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriProvider;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * The second bullet of spec §9.1 — "caller supplies a {@code PartitionURIProvider} for custom
 * naming/foldering" — and the constraint ADR 0005 puts on it.
 *
 * <p>Until this test existed the provider had no consumer: {@code DefaultPartitionManager} built its
 * own {@link DefaultPartitionUriResolver} from the base URI and called it directly, so §9.1's second
 * bullet was documentation with nothing behind it. What makes the SPI usable is not the provider
 * alone but the pair: the write side names a file from an {@link EObject}, the read side
 * ({@code attachModel}, {@code resolve}, {@code deleteModel}) has only an id, and ADR 0005 is
 * explicit that the location is <em>derived</em> from that id rather than recorded in the catalog.
 * So the two halves have to spell the same mapping, and the interesting cases are both directions:
 * a pair that agrees must survive a full round trip, and a pair that disagrees must be refused
 * before it writes a file nothing can load.
 */
class CustomPartitionLayoutTest {

    @TempDir
    Path tmp;

    /**
     * A caller's own layout: {@code partitions/{last two chars of id}/{id}.xmi}, which is what a
     * store with millions of partitions wants so no single directory holds them all. Folding is
     * invisible to the model, so the proof is a round trip through a fresh manager — the fold has to
     * parse back, or register-on-load never recognizes the file as a partition.
     */
    static final class FoldedUriResolver implements PartitionUriResolver {

        static final String PARTITIONS = "partitions";

        private final URI base;

        FoldedUriResolver(URI base) {
            this.base = base;
        }

        @Override
        public URI partitionResourceUri(String fragmentRootId) {
            return base.appendSegment(PARTITIONS)
                    .appendSegment(fold(fragmentRootId))
                    .appendSegment(fragmentRootId + ".xmi");
        }

        @Override
        public URI proxyUri(String fragmentRootId, String objectId) {
            return partitionResourceUri(fragmentRootId).appendFragment(objectId);
        }

        @Override
        public String fragmentRootIdOf(URI proxyUri) {
            String file = proxyUri.trimFragment().lastSegment();
            int dot = file.lastIndexOf('.');
            return dot >= 0 ? file.substring(0, dot) : file;
        }

        @Override
        public String fragmentRootIdIfPartition(URI uri) {
            int segments = uri == null ? 0 : uri.segmentCount();
            if (segments < 3
                    || !PARTITIONS.equals(uri.segment(segments - 3))
                    || !"xmi".equalsIgnoreCase(uri.fileExtension())) {
                return null;
            }
            return fragmentRootIdOf(uri);
        }

        @Override
        public String objectIdOf(URI proxyUri) {
            return proxyUri.fragment();
        }

        static String fold(String id) {
            return id.length() >= 2 ? id.substring(id.length() - 2) : "00";
        }
    }

    @Test
    void aFoldedLayoutPartitionsAndReloadsThroughTheInstalledPair() throws IOException {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        DefaultPartitionManager mgr = foldedManager(base, mm);
        var mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        mm.setName(branchA, "A");
        mm.add(library, mm.branches, branchA);
        EObject shelfA = mm.create(mm.shelf);
        mm.add(branchA, mm.shelves, shelfA);
        EObject bookA = mm.create(mm.book);
        mm.setName(bookA, "Alpha");
        mm.add(shelfA, mm.books, bookA);
        mono.getContents().add(library);

        Partition rootPartition = mgr.partition(mono);
        String rootId = rootPartition.id();
        String branchId = mgr.partitionOf(branchA).id();
        mgr.save();

        // The files are where the caller's resolver says, not where the default one would have put
        // them: one directory level deeper, named by the id's last two characters.
        assertTrue(Files.isRegularFile(fileFor(rootId)), "root partition under its fold");
        assertTrue(Files.isRegularFile(fileFor(branchId)), "branch partition under its fold");
        assertFalse(Files.exists(tmp.resolve("partitions").resolve(DefaultPartitionUriResolver.fileName(rootId) + ".xmi")),
                "nothing landed in the default flat layout");

        // Round trip in a fresh manager over the same pair: attachModel has only the id, so this
        // passes only if the write side and the read side agree.
        DefaultPartitionManager reloaded = foldedManager(base, mm);
        Partition reRoot = reloaded.attachModel(rootId);
        EObject reLibrary = reRoot.resource().getContents().get(0);
        @SuppressWarnings("unchecked")
        List<EObject> branches = (List<EObject>) reLibrary.eGet(mm.branches);
        assertEquals(1, branches.size());
        EObject reBranchA = branches.get(0);
        assertFalse(reBranchA.eIsProxy(), "the branch proxy resolved into its folded partition");
        assertEquals("A", mm.getName(reBranchA));
        @SuppressWarnings("unchecked")
        List<EObject> shelves = (List<EObject>) reBranchA.eGet(mm.shelves);
        @SuppressWarnings("unchecked")
        List<EObject> books = (List<EObject>) shelves.get(0).eGet(mm.books);
        assertEquals("Alpha", mm.getName(books.get(0)));
        // Register-on-load saw the folded URI as a partition, so the re-attached branch is managed.
        assertEquals(branchId, reloaded.partitionOf(reBranchA).id());
    }

    @Test
    void theDefaultManagerStillUsesTheFlatLayout() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        var mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        mono.getContents().add(library);
        Partition root = mgr.partition(mono);

        assertEquals(base.appendSegment("partitions").appendSegment(DefaultPartitionUriResolver.fileName(root.id()) + ".xmi"),
                root.resource().getURI(),
                "installing nothing keeps §9.1's first bullet");
    }

    /**
     * A provider that names a file the resolver cannot read the id back from writes a partition no
     * load can find. ADR 0005 says the pair changes together; this says so where it can be enforced.
     */
    @Test
    void aProviderThatDisagreesWithItsResolverIsRefused() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        // The resolver is the default flat one; the provider folds. Each is defensible alone.
        DefaultPartitionManager mgr = new DefaultPartitionManager(
                base,
                resourceSet -> new PlainModelAccessStrategy(),
                new DefaultPartitionUriResolver(base),
                (resolver, ids) -> root -> base.appendSegment("partitions")
                        .appendSegment(FoldedUriResolver.fold(ids.apply(root)))
                        .appendSegment(ids.apply(root) + ".xmi"));
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        var mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        mono.getContents().add(mm.create(mm.library));

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> mgr.partition(mono));
        assertTrue(failure.getMessage().contains("naming pair disagrees"), failure.getMessage());
        assertTrue(failure.getMessage().contains("ADR 0005"), failure.getMessage());
    }

    /**
     * The case a client with a bucketing scheme actually wants — many fragment roots in one file —
     * and the one §9.2 forecloses: a proxy URI names the file after the <em>target</em> root's id, so
     * a shared file is not addressable. The check refuses it rather than letting the second root
     * overwrite the first.
     */
    @Test
    void aProviderThatCoLocatesTwoFragmentRootsIsRefused() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        URI oneBucket = base.appendSegment("partitions").appendSegment("bucket-0.xmi");
        DefaultPartitionManager mgr = new DefaultPartitionManager(
                base,
                resourceSet -> new PlainModelAccessStrategy(),
                new DefaultPartitionUriResolver(base),
                (resolver, ids) -> root -> oneBucket);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        var mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        mm.add(library, mm.branches, mm.create(mm.branch));
        mm.add(library, mm.branches, mm.create(mm.branch));
        mono.getContents().add(library);

        assertThrows(IllegalStateException.class, () -> mgr.partition(mono));
    }

    /**
     * The provider is asked, once per partition created, and what it is asked about is the root the
     * manager decided an id for (spec §9.3) — not something it invented. This is the test that pins
     * the provider being consulted at all: the folded round trip above would pass without it, since
     * the fold is the resolver's work and the manager falls back to the resolver if it ignores the
     * provider entirely.
     */
    @Test
    void theProviderIsHandedTheIdTheManagerDecided() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        StringBuilder seen = new StringBuilder();
        DefaultPartitionManager mgr = new DefaultPartitionManager(
                base,
                resourceSet -> new PlainModelAccessStrategy(),
                new DefaultPartitionUriResolver(base),
                (resolver, ids) -> {
                    PartitionUriProvider delegate = new DefaultPartitionUriProvider(resolver, ids);
                    return root -> {
                        seen.append(ids.apply(root)).append(' ');
                        return delegate.resourceUriFor(root);
                    };
                });
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        var mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        mm.add(library, mm.branches, mm.create(mm.branch));
        mono.getContents().add(library);
        Partition root = mgr.partition(mono);

        List<String> ids = Stream.of(seen.toString().trim().split(" ")).toList();
        assertEquals(2, ids.size(), "asked once per partition created: " + ids);
        assertTrue(ids.contains(root.id()), "the root's decided id, not null: " + ids);
        assertFalse(ids.contains("null"), "no partition was named from a missing id: " + ids);
    }

    /**
     * The migration case: an existing monolithic file written by plain EMF carries no {@code xmi:id}
     * attributes. It still names its partitions correctly — EMF's UUID resource assigns ids as the
     * file's objects attach on load, so the manager has one to read back. Kept because that is the
     * input this library exists for, and because it is the case one would wrongly expect to be the
     * one that needs the parked id; {@link #aMonolithInANonXmiResourceIsStillNamedFromItsDecidedId}
     * is the case that actually needs it.
     */
    @Test
    void aMonolithWithNoIdsIsNamedFromTheIdTheManagerDecides() throws IOException {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());
        URI monoUri = base.appendSegment("legacy.xmi");

        // Write the monolith the way plain EMF would: no UUIDs, so no ids in the file.
        ResourceSet plain = new ResourceSetImpl();
        plain.getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        plain.getResourceFactoryRegistry().getExtensionToFactoryMap()
                .put("xmi", new XMIResourceFactoryImpl());
        var legacy = plain.createResource(monoUri);
        EObject library = mm.create(mm.library);
        EObject branch = mm.create(mm.branch);
        mm.setName(branch, "A");
        mm.add(library, mm.branches, branch);
        legacy.getContents().add(library);
        legacy.save(null);
        assertFalse(Files.readString(Path.of(monoUri.toFileString())).contains("xmi:id"),
                "the legacy monolith carries no ids");

        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        Partition root = mgr.partition(mgr.resourceSet().getResource(monoUri, true));

        assertEquals(base.appendSegment("partitions").appendSegment(DefaultPartitionUriResolver.fileName(root.id()) + ".xmi"),
                root.resource().getURI(),
                "named from the decided id, not from a missing one");
    }

    /**
     * Where the parked id earns its keep. The manager decides a fragment root's id before the root
     * joins its partition resource, and {@code idOf} can only read an id back <em>off</em> a resource
     * — so when the root is not in an XMI resource to begin with, there is nothing to read and the
     * provider must be handed the id the manager just decided. A model held in a plain
     * {@link ResourceImpl} is the deterministic way to reach that; the other way, found by mutating
     * the parking away and watching the suite, is {@code reconcile} materializing a partition for a
     * root that maintenance saw added and that is no longer in any resource — which
     * {@code RandomizedMaintenanceInvariantTest} hits, by seed, and nothing named did.
     */
    @Test
    void aMonolithInANonXmiResourceIsStillNamedFromItsDecidedId() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        // Not an XMLResource, so it holds no ids at all — idOf has nothing to read.
        Resource mono = new ResourceImpl(base.appendSegment("plain.model"));
        mgr.resourceSet().getResources().add(mono);
        EObject library = mm.create(mm.library);
        mm.add(library, mm.branches, mm.create(mm.branch));
        mono.getContents().add(library);

        Partition root = mgr.partition(mono);

        assertEquals(base.appendSegment("partitions").appendSegment(DefaultPartitionUriResolver.fileName(root.id()) + ".xmi"),
                root.resource().getURI(),
                "the provider was handed the decided id, not nothing");
        assertTrue(root.id().startsWith("p-"), "a generated id: " + root.id());
    }

    private DefaultPartitionManager foldedManager(URI base, LibraryMetamodel mm) {
        DefaultPartitionManager mgr = new DefaultPartitionManager(
                base,
                resourceSet -> new PlainModelAccessStrategy(),
                new FoldedUriResolver(base),
                DefaultPartitionUriProvider::new);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return mgr;
    }

    private Path fileFor(String id) {
        return tmp.resolve("partitions").resolve(FoldedUriResolver.fold(id)).resolve(id + ".xmi");
    }
}
