// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.util.Map;
import java.util.function.Supplier;

import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.transaction.RecordingCommand;
import org.eclipse.emf.transaction.RollbackException;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalCommandStack;
import org.eclipse.emf.transaction.TransactionalEditingDomain;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.access.ModelAccessStrategy;

/**
 * {@link WorkloadAccess} in an EMF Transaction editing domain: each read in a read transaction, each edit a
 * {@link RecordingCommand} on the domain's command stack, recording undo, as an application's edits are. Without
 * EMF Validation on commit, in every mode alike: the scenarios register no constraints, and Tessera's own writes
 * skip it too. Loaded by name ({@link WorkloadAccess#TRANSACTIONAL}).
 */
public final class TransactionalWorkloadAccess implements WorkloadAccess {

    private static final Map<String, Boolean> EDIT = Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE);

    private final TransactionalEditingDomain domain;

    private TransactionalWorkloadAccess(TransactionalEditingDomain domain) {
        this.domain = domain;
    }

    /** EMF Transaction's own editing domain over {@code resourceSet}: the monolith's and the hand-split's. */
    public static WorkloadAccess over(ResourceSet resourceSet) {
        return new TransactionalWorkloadAccess(TransactionalEditingDomain.Factory.INSTANCE.createEditingDomain(resourceSet));
    }

    /** The editing domain of Tessera's EMF Transaction access {@code strategy}. */
    public static WorkloadAccess of(ModelAccessStrategy strategy) {
        return new TransactionalWorkloadAccess(((EmfTransactionModelAccessStrategy) strategy).editingDomain());
    }

    @Override
    public <T> T read(Supplier<T> read) {
        Object[] result = new Object[1];
        try {
            domain.runExclusive(() -> result[0] = read.get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("read transaction interrupted", e);
        }
        @SuppressWarnings("unchecked")
        T typed = (T) result[0];
        return typed;
    }

    @Override
    public void edit(Runnable edit) {
        try {
            ((TransactionalCommandStack) domain.getCommandStack()).execute(new RecordingCommand(domain, "edit") {
                @Override
                protected void doExecute() {
                    edit.run();
                }
            }, EDIT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("edit interrupted", e);
        } catch (RollbackException e) {
            throw new IllegalStateException("the edit rolled back", e);
        }
    }
}
