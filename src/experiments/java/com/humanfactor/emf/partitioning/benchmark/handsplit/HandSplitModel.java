// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.handsplit;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.InternalEList;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

/**
 * A model split across XMI resources by hand, with plain EMF only: the hand-split baseline of
 * docs/research/experiment-plan.md (workstream 1). It is what a careful EMF team writes without Tessera,
 * for the workloads the experiments measure: the initial split, lazy loading, a memory bound, and saving
 * what changed.
 *
 * <ul>
 *   <li><b>Layout.</b> Every object held by one of the <i>fragmenting</i> containment references, and the
 *       model's root, is the root of its own resource, {@code partitions/<fileName(id)>.xmi} under the
 *       base directory. It stays in its container's list (EMF cross-document containment), so the parent
 *       holds a containment proxy to it on disk.</li>
 *   <li><b>Lazy loading</b> is EMF's own proxy resolution: open the root resource and navigate.</li>
 *   <li><b>Memory bound.</b> An LRU of loaded resources under a budget, counted in resources or in
 *       on-disk bytes. When a load takes the set over budget, the least recently loaded resource is saved
 *       if modified, then unloaded, until it is within budget. The root resource is never unloaded, nor
 *       is the resource being loaded, nor the one loaded before it: EMF's content iterators resolve one
 *       element ahead, so a walk's next load comes before the walk has received the resource loaded last.
 *       A load can take the set two resources over budget, as in Tessera.</li>
 *   <li><b>Saving</b> saves only the loaded resources EMF's modification tracking marks as modified.</li>
 *   <li><b>IDs</b> are the model's {@code xmi:id}s, carried across the split, so fragments and file names
 *       are stable across saves. New objects get EMF's UUIDs.</li>
 * </ul>
 *
 * <p>It deliberately does not handle what the measured workloads never do: new fragment roots after the
 * split, moving objects between resources, repairing references, concurrency, or crash safety. The plan
 * lists them as the work Tessera does that this baseline skips.
 */
public final class HandSplitModel {

    /** What an eviction budget counts. */
    public enum BudgetUnit {
        /** Loaded resources, the root's included. */
        RESOURCES,
        /** On-disk bytes of loaded resources, the root's excluded (it is never unloaded). */
        BYTES
    }

    private final URI base;
    private final Set<EReference> fragmenting;
    private final Map<?, ?> loadOptions;
    private final Map<?, ?> saveOptions;
    private final ResourceSet resourceSet = new ResourceSetImpl();

    /** Loaded resources, least recently loaded first. */
    private final LinkedHashMap<Resource, Long> resident = new LinkedHashMap<>();
    private URI rootUri;
    private Long budget;
    private BudgetUnit unit = BudgetUnit.RESOURCES;
    private boolean evicting;
    /** The resource loaded last: the next load's eviction spares it. */
    private Resource lastLoaded;

    /**
     * @param base        the directory the model lives in
     * @param fragmenting the containment references whose objects get a resource of their own
     * @param loadOptions XMI options for every load
     * @param saveOptions XMI options for every save
     */
    public HandSplitModel(URI base, List<EReference> fragmenting, Map<?, ?> loadOptions, Map<?, ?> saveOptions) {
        this.base = base;
        this.fragmenting = Set.copyOf(fragmenting);
        this.loadOptions = loadOptions;
        this.saveOptions = saveOptions;
        for (EReference reference : fragmenting) {
            if (!reference.isContainment() || !reference.isResolveProxies()) {
                throw new IllegalArgumentException(reference.getName()
                        + " must be a containment reference that resolves proxies (containmentProxies=\"true\")");
            }
        }
        XMIResourceFactoryImpl factory = new XMIResourceFactoryImpl() {
            @Override
            public Resource createResource(URI uri) {
                XMIResourceImpl resource = new XMIResourceImpl(uri) {
                    @Override
                    protected boolean useUUIDs() {
                        return true;
                    }
                };
                resource.setTrackingModification(true);
                resource.eAdapters().add(loadListener);
                return resource;
            }
        };
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap().put("xmi", factory);
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", factory);
        resourceSet.getLoadOptions().putAll(loadOptions);
    }

    /** The resource set holding the model; register the metamodel's package in it before use. */
    public ResourceSet resourceSet() {
        return resourceSet;
    }

    /** The resource holding the fragment rooted at the object with {@code id}. */
    public URI resourceUri(String id) {
        return base.appendSegment("partitions").appendSegment(fileName(id) + ".xmi");
    }

