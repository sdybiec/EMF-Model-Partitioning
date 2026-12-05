// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.transaction.RecordingCommand;
import org.eclipse.emf.transaction.RollbackException;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalEditingDomain;
import org.junit.jupiter.api.Test;

/**
 * A command in which a partition read failed rolls back, whatever it recorded (finding 56). The access strategy's
 * veto rolls back such a transaction, but EMF Transaction asks a pre-commit listener only when the transaction
 * recorded a change its filter lets through. Found where a command's only change was made through the unresolved
 * proxy of a partition the object store could not read: the transaction recorded a touch alone, committed, and the
 * application, told of the read but not of a rollback, did not make its change again. The equivalence harness's
 * regression case {@code edit-through-failed-read-records-nothing.seq} replays it end to end. Compiled and run only
 * under the {@code emf-transaction} profile.
 */
class CommandReadFailureTest {

    private final TransactionalEditingDomain domain = EmfTransactionModelAccessStrategy.newEditingDomain(new ResourceSetImpl());
    private final HistoryCommandStack stack = (HistoryCommandStack) domain.getCommandStack();
    private final AtomicBoolean readFailed = new AtomicBoolean();

    CommandReadFailureTest() {
        stack.bind(new PartitionHolds() {
            @Override
            public Set<String> partitionIdsOf(Collection<?> notifiers) {
                return Set.of();
            }

            @Override
            public Runnable hold(Set<String> partitionIds) {
                return () -> { };
            }

            @Override
            public boolean readFailedUnreported() {
                return readFailed.get();
            }
        });
    }

    /** A command that changes nothing, in which a read fails if {@code fails}. */
    private void execute(boolean fails) throws InterruptedException, RollbackException {
        stack.execute(new RecordingCommand(domain, "edit") {
            @Override
            protected void doExecute() {
                readFailed.set(fails); // as Tessera records a read EMF's proxy resolution hid
            }
        }, Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE));
    }

    @Test
    void aCommandInWhichAReadFailedRollsBackThoughItRecordedNothing() throws Exception {
        assertThrows(RollbackException.class, () -> execute(true), "it rolled back, and says so");
        assertFalse(stack.canUndo(), "and the stack did not keep it");

        readFailed.set(false); // reported, as the operation that ends the command reports it
        execute(false);
        assertTrue(stack.canUndo(), "made again, it commits");
    }
}
