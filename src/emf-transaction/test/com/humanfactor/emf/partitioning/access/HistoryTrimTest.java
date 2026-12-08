// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAnnotation;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.transaction.RecordingCommand;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalEditingDomain;
import org.junit.jupiter.api.Test;

/**
 * The history drops its oldest commands while it holds more partitions than its limit. Once every command in it
 * is undone, the oldest is the next to redo, and the others cannot be redone without it: the history drops them
 * all. It dropped the oldest alone, moving EMF's index of the top command below -1, and the next command failed in
 * EMF's stack and rolled back (finding 64, found by the confirmatory equivalence gate: two commands undone, then a
 * merge that moved their objects into more partitions). Compiled and run only under the {@code emf-transaction}
 * profile.
 */
class HistoryTrimTest {

    private final EAnnotation object = EcoreFactory.eINSTANCE.createEAnnotation();
    private final TransactionalEditingDomain domain = EmfTransactionModelAccessStrategy.newEditingDomain(model(object));
    private final HistoryCommandStack stack = (HistoryCommandStack) domain.getCommandStack();
    /** The partitions the history's objects are in, as the stub answers: what each new hold is given. */
    private Supplier<Set<String>> where;
    private int held;

    /** A resource set holding {@code object}, filled before the editing domain guards it. */
    private static ResourceSetImpl model(EAnnotation object) {
        ResourceSetImpl resourceSet = new ResourceSetImpl();
        Resource resource = new ResourceImpl(URI.createURI("mem:/trim.xmi"));
        resource.getContents().add(object);
        resourceSet.getResources().add(resource);
        return resourceSet;
    }

    HistoryTrimTest() {
        stack.bind(new PartitionHolds() {
            @Override
            public Set<String> partitionIdsOf(Collection<?> notifiers) {
                return where.get();
            }

            @Override
            public Runnable hold(Set<String> partitionIds) {
                return () -> { };
            }

            @Override
            public boolean readFailedUnreported() {
                return false;
            }
        });
        stack.setPartitionLimit(2);
    }

    private void execute(String source) throws Exception {
        held++;
        String id = "p" + held;
        where = () -> Set.of(id);
        stack.execute(new RecordingCommand(domain, "set " + source) {
            @Override
            protected void doExecute() {
                object.setSource(source);
            }
        }, Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE));
    }

    @Test
    void trimmingAHistoryWhoseCommandsAreAllUndoneDropsThemAll() throws Exception {
        execute("a");
        execute("b");
        stack.undo();
        stack.undo();
        assertFalse(stack.canUndo());
        assertTrue(stack.canRedo(), "two commands to redo");

        where = () -> Set.of("x" + System.nanoTime(), "y" + System.nanoTime()); // a merge spread their objects out
        stack.refresh(); // four partitions held, over the limit of two

        assertFalse(stack.canRedo(), "the commands to redo are dropped together");
        assertEquals(Set.of(), stack.heldPartitionIds());
        execute("c");
        assertTrue(stack.canUndo(), "and the next command runs, and can be undone");
        assertEquals("c", object.getSource());
    }
}
