// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.humanfactor.emf.partitioning.edit.LibraryFixture;
import com.humanfactor.emf.partitioning.edit.ReportingCommandStack;
import com.humanfactor.emf.partitioning.edit.TesseraEditingDomain;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.edit.command.SetCommand;
import org.eclipse.emf.edit.domain.AdapterFactoryEditingDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The kit finds an editor's lost edit under a budget, and nothing once the editor uses Tessera's editing domain. */
class EvictionTestKitTest {

    @TempDir
    Path dir;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    private EvictionTestKit kit() {
        // snippet:start test-kit
        return EvictionTestKit.builder()
                .model(() -> LibraryFixture.model(mm))
                .manager(base -> LibraryManagers.branchFragmenting(base, mm))
                .budgets(2, 8)
                .directory(dir);
        // snippet:end test-kit
    }

    /** An editor keeps branch 0 selected, browses the others, renames its selection, and saves. */
    private EvictionTestKit.Script editor(boolean tesseraDomain) {
        // snippet:start test-kit-script
        return session -> {
            AdapterFactoryEditingDomain domain = tesseraDomain && session.partitioned()
                    ? new TesseraEditingDomain(LibraryFixture.adapterFactory(), ReportingCommandStack.rethrowing(),
                            session.manager())
                    : new AdapterFactoryEditingDomain(LibraryFixture.adapterFactory(),
                            ReportingCommandStack.rethrowing(), session.resourceSet());
            List<EObject> branches = mm.many(session.root(), mm.branches);
            EObject selected = branches.get(0);
            session.observe("selection shown", () -> mm.getName(selected));
            session.step("browse", () -> branches.forEach(mm::getName));
            session.step("rename", () -> domain.getCommandStack().execute(SetCommand.create(domain, selected,
                    selected.eClass().getEStructuralFeature("name"), "Renamed")));
            session.save();
            EObject reopened = session.reopen();
            session.observe("after reopening", () -> mm.getName(mm.many(reopened, mm.branches).get(0)));
        };
        // snippet:end test-kit-script
    }

    @Test
    void aPlainEditingDomainLosesTheEditUnderTheSmallBudget() {
        EvictionTestKit.Report report = kit().run(editor(false));

        assertTrue(report.differences("Tessera").isEmpty(), "no eviction, no difference");
        assertTrue(report.differences("Tessera, budget 8").isEmpty(), "room for the whole library: nothing evicted");
        Set<String> what = report.differences("Tessera, budget 2").stream()
                .map(EvictionTestKit.Difference::what).collect(Collectors.toSet());
        assertEquals(Set.of("rename", "after reopening", "stored model"), what);
        EvictionTestKit.Difference rename = report.differences("Tessera, budget 2").stream()
                .filter(d -> d.what().equals("rename")).findFirst().orElseThrow();
        assertEquals("done", rename.expected());
        assertEquals("threw StaleObjectException", rename.actual());

        assertTrue(report.toMarkdown().contains("**threw StaleObjectException**"));
        AssertionError error = assertThrows(AssertionError.class, report::assertNoDifferences);
        assertTrue(error.getMessage().contains("Tessera, budget 2: rename"));
    }

    @Test
    void tesserasEditingDomainKeepsTheEditInEveryCell() {
        EvictionTestKit.Report report = kit().run(editor(true));
        report.assertNoDifferences();
        assertEquals(4, report.results().size(), "one resource, Tessera, and two budgets");
        assertEquals("Renamed", report.results().get(3).observations().stream()
                .filter(e -> e.getKey().equals("after reopening")).findFirst().orElseThrow().getValue());
    }

    @Test
    void theStoredModelIsComparedObjectByObject() {
        EvictionTestKit.Report report = kit().run(session -> {
            if (session.partitioned()) {
                mm.setName(mm.many(session.root(), mm.branches).get(5), "Only under Tessera");
            }
            session.save();
        });
        assertFalse(report.differences("Tessera").isEmpty());
        assertTrue(report.differences("Tessera").stream().allMatch(d -> d.what().equals("stored model")));
        assertTrue(report.differences("Tessera").stream()
                .anyMatch(d -> d.actual().contains("/branches[5] : Branch | name=Only under Tessera")));
    }
}
