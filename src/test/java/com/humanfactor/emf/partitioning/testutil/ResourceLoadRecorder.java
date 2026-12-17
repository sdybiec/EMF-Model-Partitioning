// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.testutil;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;

/**
 * What an application written for EMF sees of evictions and reloads: an adapter on the resource set that puts itself
 * on every resource in it, as one is added, and records each change of the resource's {@code isLoaded}
 * ({@link Resource#RESOURCE__IS_LOADED}) as {@code "loaded <file>"} or {@code "unloaded <file>"}.
 */
public final class ResourceLoadRecorder extends AdapterImpl {

    private final List<String> events = new ArrayList<>();

    private ResourceLoadRecorder() {
    }

    /** A recorder on {@code resourceSet} and every resource in it, now and as they are added. */
    public static ResourceLoadRecorder on(ResourceSet resourceSet) {
        ResourceLoadRecorder recorder = new ResourceLoadRecorder();
        resourceSet.eAdapters().add(recorder);
        for (Resource resource : resourceSet.getResources()) {
            recorder.watch(resource);
        }
        return recorder;
    }

    /** The events recorded since the last call, which clears them. */
    public synchronized List<String> drain() {
        List<String> drained = List.copyOf(events);
        events.clear();
        return drained;
    }

    @Override
    public synchronized void notifyChanged(Notification notification) {
        Object notifier = notification.getNotifier();
        if (notifier instanceof Resource resource) {
            if (notification.getFeatureID(Resource.class) == Resource.RESOURCE__IS_LOADED && !notification.isTouch()) {
                events.add((notification.getNewBooleanValue() ? "loaded " : "unloaded ")
                        + resource.getURI().lastSegment());
            }
        } else if (notifier instanceof ResourceSet
                && notification.getFeatureID(ResourceSet.class) == ResourceSet.RESOURCE_SET__RESOURCES) {
            if (notification.getEventType() == Notification.ADD && notification.getNewValue() instanceof Resource added) {
                watch(added);
            } else if (notification.getEventType() == Notification.ADD_MANY
                    && notification.getNewValue() instanceof List<?> added) {
                added.forEach(r -> watch((Resource) r));
            }
        }
    }

    private void watch(Resource resource) {
        if (!resource.eAdapters().contains(this)) {
            resource.eAdapters().add(this);
        }
    }
}
