// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import org.eclipse.emf.common.command.BasicCommandStack;
import org.eclipse.emf.common.command.CommandStack;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.edit.command.SetCommand;
import org.eclipse.emf.edit.domain.AdapterFactoryEditingDomain;
import org.eclipse.emf.edit.provider.ComposedAdapterFactory;
import org.eclipse.emf.edit.provider.IItemPropertyDescriptor;
import org.eclipse.emf.edit.provider.IItemPropertySource;
import org.eclipse.emf.edit.provider.ReflectiveItemProviderAdapterFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.PartitionLifecycleListener;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Findings E1 and E2 of the editor harness (docs/research/proposal-eviction-events.md, §9), as an editor built on
 * EMF.Edit meets them, and the adaptations ADR 0019's events allow. The editor keeps a selection, the user browses
 * elsewhere until the selection's partition is evicted, then reads the selection's properties and sets its name
 * through the command stack.
 *
 * <ul>
 *   <li>Unadapted, the edit is lost: the command throws {@code StaleObjectException} inside {@code BasicCommandStack},
 *       which only logs it (E1), and the properties come from the dead copy (E2).</li>
 *   <li>With an {@link EvictionAdvisor} that reports the selection's partition in use, it is not evicted.</li>
 *   <li>With {@code current}, the editor re-resolves its selection before it builds the command.</li>
 *   <li>With a {@link PartitionLifecycleListener}, the editor replaces its selection when its partition goes.</li>
 * </ul>
 * In each adapted case the properties are read from the live object and the edit is stored.
 */
class EditorAdaptationTest {

    private static final int BRANCHES = 6;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;

    /** One editor session: its manager, editing domain and selection. */
    private final class Editor {
        final DefaultPartitionManager manager;
        final DefaultEvictionManager eviction = new DefaultEvictionManager();
        final ComposedAdapterFactory adapterFactory =
                new ComposedAdapterFactory(new ReflectiveItemProviderAdapterFactory());
        final AdapterFactoryEditingDomain domain;
        final EObject root;
        EObject selection;
        String selectedPartition;

        Editor(int budget) {
            manager = LibraryManagers.branchFragmenting(base, mm);
            eviction.setResidentBudget(budget);
            manager.installEviction(eviction);
            domain = new AdapterFactoryEditingDomain(adapterFactory, new BasicCommandStack(), manager.resourceSet());
            root = manager.attachModel(rootId).root();
        }

        void select(int branch) {
            selection = mm.many(root, mm.branches).get(branch);
            selectedPartition = manager.partitionOf(selection).id();
        }

        /** Read every other branch, as a user browsing the tree would: the selection's partition is evicted. */
        void browseElsewhere(int selected) {
            for (int b = 0; b < BRANCHES; b++) {
                if (b != selected) {
                    mm.getName(mm.many(root, mm.branches).get(b));
                }
            }
        }

        /** The selection's name, as the properties view shows it. */
        String shownName() {
            IItemPropertySource source = (IItemPropertySource) adapterFactory.adapt(selection, IItemPropertySource.class);
            for (IItemPropertyDescriptor descriptor : source.getPropertyDescriptors(selection)) {
                if (descriptor.getFeature(selection) == nameOf(selection)) {
                    return String.valueOf(descriptor.getLabelProvider(selection)
                            .getText(descriptor.getPropertyValue(selection)));
                }
            }
            throw new AssertionError("no name property");
        }

        CommandStack stack() {
            return domain.getCommandStack();
        }

        void rename(String name) {
            stack().execute(SetCommand.create(domain, selection, nameOf(selection), name));
        }
    }

    private EAttribute nameOf(EObject object) {
        return (EAttribute) object.eClass().getEStructuralFeature("name");
    }

    private void saveLibrary() {
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int b = 0; b < BRANCHES; b++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "Branch " + b);
            mm.add(library, mm.branches, branch);
        }
        monolith.getContents().add(library);
        rootId = builder.partition(monolith).id();
        builder.save();
    }

    /** The branch's name as stored: read by a fresh manager. */
    private String storedName(int branch) {
        DefaultPartitionManager reader = LibraryManagers.branchFragmenting(base, mm);
        return mm.getName(mm.many(reader.attachModel(rootId).root(), mm.branches).get(branch));
    }

    /** Runs the editor's script with {@code adapt} applied once the editor is open; what the user saw. */
    private List<String> script(int budget, BiConsumer<Editor, Runnable> adapt) {
        saveLibrary();
        Editor editor = new Editor(budget);
        List<String> seen = new ArrayList<>();
        editor.select(0);
        adapt.accept(editor, () -> editor.browseElsewhere(0));
        seen.add("dead copy " + editor.selection.eIsProxy());
        seen.add("shown " + editor.shownName());
        editor.rename("Renamed");
        seen.add("can undo " + editor.stack().canUndo());
        editor.manager.save();
        seen.add("stored " + storedName(0));
        return seen;
    }

    @Test
    void anAdvisorYieldsUnderABudgetWithNoHeadroom() {
        List<String> seen = script(2, (editor, browse) -> {
            editor.eviction.setAdvisor(partition -> partition.id().equals(editor.selectedPartition));
            browse.run();
        });
        assertEquals("dead copy true", seen.get(0), "nothing else could go, so the selection's partition did");
    }

    @Test
    void unadaptedTheEditIsLostAndThePropertiesComeFromTheDeadCopy() {
        assertEquals(List.of("dead copy true", "shown Branch 0", "can undo false", "stored Branch 0"),
                script(2, (editor, browse) -> browse.run()));
    }

    /**
     * Under a budget of four. Advice yields when a pass has nothing else to evict, which a budget of two, the root
     * and one branch, leaves it: the advisor needs headroom (ADR 0019).
     */
    @Test
    void anAdvisorKeepsTheSelectionLoaded() {
        List<String> seen = script(4, (editor, browse) -> {
            // snippet:start advisor
            editor.eviction.setAdvisor(partition -> partition.id().equals(editor.selectedPartition));
            // snippet:end advisor
            browse.run();
        });
        assertEquals(List.of("dead copy false", "shown Branch 0", "can undo true", "stored Renamed"), seen);
    }

    @Test
    void currentReResolvesTheSelectionBeforeTheCommand() {
        List<String> seen = script(2, (editor, browse) -> {
            browse.run();
            assertTrue(editor.selection.eIsProxy(), "evicted, as unadapted");
            // snippet:start current
            editor.selection = editor.manager.current(editor.selection); // before building the command
            // snippet:end current
        });
        assertEquals(List.of("dead copy false", "shown Branch 0", "can undo true", "stored Renamed"), seen);
    }

    @Test
    void aListenerReplacesTheSelectionWhenItsPartitionGoes() {
        int[] replaced = {0};
        List<String> seen = script(2, (editor, browse) -> {
            // snippet:start listener
            editor.manager.addLifecycleListener(new PartitionLifecycleListener() {
                @Override
                public void evicted(List<Partition> partitions) {
                    if (partitions.stream().anyMatch(p -> p.id().equals(editor.selectedPartition))) {
                        editor.selection = editor.manager.current(editor.selection);
                        replaced[0]++;
                    }
                }
            });
            // snippet:end listener
            browse.run();
        });
        assertFalse(replaced[0] == 0, "the listener was told the selection's partition went");
        assertEquals(List.of("dead copy false", "shown Branch 0", "can undo true", "stored Renamed"), seen);
    }
}
