// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.transaction.RecordingCommand;
import org.eclipse.emf.transaction.RollbackException;
import org.eclipse.emf.transaction.impl.InternalTransactionalEditingDomain;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalCommandStack;
import org.eclipse.emf.transaction.TransactionalEditingDomain;

import com.humanfactor.emf.partitioning.maintenance.DeltaSource;

/**
 * EMF Transaction {@link ModelAccessStrategy} (spec §11.3) — the batched, transactional
 * counterpart to {@link PlainModelAccessStrategy}. Reads run inside a read transaction
 * (so lazy proxy resolution during navigation is permitted, §7.1); writes run as a
 * {@code RecordingCommand} on the transactional command stack (atomic, rollback-able,
 * §11.3 Layer-1); the change source delivers a deduped batch of deltas per commit.
 *
 * <p><b>Opt-in:</b> compiled only under the {@code emf-transaction} Maven profile, since
 * EMF Transaction is an Eclipse p2 bundle. The default build uses the plain strategy.
 *
 * <p>Integration note: enforcement runs immediately after a write's commit boundary here.
 * A manager that wants domain-driven enforcement can instead register a post-commit
 * trigger; this class keeps the same {@code onCommitBoundary} contract as the plain path.
 */
public final class EmfTransactionModelAccessStrategy implements ModelAccessStrategy {

    private final TransactionalEditingDomain domain;
    private final TransactionChangeSource changeSource = new TransactionChangeSource();
    private Runnable enforcement = () -> { };

    public EmfTransactionModelAccessStrategy(TransactionalEditingDomain domain) {
        this.domain = Objects.requireNonNull(domain, "domain");
        domain.addResourceSetListener(changeSource);
    }

    /** Create a strategy over a new transactional editing domain wrapping {@code resourceSet}. */
    public static EmfTransactionModelAccessStrategy over(ResourceSet resourceSet) {
        return new EmfTransactionModelAccessStrategy(
                TransactionalEditingDomain.Factory.INSTANCE.createEditingDomain(resourceSet));
    }

    public TransactionalEditingDomain editingDomain() {
        return domain;
    }

    @Override
    public AccessMode mode() {
        return AccessMode.EMF_TRANSACTION;
    }

    @Override
    public <T> T read(Supplier<T> action) {
        Object[] result = new Object[1];
        try {
            domain.runExclusive(() -> result[0] = action.get()); // read transaction
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("read transaction interrupted", e);
        }
        @SuppressWarnings("unchecked")
        T typed = (T) result[0];
        return typed;
    }

    @Override
    public void write(Runnable action) {
        TransactionalCommandStack stack = (TransactionalCommandStack) domain.getCommandStack();
        try {
            // Skip EMF Validation on commit — partitioning does not use the model
            // validation service, and it keeps the runtime dependency set minimal.
            stack.execute(new RecordingCommand(domain) {
                @Override
                protected void doExecute() {
                    action.run();
                }
            }, Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("write transaction interrupted", e);
        } catch (RollbackException e) {
            throw new IllegalStateException("write transaction rolled back", e);
        }
    }

    /**
     * Whether a read-write transaction is active on this domain: its notifications reach the change source only
     * at commit (a post-commit listener).
     */
    @Override
    public boolean hasUndeliveredChanges() {
        Transaction active = ((InternalTransactionalEditingDomain) domain).getActiveTransaction();
        return active != null && !active.isReadOnly() && active.getOwner() == Thread.currentThread();
    }

    @Override
    public DeltaSource changeSource() {
        return changeSource;
    }

    @Override
    public void onCommitBoundary(Runnable enforcement) {
        this.enforcement = Objects.requireNonNull(enforcement, "enforcement");
    }

    @Override
    public void startObserving(ResourceSet resourceSet) {
        // The change source is already registered on the editing domain; nothing to do.
    }

    @Override
    public void fireCommitBoundary() {
        write(enforcement); // run enforcement inside a write transaction (§6.3)
    }
}
