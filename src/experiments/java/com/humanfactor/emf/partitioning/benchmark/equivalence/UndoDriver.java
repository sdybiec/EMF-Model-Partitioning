// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import org.eclipse.emf.ecore.resource.ResourceSet;

import com.humanfactor.emf.partitioning.access.ModelAccessStrategy;

/**
 * Editing as commands, and undoing and redoing them, on an EMF Transaction editing domain: what the arms of an
 * {@link EquivalenceRun.Access#EMF_TRANSACTION EMF_TRANSACTION} cell need for {@code UNDO} and {@code REDO}. EMF
 * Transaction is compiled only with {@code -Pemf-transaction}, and a command subclasses one of its classes, so the
 * implementation lives in that profile's test sources and is looked up by name ({@link #load}).
 */
interface UndoDriver {

    /** The implementation's class, in {@code src/emf-transaction/test}. */
    String IMPLEMENTATION = "com.humanfactor.emf.partitioning.benchmark.equivalence.TransactionUndoDriver";

    /** The driver, or {@code null} without {@code -Pemf-transaction}. */
    static UndoDriver load() {
        try {
            return (UndoDriver) Class.forName(IMPLEMENTATION).getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    /** A new editing domain over the monolith's {@code resourceSet}: EMF Transaction's own, no partitions. */
    Object domainOver(ResourceSet resourceSet);

    /** The editing domain of a partition manager's EMF Transaction access strategy. */
    Object domainOf(ModelAccessStrategy access);

    /** Keep at most {@code limit} partitions resident for the undo history of the strategy's domain. */
    void setUndoHistoryPartitionLimit(ModelAccessStrategy access, int limit);

    /** Run {@code edit} as a command on the domain's command stack, as an application does. */
    void execute(Object domain, Runnable edit);

    boolean canUndo(Object domain);

    boolean canRedo(Object domain);

    void undo(Object domain);

    void redo(Object domain);
}