    /**
     * The file name for an ID: each ASCII upper-case letter becomes {@code ~} and the letter in lower
     * case, and {@code ~} becomes {@code ~~}, so IDs that differ only in case get different files on
     * case-insensitive file systems. The same naming Tessera uses, so both modes lay files out alike.
     */
    public static String fileName(String id) {
        StringBuilder name = new StringBuilder(id.length() + 8);
        for (char c : id.toCharArray()) {
            if (c >= 'A' && c <= 'Z') {
                name.append('~').append((char) (c + ('a' - 'A')));
            } else if (c == '~') {
                name.append("~~");
            } else {
                name.append(c);
            }
        }
        return name.toString();
    }

    // --- the initial split -------------------------------------------------------------------------

    /**
     * Split the model in {@code source} (a resource of this set, with {@code xmi:id}s) into one resource
     * per fragment and save them all. {@code source} itself is removed from the set and not saved.
     *
     * @return the root object's ID, which names the root resource
     */
    public String split(XMLResource source) {
        EObject root = source.getContents().get(0);
        Map<EObject, String> ids = new IdentityHashMap<>();
        ids.put(root, source.getID(root));
        List<EObject> fragmentRoots = new ArrayList<>();
        for (TreeIterator<EObject> it = root.eAllContents(); it.hasNext(); ) {
            EObject object = it.next();
            ids.put(object, source.getID(object));
            if (fragmenting.contains(object.eContainmentFeature())) {
                fragmentRoots.add(object); // top-down: a container's fragment comes before its children's
            }
        }

        List<Resource> created = new ArrayList<>();
        created.add(newResource(root, ids));
        for (EObject fragmentRoot : fragmentRoots) {
            created.add(newResource(fragmentRoot, ids));
        }
        // Moving an object between resources drops its ID from the old one, and a UUID resource gives it a
        // fresh one: put every original ID back, in whichever resource the object ended up.
        ids.forEach((object, id) -> ((XMLResource) object.eResource()).setID(object, id));

        resourceSet.getResources().remove(source);
        resident.remove(source);
        for (Resource resource : created) {
            save(resource);
        }
        return ids.get(root);
    }

    private Resource newResource(EObject fragmentRoot, Map<EObject, String> ids) {
        Resource resource = resourceSet.createResource(resourceUri(ids.get(fragmentRoot)));
        resource.getContents().add(fragmentRoot); // stays in its container's list: cross-document containment
        return resource;
    }

    // --- opening, budget and eviction --------------------------------------------------------------

    /** Load the root resource, which is never unloaded, and return the model's root. */
    public EObject open(String rootId) {
        return open(resourceUri(rootId));
    }

    /** As {@link #open(String)}, given the root resource's URI. */
    public EObject open(URI rootResource) {
        rootUri = rootResource;
        return resourceSet.getResource(rootUri, true).getContents().get(0);
    }

    /** Keep loaded resources within {@code newBudget}, counted in {@code newUnit}; {@code null} for no bound. */
    public void setBudget(Long newBudget, BudgetUnit newUnit) {
        budget = newBudget;
        unit = newUnit;
        enforceBudget(null, null);
    }

    /**
     * Mark the resource holding {@code object} as most recently used. The measured workloads do not call
     * it: like Tessera's eviction under plain EMF navigation, this LRU is ordered by load, and a workload
     * that wants access order calls this on every navigation.
     */
    public void touch(EObject object) {
        Resource resource = object.eResource();
        Long size = resident.remove(resource);
        if (size != null) {
            resident.put(resource, size);
        }
    }

    /** Loaded resources, as the budget counts them in {@code unit}. */
    public long residentLoad(BudgetUnit inUnit) {
        long load = 0;
        for (Map.Entry<Resource, Long> entry : resident.entrySet()) {
            load += inUnit == BudgetUnit.RESOURCES ? 1 : isRoot(entry.getKey()) ? 0 : entry.getValue();
        }
        return load;
    }

    /** Every load and unload, of any resource in the set, passes through here. */
    private final AdapterImpl loadListener = new AdapterImpl() {
        @Override
        public void notifyChanged(Notification notification) {
            if (notification.getFeatureID(Resource.class) != Resource.RESOURCE__IS_LOADED
                    || notification.getOldBooleanValue() == notification.getNewBooleanValue()) {
                return;
            }
            Resource resource = (Resource) notification.getNotifier();
            if (notification.getNewBooleanValue()) {
                resident.put(resource, fileBytes(resource));
                Resource previous = lastLoaded;
                lastLoaded = resource;
                // Never the resource being loaded, which is being read, nor the one loaded before it,
                // which a look-ahead iterator may not have handed to its reader yet.
                enforceBudget(resource, previous);
            } else {
                resident.remove(resource);
            }
        }
    };

