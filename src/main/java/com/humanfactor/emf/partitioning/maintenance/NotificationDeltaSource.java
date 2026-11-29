// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.maintenance;

import java.util.Collection;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EContentAdapter;

/**
 * The plain-path {@link DeltaSource} (spec §6.1, §11.3): an {@link EContentAdapter}
 * that normalizes each EMF {@link Notification} into a {@link PartitionDelta} and
 * emits it <em>eagerly</em> to subscribers.
 *
 * <p>Add it to a {@code ResourceSet}'s adapters to observe the whole partitioned
 * model. The {@link #normalize(Notification, Consumer)} logic is static and shared
 * with the batched EMF Transaction change source (§11).
 */
public final class NotificationDeltaSource extends EContentAdapter implements DeltaSource {

    private final Collection<DeltaListener> listeners = new CopyOnWriteArrayList<>();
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

    /**
     * Adapt <em>on resolve</em>, not eagerly (spec §7). {@link EContentAdapter} normally resolves
     * every proxy when it attaches to a model, which would force a cold, partitioned model to load
     * <b>all</b> its partitions the moment maintenance starts (e.g. on {@code attachModel}) — the
     * opposite of lazy loading. Returning {@code false} means the adapter attaches only to
     * already-loaded objects and then adapts each partition as it is actually resolved (EMF fires a
     * {@link Notification#RESOLVE} that {@code EContentAdapter} handles), so observing a model no
     * longer loads it. Edits still fire notifications from loaded objects, so no delta is missed —
     * an object cannot be edited without first resolving (and thereby adapting) its partition.
     */
    @Override
    protected boolean resolve() {
        return false;
    }

    @Override
    public void notifyChanged(Notification notification) {
        super.notifyChanged(notification); // keep EContentAdapter tracking sub-trees (adapt-on-resolve)
        if (suspendDepth == 0) {
            normalize(notification, this::emit); // suppressed while the framework repartitions
        }
    }

    /**
     * Normalize one EMF notification into zero or more {@link PartitionDelta}s,
     * delivering each to {@code sink}. Shared by the eager (plain) and batched
     * (transaction) change sources.
     */
    public static void normalize(Notification notification, Consumer<PartitionDelta> sink) {
        if (!(notification.getFeature() instanceof EReference ref)) {
            return;
        }
        EObject container = notification.getNotifier() instanceof EObject e ? e : null;
        // Ignore notifications fired while a partition is (de)serializing: the XMI loader
        // reconstructing the graph, or eviction unloading it, fires ADD/SET/REMOVE that are framework
        // churn, not user edits. A user edit lands on a fully-loaded resource. Without this guard,
        // every lazy load floods maintenance with spurious deltas (worse under eviction, where
        // partitions reload constantly), driving reconciliation into a runaway whole-model scan.
        if (container != null) {
            Resource resource = container.eResource();
            if (resource != null && !resource.isLoaded()) {
                return;
            }
        }

        switch (notification.getEventType()) {
            case Notification.ADD -> emitAdd(ref, notification.getNewValue(), container, sink);
            case Notification.ADD_MANY -> forEach(notification.getNewValue(), v -> emitAdd(ref, v, container, sink));
            case Notification.REMOVE -> emitRemove(ref, notification.getOldValue(), container, sink);
            case Notification.REMOVE_MANY -> forEach(notification.getOldValue(), v -> emitRemove(ref, v, container, sink));
            case Notification.SET, Notification.UNSET ->
                    emitSet(ref, notification.getOldValue(), notification.getNewValue(), container, sink);
            case Notification.MOVE -> {
                if (notification.getNewValue() instanceof EObject moved) {
                    sink.accept(new PartitionDelta(DeltaKind.MOVE, moved, ref, container));
                }
            }
            default -> { }
        }
    }

    private static void emitAdd(EReference ref, Object value, EObject container, Consumer<PartitionDelta> sink) {
        if (value instanceof EObject object) {
            sink.accept(new PartitionDelta(
                    ref.isContainment() ? DeltaKind.CONTAINMENT_ADD : DeltaKind.CROSS_REFERENCE_SET,
                    object, ref, container));
        }
    }

    private static void emitRemove(EReference ref, Object value, EObject container, Consumer<PartitionDelta> sink) {
        if (value instanceof EObject object) {
            sink.accept(new PartitionDelta(
                    ref.isContainment() ? DeltaKind.CONTAINMENT_REMOVE : DeltaKind.CROSS_REFERENCE_UNSET,
                    object, ref, container));
        }
    }

    private static void emitSet(EReference ref, Object oldValue, Object newValue,
                                EObject container, Consumer<PartitionDelta> sink) {
        if (ref.isContainment()) {
            if (oldValue instanceof EObject removed) {
                sink.accept(new PartitionDelta(DeltaKind.CONTAINMENT_REMOVE, removed, ref, container));
            }
            if (newValue instanceof EObject added) {
                sink.accept(new PartitionDelta(DeltaKind.CONTAINMENT_ADD, added, ref, container));
            }
        } else if (newValue instanceof EObject target) {
            sink.accept(new PartitionDelta(DeltaKind.CROSS_REFERENCE_SET, target, ref, container));
        } else if (oldValue instanceof EObject target) {
            sink.accept(new PartitionDelta(DeltaKind.CROSS_REFERENCE_UNSET, target, ref, container));
        }
    }

    private static void forEach(Object manyValue, Consumer<Object> sink) {
        if (manyValue instanceof Collection<?> values) {
            values.forEach(sink);
        }
    }

    private void emit(PartitionDelta delta) {
        listeners.forEach(l -> l.onDelta(delta));
    }
}
