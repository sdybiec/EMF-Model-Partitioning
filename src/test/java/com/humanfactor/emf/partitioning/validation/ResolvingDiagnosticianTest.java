// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.util.EObjectValidator;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * {@link ResolvingDiagnostician} and {@link DefaultPartitionManager#validate}: validating a model whose containment
 * crosses resources.
 *
 * <p>The model: a library with three branches, each stored in a resource of its own, as a partitioned model stores
 * them, and one branch with no name where the metamodel requires one: the one real problem. Plain EMF first, which
 * shows what {@code Diagnostician}'s default mode does on such a model, then Tessera.
 */
class ResolvingDiagnosticianTest {

    @TempDir
    Path tmp;

    /**
     * Plain EMF, branches in a second resource, not yet loaded: EMF's default mode walks without resolving and reports
     * each branch's containment proxy as unresolved, although it resolves.
     */
    @Test
    void emfsDefaultModeReportsContainmentProxiesAsUnresolved() throws IOException {
        LibraryMetamodel mm = new LibraryMetamodel();
        EObject root = coldPlainEmf(mm, "unresolved");

        List<String> problems = problems(Diagnostician.INSTANCE.validate(root));
        assertTrue(problems.contains("4 " + EObjectValidator.DIAGNOSTIC_SOURCE + "#"
                + EObjectValidator.EOBJECT__EVERY_PROXY_RESOLVES), "false unresolved-proxy errors: " + problems);
    }

    /**
     * Plain EMF, and the branches name their library through a container reference, the containment's opposite: the
     * bidirectional check resolves a branch's proxy, which EMF replaces in the list, and the walk then reaches the old
     * proxy, with no container. Labelling it throws inside EMF, and the validation reports the exception.
     */
    @Test
    void emfsDefaultModeThrowsOnAProxyACheckHasReplaced() throws IOException {
        LibraryMetamodel mm = new LibraryMetamodel();
        mm.addContainerReference(mm.branches, "library");
        EObject root = coldPlainEmf(mm, "replaced");

        assertTrue(threw(Diagnostician.INSTANCE.validate(root)), "EMF throws inside its validation");
    }

    @Test
    void itFindsWhatValidatingOneResourceFinds() throws IOException {
        for (boolean opposite : new boolean[] {false, true}) {
            LibraryMetamodel mm = new LibraryMetamodel();
            if (opposite) {
                mm.addContainerReference(mm.branches, "library");
            }
            List<String> reference = problems(Diagnostician.INSTANCE.validate(oneResource(mm)));
            assertEquals(1, reference.size(), "one real problem: the unnamed branch, " + reference);

            Diagnostic diagnostic = ResolvingDiagnostician.INSTANCE.validate(coldPlainEmf(mm, "plain-" + opposite));
            assertFalse(threw(diagnostic), "no exception, opposite " + opposite);
            assertEquals(reference, problems(diagnostic), "the same problems, opposite " + opposite);
        }
    }

    @Test
    void recursiveModeIsEmfsOwnAndAgrees() throws IOException {
        LibraryMetamodel mm = new LibraryMetamodel();
        mm.addContainerReference(mm.branches, "library");
        List<String> reference = problems(Diagnostician.INSTANCE.validate(oneResource(mm)));
        Map<Object, Object> context = new HashMap<>();
        context.put(Diagnostician.VALIDATE_RECURSIVELY, Boolean.TRUE);

        Diagnostic diagnostic = ResolvingDiagnostician.INSTANCE.validate(coldPlainEmf(mm, "recursive"), context);
        assertEquals(reference, problems(diagnostic));
    }

    /**
     * Tessera, opened cold with a budget of two partitions of four: {@code validate} finds what validating the model
     * in one resource finds, and leaves the budget as it found it.
     */
    @Test
    void theManagerValidatesAPartitionedModelUnderABudget() {
        LibraryMetamodel mm = new LibraryMetamodel();
        mm.addContainerReference(mm.branches, "library");
        List<String> reference = problems(Diagnostician.INSTANCE.validate(oneResource(mm)));
        URI base = URI.createFileURI(tmp.resolve("tessera").toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        monolith.getContents().add(library(mm));
        String rootId = builder.partition(monolith).id();
        builder.save();

        DefaultPartitionManager manager = LibraryManagers.branchFragmenting(base, mm);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2);
        manager.installEviction(eviction);
        EObject root = manager.attachModel(rootId).root();
        assertTrue(threw(Diagnostician.INSTANCE.validate(root)), "EMF's default mode throws here as in plain EMF");

        Diagnostic diagnostic = manager.validate(root);
        assertFalse(threw(diagnostic));
        assertEquals(reference, problems(diagnostic));
        assertTrue(manager.statistics().residentCount() <= 2, "back within the budget");
    }

    // --- the model -----------------------------------------------------------------------------------------

    /** Three branches, the second with no name; a branch's name is required. */
    private static EObject library(LibraryMetamodel mm) {
        ((EAttribute) mm.branch.getEStructuralFeature("name")).setLowerBound(1);
        EObject library = mm.create(mm.library);
        for (int i = 0; i < 3; i++) {
            EObject branch = mm.create(mm.branch);
            if (i != 1) {
                mm.setName(branch, "Branch " + i);
            }
            mm.add(library, mm.branches, branch);
        }
        return library;
    }

    private static EObject oneResource(LibraryMetamodel mm) {
        Resource resource = resourceSet(mm).createResource(URI.createURI("memory:/library.xmi"));
        EObject library = library(mm);
        resource.getContents().add(library);
        return library;
    }

    /** The library in one file and its branches in another, saved, then the library alone loaded cold. */
    private EObject coldPlainEmf(LibraryMetamodel mm, String name) throws IOException {
        Path dir = tmp.resolve(name);
        ResourceSet writing = resourceSet(mm);
        Resource libraryFile = writing.createResource(URI.createFileURI(dir.resolve("library.xmi").toString()));
        Resource branchFile = writing.createResource(URI.createFileURI(dir.resolve("branches.xmi").toString()));
        EObject library = library(mm);
        libraryFile.getContents().add(library);
        for (EObject branch : mm.many(library, mm.branches)) {
            branchFile.getContents().add(branch); // cross-resource containment: the library names each by href
        }
        libraryFile.save(Collections.emptyMap());
        branchFile.save(Collections.emptyMap());
        return resourceSet(mm).getResource(libraryFile.getURI(), true).getContents().get(0);
    }

    private static ResourceSet resourceSet(LibraryMetamodel mm) {
        ResourceSet resourceSet = new ResourceSetImpl();
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", new XMIResourceFactoryImpl());
        resourceSet.getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        return resourceSet;
    }

    // --- reading a diagnostic ------------------------------------------------------------------------------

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
}
