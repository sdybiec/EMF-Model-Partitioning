package com.humanfactor.emf.partitioning.maintenance;

import java.util.Collection;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.util.EContentAdapter;

/**
 * The plain-path {@link DeltaSource} (spec §6.1, §11.3): an {@link EContentAdapter}
 * that normalizes each EMF {@link Notification} into a {@link PartitionDelta} and
 * emits it <em>eagerly</em> to subscribers.
 *
 * <p>Add it to a {@code ResourceSet}'s adapters to observe the whole partitioned
 * model.
 */
public final class NotificationDeltaSource extends EContentAdapter implements DeltaSource {

    private final Collection<DeltaListener> listeners = new CopyOnWriteArrayList<>();

    @Override
    public void subscribe(DeltaListener listener) {
        listeners.add(listener);
    }

    @Override
    public void notifyChanged(Notification notification) {
        super.notifyChanged(notification); // keep EContentAdapter tracking sub-trees

        if (!(notification.getFeature() instanceof EReference ref)) {
            return;
        }
        EObject container = notification.getNotifier() instanceof EObject e ? e : null;

        switch (notification.getEventType()) {
            case Notification.ADD -> emitAdd(ref, notification.getNewValue(), container);
            case Notification.ADD_MANY -> forEach(notification.getNewValue(), v -> emitAdd(ref, v, container));
            case Notification.REMOVE -> emitRemove(ref, notification.getOldValue(), container);
            case Notification.REMOVE_MANY -> forEach(notification.getOldValue(), v -> emitRemove(ref, v, container));
            case Notification.SET, Notification.UNSET ->
                    emitSet(ref, notification.getOldValue(), notification.getNewValue(), container);
            case Notification.MOVE -> {
                if (notification.getNewValue() instanceof EObject moved) {
                    emit(new PartitionDelta(DeltaKind.MOVE, moved, ref, container));
                }
            }
            default -> { }
        }
    }

    private void emitAdd(EReference ref, Object value, EObject container) {
        if (value instanceof EObject object) {
            emit(new PartitionDelta(
                    ref.isContainment() ? DeltaKind.CONTAINMENT_ADD : DeltaKind.CROSS_REFERENCE_SET,
                    object, ref, container));
        }
    }

    private void emitRemove(EReference ref, Object value, EObject container) {
        if (value instanceof EObject object) {
            emit(new PartitionDelta(
                    ref.isContainment() ? DeltaKind.CONTAINMENT_REMOVE : DeltaKind.CROSS_REFERENCE_UNSET,
                    object, ref, container));
        }
    }

    private void emitSet(EReference ref, Object oldValue, Object newValue, EObject container) {
        if (ref.isContainment()) {
            if (oldValue instanceof EObject removed) {
                emit(new PartitionDelta(DeltaKind.CONTAINMENT_REMOVE, removed, ref, container));
            }
            if (newValue instanceof EObject added) {
                emit(new PartitionDelta(DeltaKind.CONTAINMENT_ADD, added, ref, container));
            }
        } else if (newValue instanceof EObject target) {
            emit(new PartitionDelta(DeltaKind.CROSS_REFERENCE_SET, target, ref, container));
        } else if (oldValue instanceof EObject target) {
            emit(new PartitionDelta(DeltaKind.CROSS_REFERENCE_UNSET, target, ref, container));
        }
    }

    private interface ValueSink {
        void accept(Object value);
    }

    private static void forEach(Object manyValue, ValueSink sink) {
        if (manyValue instanceof Collection<?> values) {
            values.forEach(sink::accept);
        }
    }

    private void emit(PartitionDelta delta) {
        listeners.forEach(l -> l.onDelta(delta));
    }
}
