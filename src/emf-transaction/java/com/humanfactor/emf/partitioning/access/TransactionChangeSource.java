// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.access;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.transaction.ResourceSetChangeEvent;
import org.eclipse.emf.transaction.ResourceSetListenerImpl;

import com.humanfactor.emf.partitioning.maintenance.DeltaListener;
import com.humanfactor.emf.partitioning.maintenance.DeltaSource;
import com.humanfactor.emf.partitioning.maintenance.NotificationDeltaSource;

/**
 * The EMF Transaction {@link DeltaSource} (spec §6.1, §11.3): a post-commit
 * {@code ResourceSetListener} that normalizes a transaction's batched
 * notifications into {@link com.humanfactor.emf.partitioning.maintenance.PartitionDelta}s
 * and delivers them once per commit — the batched counterpart to the plain path's
 * eager {@link NotificationDeltaSource}.
 *
 * <p>Both sources reuse {@link NotificationDeltaSource#normalize} so they produce
 * identical deltas (the equivalence guarantee, §11.4).
 *
 * <p><b>Opt-in:</b> compiled only under the {@code emf-transaction} Maven profile.
 */
public final class TransactionChangeSource extends ResourceSetListenerImpl implements DeltaSource {

    private final List<DeltaListener> listeners = new CopyOnWriteArrayList<>();
    private int suspendDepth; // >0 → the framework is doing its own repartitioning; don't emit

    @Override
    public void subscribe(DeltaListener listener) {
        listeners.add(listener);
    }

    @Override
    public void suspend() {
        suspendDepth++;
    }

    @Override
    public void resume() {
        if (suspendDepth > 0) {
            suspendDepth--;
        }
    }

    @Override
    public boolean isPostcommitOnly() {
        return true; // batched delivery at commit
    }

    @Override
    public void resourceSetChanged(ResourceSetChangeEvent event) {
        if (suspendDepth > 0) {
            return; // suppressed while the framework repartitions (a promote/inline move is not a user edit)
        }
        // EMF Transaction's API predates generics; getNotifications() is a raw List.
        for (Object item : event.getNotifications()) {
            NotificationDeltaSource.normalize((Notification) item,
                    delta -> listeners.forEach(l -> l.onDelta(delta)));
        }
    }
}
