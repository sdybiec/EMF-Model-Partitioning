// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.edit.provider.ComposedAdapterFactory;
import org.eclipse.emf.transaction.RollbackException;
import org.eclipse.emf.transaction.impl.InternalTransaction;
import org.eclipse.emf.transaction.impl.InternalTransactionalEditingDomain;
import org.eclipse.emf.transaction.impl.TransactionChangeRecorder;
import org.eclipse.emf.transaction.impl.TransactionalEditingDomainImpl;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalEditingDomain;

import com.humanfactor.emf.partitioning.maintenance.DeltaSource;

/**
 * EMF Transaction {@link ModelAccessStrategy} (spec §11.3) — the batched, transactional
 * counterpart to {@link PlainModelAccessStrategy}. Reads run inside a read transaction
 * (so lazy proxy resolution during navigation is permitted, §7.1); the manager's own writes
 * run inside a write transaction (atomic, rolled back on failure, §11.3 Layer-1); the change
 * source delivers a deduped batch of deltas per commit.
 *
 * <p><b>Undo.</b> The application's edits are its own commands on the editing domain's command
 * stack, and undoing them is its business. The manager's writes (a save's maintenance and the
 * save, a split, a merge) are not commands: they record no undo, and are never on the
 * application's undo stack, so its {@code undo()} undoes its own last command, never the
 * manager's work, which the next save reconciles like any edit. The domain's command stack, a
 * {@link HistoryCommandStack}, keeps the partitions its undo history changed resident, up to
 * {@linkplain #setUndoHistoryPartitionLimit a limit}, so that an undo is not lost to eviction.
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

    /** Create a strategy over a new transactional editing domain wrapping {@code resourceSet} ({@link #newEditingDomain}). */
    public static EmfTransactionModelAccessStrategy over(ResourceSet resourceSet) {
        return new EmfTransactionModelAccessStrategy(newEditingDomain(resourceSet));
    }

    /**
     * A transactional editing domain over {@code resourceSet}, as EMF Transaction's factory creates one (and
     * registered with it), whose command stack is a {@link HistoryCommandStack}: it keeps the partitions its undo
     * history changed resident, up to a limit, so that an undo is not lost to eviction. An application that
     * creates its own domain for a partitioned resource set should create it here; on a domain with another
     * command stack, undo is unsafe once a partition the history changed is evicted.
     */
    public static TransactionalEditingDomain newEditingDomain(ResourceSet resourceSet) {
        TransactionalEditingDomainImpl domain = new TransactionalEditingDomainImpl(
                new ComposedAdapterFactory(ComposedAdapterFactory.Descriptor.Registry.INSTANCE),
                new HistoryCommandStack(), resourceSet) {
            @Override
            protected TransactionChangeRecorder createChangeRecorder(ResourceSet recorded) {
                return new PartitionAwareRecorder(this, recorded);
            }
        };
        if (TransactionalEditingDomain.Factory.INSTANCE instanceof TransactionalEditingDomainImpl.FactoryImpl factory) {
            factory.mapResourceSet(domain); // as the factory does, so TransactionUtil finds the domain
        }
        return domain;
    }

    /**
     * EMF Transaction's change recorder, recording what a proxy in a list of cross-partition references stands for,
     * where that matters. In a partitioned model such a list holds proxies, and when an edit's inverse update removed
     * one (setting a book's author removes the book from its old writer's books, matching the book to a proxy for
     * it), EMF recorded the proxy as the removed value. Undoing the edit then restored the proxy, and the opposite
     * end, restored too, added the live object beside it: the list held the object twice. A monolith has no
     * proxies. So for a reference with an opposite, a removed or replaced proxy is recorded as the object it stands
     * for, if that is loaded (then the undo's re-add finds it in place), and a {@code RESOLVE}, which is not an
     * edit, is not recorded at all.
     */
    private static final class PartitionAwareRecorder extends TransactionChangeRecorder {

        PartitionAwareRecorder(InternalTransactionalEditingDomain domain, ResourceSet resourceSet) {
            super(domain, resourceSet);
        }

        @Override
        public void notifyChanged(Notification notification) {
            super.notifyChanged(withLoadedOldValue(notification));
        }

        @Override
        protected boolean shouldRecord(EStructuralFeature feature, EReference containment, Notification notification,
                                       EObject eObject) {
            return notification.getEventType() != Notification.RESOLVE
                    && super.shouldRecord(feature, containment, notification, eObject);
        }

        /** {@code notification}, its old value the loaded object a proxy stood for, where that is so and matters. */
        private static Notification withLoadedOldValue(Notification notification) {
            int type = notification.getEventType();
            if ((type != Notification.REMOVE && type != Notification.SET && type != Notification.REMOVE_MANY)
                    || !(notification.getFeature() instanceof EReference reference) || reference.getEOpposite() == null
                    || reference.isContainment() || !(notification.getNotifier() instanceof InternalEObject notifier)) {
                return notification;
            }
            Object oldValue = notification.getOldValue();
            Object loaded;
            if (type == Notification.REMOVE_MANY && oldValue instanceof java.util.List<?> removed) {
                java.util.List<Object> values = new java.util.ArrayList<>(removed.size());
                boolean changed = false;
                for (Object value : removed) {
                    Object live = loadedFor(value, notifier, reference);
                    changed |= live != value;
                    values.add(live);
                }
                loaded = changed ? values : oldValue;
            } else {
                loaded = loadedFor(oldValue, notifier, reference);
            }
            if (loaded == oldValue) {
                return notification;
            }
            return new org.eclipse.emf.ecore.impl.ENotificationImpl(notifier, type, reference, loaded,
                    notification.getNewValue(), notification.getPosition(), notification.wasSet());
        }

        /**
         * The loaded object {@code value} stands for if it is a proxy whose target is loaded, wherever the proxy's URI
         * says it is, and the edit reached that object; else {@code value}.
         */
        private static Object loadedFor(Object value, InternalEObject context, EReference reference) {
            if (!(value instanceof InternalEObject proxy) || !proxy.eIsProxy() || context.eResource() == null
                    || context.eResource().getResourceSet() == null) {
                return value;
            }
            // Asked of the resource set, not read off the URI: a proxy keeps the URI it was made with when its object
            // moves, and the partitioning resource set finds the object where it is now (design review, section 11).
            // Without loading anything: a proxy to an unloaded partition is undone as a proxy.
            ResourceSet resourceSet = context.eResource().getResourceSet();
            EObject live = resourceSet.getEObject(proxy.eProxyURI(), false);
            if (live == null || live.eIsProxy()) {
                return value;
            }
            // The edit reached the loaded object only if its opposite end no longer refers to the notifier. An edit
            // made through the proxy, its target loaded but not resolved here (it could not be read at the time),
            // updated the proxy's opposite end instead and left the loaded object as it was: undoing it must restore
            // the proxy, or the undo adds the notifier to the loaded object a second time.
            return refersTo(live, reference.getEOpposite(), context, resourceSet) ? value : live;
        }

        /** Whether {@code holder}'s {@code reference} holds {@code target}, or a proxy the resource set finds it for. */
        private static boolean refersTo(EObject holder, EReference reference, EObject target, ResourceSet resourceSet) {
            Object held = holder.eGet(reference, false);
            java.util.Iterator<?> values = !reference.isMany() ? java.util.Collections.singletonList(held).iterator()
                    : held instanceof org.eclipse.emf.ecore.util.InternalEList<?> list ? list.basicIterator()
                    : ((java.util.List<?>) held).iterator();
            while (values.hasNext()) {
                Object each = values.next();
                if (each == target || each instanceof InternalEObject other && other.eIsProxy()
                        && resourceSet.getEObject(other.eProxyURI(), false) == target) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Keep at most {@code limit} partitions resident for the undo history ({@link HistoryCommandStack}), dropping its
     * oldest commands when it would hold more ({@link HistoryCommandStack#DEFAULT_PARTITION_LIMIT} by default).
     *
     * @throws IllegalStateException if the editing domain's command stack is not a {@link HistoryCommandStack}
     */
    public void setUndoHistoryPartitionLimit(int limit) {
        history().setPartitionLimit(limit);
    }

    /** The undo history's partition limit ({@link #setUndoHistoryPartitionLimit}). */
    public int undoHistoryPartitionLimit() {
        return history().partitionLimit();
    }

    /**
     * Turn undo off, or back on, for every transaction on the editing domain: off, EMF Transaction records nothing
     * ({@code OPTION_NO_UNDO} becomes a default transaction option), so no command can be undone, the history holds
     * no partition resident, and editing a list of proxies no longer loads their partitions (the change recorder
     * reads a changed list resolved, to record its old value). Turning it off flushes the history. A transaction
     * started with {@code OPTION_NO_UNDO} set to {@code false} records all the same. On by default.
     */
    public void setUndoEnabled(boolean enabled) {
        TransactionalEditingDomain.DefaultOptions defaults = defaults();
        Map<Object, Object> options = new HashMap<>(defaults.getDefaultTransactionOptions());
        if (enabled) {
            options.remove(Transaction.OPTION_NO_UNDO);
        } else {
            options.put(Transaction.OPTION_NO_UNDO, Boolean.TRUE);
        }
        defaults.setDefaultTransactionOptions(options);
        if (!enabled) {
            domain.getCommandStack().flush();
        }
    }

    /** Whether transactions on the editing domain record undo ({@link #setUndoEnabled}). */
    public boolean isUndoEnabled() {
        return !Boolean.TRUE.equals(defaults().getDefaultTransactionOptions().get(Transaction.OPTION_NO_UNDO));
    }

    private TransactionalEditingDomain.DefaultOptions defaults() {
        if (domain instanceof TransactionalEditingDomain.DefaultOptions defaults) {
            return defaults;
        }
        throw new IllegalStateException("the editing domain does not take default transaction options: " + domain);
    }

    private HistoryCommandStack history() {
        if (domain.getCommandStack() instanceof HistoryCommandStack history) {
            return history;
        }
        throw new IllegalStateException("the editing domain's command stack is not a HistoryCommandStack;"
                + " create the domain with EmfTransactionModelAccessStrategy.newEditingDomain");
    }

    /** The undo history's objects may be in other partitions now: hold those. */
    @Override
    public void onRepartitioned() {
        if (domain.getCommandStack() instanceof HistoryCommandStack history) {
            history.refresh();
        }
    }

    /** The undo history drops the commands it could no longer undo or redo on the reloaded partitions. */
    @Override
    public void onReloaded(java.util.Set<String> partitionIds) {
        if (domain.getCommandStack() instanceof HistoryCommandStack history) {
            history.forget(partitionIds);
        }
    }

    /** Hold the undo history's partitions resident through the manager, where the command stack can. */
    @Override
    public void attach(PartitionHolds holds) {
        if (domain.getCommandStack() instanceof HistoryCommandStack history) {
            history.bind(holds);
        }
        if (this.holds == null) {
            domain.addResourceSetListener(new ReadFailureVeto());
        }
        this.holds = holds;
    }

    private volatile PartitionHolds holds;

    /**
     * Rolls back a transaction in which a read failed that EMF hid ({@link PartitionHolds#readFailedUnreported}):
     * what navigated to the partition got an unresolved proxy, and the transaction's changes may be made through it,
     * so they are lost if it commits. Rolled back, the application's retry starts from where it was.
     */
    private final class ReadFailureVeto extends org.eclipse.emf.transaction.ResourceSetListenerImpl {

        @Override
        public boolean isPrecommitOnly() {
            return true;
        }

        @Override
        public org.eclipse.emf.common.command.Command transactionAboutToCommit(
                org.eclipse.emf.transaction.ResourceSetChangeEvent event) throws RollbackException {
            PartitionHolds current = holds;
            if (current != null && current.readFailedUnreported()) {
                throw new RollbackException(new org.eclipse.core.runtime.Status(org.eclipse.core.runtime.IStatus.ERROR,
                        "com.humanfactor.emf.partitioning", "a partition read failed in this transaction: its changes"
                        + " may be made through an unresolved proxy, so it is rolled back"));
            }
            return null;
        }
    }

    /** A transaction that collects nothing: no notifications for listeners, no triggers, no validation. */
    private static final Map<String, Boolean> UNRECORDED = Map.of(
            Transaction.OPTION_NO_NOTIFICATIONS, Boolean.TRUE,
            Transaction.OPTION_NO_TRIGGERS, Boolean.TRUE,
            Transaction.OPTION_NO_VALIDATION, Boolean.TRUE);

    /**
     * Inside a read transaction this thread holds, runs {@code action} in a read-only child transaction that collects
     * nothing. EMF Transaction keeps every notification raised in a transaction until it closes, for its listeners:
     * a long read, a walk of the whole model, would keep every partition it loaded alive through them, however many
     * it evicted. Adapters still get each notification as it is raised, EMF Transaction's change recorder among them;
     * only the read's listeners do not hear of the manager loading and unloading partitions. Anywhere else it just
     * runs {@code action}: in a write transaction, and in a read nested inside one (an application's command that
     * reads), whose loads belong to the command and whose eviction waits for the command to close.
     */
    @Override
    public void unrecorded(Runnable action) {
        InternalTransactionalEditingDomain internal = (InternalTransactionalEditingDomain) domain;
        InternalTransaction active = internal.getActiveTransaction();
        if (active == null || active.getOwner() != Thread.currentThread() || insideWrite(active)) {
            action.run();
            return;
        }
        InternalTransaction quiet;
        try {
            quiet = internal.startTransaction(true, UNRECORDED);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("read transaction interrupted", e);
        }
        boolean done = false;
        try {
            action.run();
            done = true;
        } finally {
            if (done) {
                try {
                    quiet.commit();
                } catch (RollbackException e) {
                    throw new IllegalStateException("an unrecorded read rolled back", e);
                }
            } else {
                quiet.rollback();
            }
        }
    }

    /** Whether {@code open} is a write transaction or nested inside one. */
    private static boolean insideWrite(Transaction open) {
        for (Transaction t = open; t != null; t = t.getParent()) {
            if (!t.isReadOnly()) {
                return true;
            }
        }
        return false;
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

    /**
     * The manager's write transactions: no undo recorded (they are not commands, and are never on the
     * application's undo stack; recording would also resolve, and so load, every list they change), and no
     * EMF Validation on commit (partitioning does not use the model validation service, and skipping it keeps
     * the runtime dependency set minimal).
     */
    private static final Map<String, Boolean> MANAGER_WRITE = Map.of(
            Transaction.OPTION_NO_UNDO, Boolean.TRUE,
            Transaction.OPTION_NO_VALIDATION, Boolean.TRUE);

    /**
     * Run the manager's {@code action} in a write transaction of its own, not a command: nothing reaches the
     * command stack. Inside an application's transaction it is a child transaction, and its changes are not part
     * of what that transaction's command undoes.
     */
    @Override
    public void write(Runnable action) {
        InternalTransaction transaction;
        try {
            transaction = ((InternalTransactionalEditingDomain) domain).startTransaction(false, MANAGER_WRITE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("write transaction interrupted", e);
        }
        boolean committed = false;
        try {
            action.run();
            transaction.commit();
            committed = true;
        } catch (RollbackException e) {
            throw new IllegalStateException("write transaction rolled back", e);
        } finally {
            if (!committed && transaction.isActive()) {
                transaction.rollback();
            }
        }
    }

    /**
     * Whether a read-write transaction is open on this thread, the active one or one it is nested in (a read
     * inside an application's command is a read-only child of the command's transaction): its notifications reach
     * the change source only at commit (a post-commit listener).
     */
    /** The editing domain runs one transaction at a time, read-only ones too: Tessera adds no lock of its own. */
    @Override
    public boolean serializesAccess() {
        return true;
    }

    @Override
    public boolean hasUndeliveredChanges() {
        for (Transaction open = ((InternalTransactionalEditingDomain) domain).getActiveTransaction(); open != null;
             open = open.getParent()) {
            if (!open.isReadOnly()) {
                return open.getOwner() == Thread.currentThread();
            }
        }
        return false;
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
