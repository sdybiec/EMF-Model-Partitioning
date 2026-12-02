// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage;
import com.humanfactor.emf.partitioning.examples.tutorial.SampleLibrary;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * A whole-model pass under an eviction budget ({@link DefaultEvictionManager#suspend()}). EMF's
 * {@code Diagnostician} resolves every cross-reference and then checks the target; under a budget smaller
 * than the model, the next resolution can evict the previous target first, and validation reports proxies
 * that do resolve. The contract characterization of workstream 5 found it (docs/research/experiment-plan.md):
 * at budgets of 3–6 partitions, on a 7-partition model, 130–160 such errors.
 */
class EvictionSuspensionTest {

    private static final int BRANCHES = 6;
    private static final int BUDGET = 2;

    @TempDir
    Path tmp;

    private URI base;
    private String rootId;

    @BeforeEach
    void persistModel() {
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = manager();
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("library.xmi"));
        monolith.getContents().add(SampleLibrary.build(BRANCHES, 4));
        rootId = builder.partition(monolith).id();
        builder.save();
    }

    @Test
    void aWholeModelPassValidatesAsWithoutABudget() {
        List<String> unbounded = problems(validate(manager().attachModel(rootId).root()));

        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(BUDGET);
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        Diagnostic diagnostic;
        try (DefaultEvictionManager.Suspension whole = eviction.suspend()) {
            diagnostic = validate(root);
            assertEquals(1 + BRANCHES, resident(session), "every partition stays resident during the pass");
        }
        assertEquals(unbounded, problems(diagnostic), "the same diagnostics as with no budget");
        assertTrue(resident(session) <= BUDGET, "closing the scope evicts back to the budget: " + resident(session));
        assertFalse(eviction.isSuspended());
    }

    /** Why the scope is needed: the same validation without it, under the budget, differs. */
    @Test
    void withoutTheScopeValidationUnderABudgetReportsProblemsThatAreNot() {
        List<String> unbounded = problems(validate(manager().attachModel(rootId).root()));

        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(BUDGET);
        session.installEviction(eviction);
        assertNotEquals(unbounded, problems(validate(session.attachModel(rootId).root())));
    }

    @Test
    void scopesNestAndEvictionResumesWhenTheLastCloses() {
        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(BUDGET);
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();

        DefaultEvictionManager.Suspension outer = eviction.suspend();
        DefaultEvictionManager.Suspension inner = eviction.suspend();
        EcoreUtil.resolveAll(root);
        assertEquals(1 + BRANCHES, resident(session), "no load evicts while suspended");
        eviction.onMemoryPressure();
        assertEquals(1 + BRANCHES, resident(session), "nor does an explicit pass");

        inner.close();
        inner.close(); // closing twice does nothing
        assertTrue(eviction.isSuspended(), "the outer scope is still open");
        assertEquals(1 + BRANCHES, resident(session));

        outer.close();
        assertFalse(eviction.isSuspended());
        assertTrue(resident(session) <= BUDGET, "the last close evicts back to the budget: " + resident(session));
    }

    /** As the guide shows it: resolve everything, then EMF's default validator, which walks without resolving. */
    private static Diagnostic validate(EObject root) {
        EcoreUtil.resolveAll(root);
        return Diagnostician.INSTANCE.validate(root);
    }

    private static List<String> problems(Diagnostic diagnostic) {
        List<String> problems = new ArrayList<>();
        for (Diagnostic child : diagnostic.getChildren()) {
            problems.add(child.getSeverity() + " " + child.getSource() + "#" + child.getCode());
        }
        problems.sort(null);
        return problems;
    }

    private static long resident(DefaultPartitionManager manager) {
        return manager.partitions().stream().filter(Partition::isLoaded).count();
    }

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(ExtlibPackage.Literals.LIBRARY__BRANCHES).build());
        return m;
    }
}
