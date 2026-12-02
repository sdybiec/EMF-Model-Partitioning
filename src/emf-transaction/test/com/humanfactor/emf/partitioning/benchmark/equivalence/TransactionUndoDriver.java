// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.util.Map;

import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.transaction.RecordingCommand;
import org.eclipse.emf.transaction.RollbackException;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalCommandStack;
import org.eclipse.emf.transaction.TransactionalEditingDomain;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.access.ModelAccessStrategy;

/** {@link UndoDriver} on EMF Transaction; loaded by name, as it compiles only with {@code -Pemf-transaction}. */
final class TransactionUndoDriver implements UndoDriver {

    @Override
    public Object domainOver(ResourceSet resourceSet) {
        return TransactionalEditingDomain.Factory.INSTANCE.createEditingDomain(resourceSet);
    }

    @Override
    public Object domainOf(ModelAccessStrategy access) {
        return ((EmfTransactionModelAccessStrategy) access).editingDomain();
    }

    @Override
    public void setUndoHistoryPartitionLimit(ModelAccessStrategy access, int limit) {
        ((EmfTransactionModelAccessStrategy) access).setUndoHistoryPartitionLimit(limit);
    }

    @Override
    public void execute(Object domain, Runnable edit) {
        TransactionalEditingDomain editing = (TransactionalEditingDomain) domain;
        try {
            ((TransactionalCommandStack) editing.getCommandStack()).execute(new RecordingCommand(editing, "edit") {
                @Override
                protected void doExecute() {
                    edit.run();
                }
            }, Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (RollbackException e) {
            throw new IllegalStateException("the command rolled back", e);
        }
    }

    @Override
    public boolean canUndo(Object domain) {
        return ((TransactionalEditingDomain) domain).getCommandStack().canUndo();
    }

    @Override
    public boolean canRedo(Object domain) {
        return ((TransactionalEditingDomain) domain).getCommandStack().canRedo();
    }

    @Override
    public void undo(Object domain) {
        ((TransactionalEditingDomain) domain).getCommandStack().undo();
    }

    @Override
    public void redo(Object domain) {
        ((TransactionalEditingDomain) domain).getCommandStack().redo();
    }
}