    private void enforceBudget(Resource spared, Resource alsoSpared) {
        if (budget == null || evicting) {
            return;
        }
        evicting = true;
        try {
            while (residentLoad(unit) > budget) {
                Resource victim = leastRecentlyLoaded(spared, alsoSpared);
                if (victim == null) {
                    break; // only the root and the spared resources are left
                }
                evict(victim);
            }
        } finally {
            evicting = false;
        }
    }

    private Resource leastRecentlyLoaded(Resource spared, Resource alsoSpared) {
        for (Resource resource : resident.keySet()) {
            if (!isRoot(resource) && resource != spared && resource != alsoSpared) {
                return resource;
            }
        }
        return null;
    }

    /**
     * Save if modified, then unload. EMF's {@code unload()} turns the resource's objects into proxies in
     * place, contents and all, and the parent's containment list still holds the old fragment root, so the
     * whole evicted tree would stay reachable. Swap in a fresh, empty proxy instead. Delivery is off on
     * both the parent and the proxy while they are linked: EMF attaches a containment proxy to its
     * parent's resource, modification tracking and all, and the link would otherwise mark that resource
     * modified.
     */
    private void evict(Resource victim) {
        if (victim.isModified()) {
            save(victim);
        }
        EObject fragmentRoot = victim.getContents().isEmpty() ? null : victim.getContents().get(0);
        InternalEObject container = fragmentRoot == null ? null : (InternalEObject) fragmentRoot.eContainer();
        EReference feature = fragmentRoot == null ? null : fragmentRoot.eContainmentFeature();
        int index = -1;
        if (container != null && feature.isMany()) {
            index = ((InternalEList<?>) container.eGet(feature, false)).basicIndexOf(fragmentRoot);
        }
        victim.unload();
        // A parent that does not hold the fragment root (index -1) still holds its original proxy: the
        // eviction runs inside the load EMF is resolving that proxy for, so there is nothing to swap.
        boolean held = container != null && !container.eIsProxy() && (!feature.isMany() || index >= 0);
        if (held) {
            InternalEObject proxy = (InternalEObject) EcoreUtil.create(fragmentRoot.eClass());
            proxy.eSetProxyURI(((InternalEObject) fragmentRoot).eProxyURI());
            boolean deliver = container.eDeliver();
            container.eSetDeliver(false);
            proxy.eSetDeliver(false);
            try {
                if (index >= 0) {
                    @SuppressWarnings("unchecked")
                    InternalEList<EObject> list = (InternalEList<EObject>) container.eGet(feature, false);
                    list.setUnique(index, proxy);
                } else {
                    container.eSet(feature, proxy);
                }
            } finally {
                container.eSetDeliver(deliver);
                proxy.eSetDeliver(true);
            }
        }
    }

    // --- saving --------------------------------------------------------------------------------------

    /** Save every loaded resource that has changed since it was loaded or last saved. */
    public void save() {
        for (Resource resource : List.copyOf(resourceSet.getResources())) {
            if (resource.isLoaded() && resource.isModified()) {
                save(resource);
            }
        }
    }

    private void save(Resource resource) {
        try {
            resource.save(saveOptions);
        } catch (IOException e) {
            throw new UncheckedIOException("could not save " + resource.getURI(), e);
        }
        if (resident.containsKey(resource)) {
            resident.put(resource, fileBytes(resource)); // keeps its LRU position: put on an existing key
        }
    }

    private boolean isRoot(Resource resource) {
        return resource.getURI().equals(rootUri);
    }

    private static long fileBytes(Resource resource) {
        String path = resource.getURI().toFileString();
        return path == null ? 0 : new File(path).length();
    }

    /** The loaded resources, least recently loaded first (for tests and residency metrics). */
    public List<Resource> residentResources() {
        return List.copyOf(resident.keySet());
    }

    /** The objects a containment list holds, proxies left unresolved (for tests). */
    static List<?> unresolved(EObject owner, EReference reference) {
        return List.copyOf(((InternalEList<?>) owner.eGet(reference, false)).basicList());
    }
}
