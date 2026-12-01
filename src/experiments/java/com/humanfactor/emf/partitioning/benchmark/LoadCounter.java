// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.Notifier;
import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;

/**
 * Counts resource loads and unloads in a resource set, from EMF's own {@code isLoaded} notifications,
 * so every mode is counted the same way and nothing in Tessera needs changing. For Tessera an unload is
 * an eviction, and a load is the first load or a reload of a partition; the monolith has one load.
 * A load of a resource this counter has seen loaded before is also counted as a <em>reload</em>, so
 * {@code loads - reloads} is the number of distinct resources loaded. Resources added to the set later
 * are counted too.
 */
public final class LoadCounter {

    private long loads;
    private long unloads;
    private long reloads;
    private final java.util.Set<org.eclipse.emf.common.util.URI> loaded = new java.util.HashSet<>();

    private final AdapterImpl resourceAdapter = new AdapterImpl() {
        @Override
        public void notifyChanged(Notification notification) {
            if (notification.getNotifier() instanceof Resource
                    && notification.getFeatureID(Resource.class) == Resource.RESOURCE__IS_LOADED
                    && notification.getOldBooleanValue() != notification.getNewBooleanValue()) {
                if (notification.getNewBooleanValue()) {
                    loads++;
                    if (!loaded.add(((Resource) notification.getNotifier()).getURI())) {
                        reloads++;
                    }
                } else {
                    unloads++;
                }
            }
        }
    };

    private final AdapterImpl setAdapter = new AdapterImpl() {
        @Override
        public void notifyChanged(Notification notification) {
            if (notification.getFeatureID(ResourceSet.class) == ResourceSet.RESOURCE_SET__RESOURCES) {
                watch(notification.getNewValue());
            }
        }
    };

    /** Start counting in {@code resourceSet}: its resources now and every one added later. */
    public static LoadCounter attach(ResourceSet resourceSet) {
        LoadCounter counter = new LoadCounter();
        resourceSet.eAdapters().add(counter.setAdapter);
        resourceSet.getResources().forEach(counter::watch);
        return counter;
    }

    private void watch(Object value) {
        if (value instanceof Notifier resource && !resource.eAdapters().contains(resourceAdapter)) {
            resource.eAdapters().add(resourceAdapter);
        } else if (value instanceof Iterable<?> many) {
            many.forEach(this::watch);
        }
    }

    public long loads() {
        return loads;
    }

    public long unloads() {
        return unloads;
    }

    /** Loads of a resource loaded before: under a budget, the partitions eviction made the workload reload. */
    public long reloads() {
        return reloads;
    }

    /** Distinct resources loaded. */
    public long distinctLoads() {
        return loads - reloads;
    }
}
