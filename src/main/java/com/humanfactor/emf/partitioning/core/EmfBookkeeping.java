// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.ref.WeakReference;
import java.util.AbstractCollection;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.impl.EcoreResourceFactoryImpl;

/**
 * {@link Bookkeeping} as an EMF model (ADR 0015, step 3): the metamodel in {@code tessera-bookkeeping.ecore}, held
 * as dynamic EMF in a resource set of its own, never the managed one, so that no adapter, maintenance or undo
 * history of the application's sees it. Chosen in place of {@link MapBookkeeping} by
 * {@code -Dtessera.bookkeeping=emf} ({@link Bookkeeping#create}), to run every test under it.
 *
 * <p>What the model holds:
 * <ul>
 *   <li>a {@code PartitionRecord} for each partition ID the bookkeeping knows of: one registered, or one a hint or a
 *       queued delete names. The ID is the record's EMF ID. A registered record holds its {@link DefaultPartition}
 *       in a transient attribute, and {@code Bookkeeping.registered} lists the registered records in the order
 *       registered;</li>
 *   <li>the hints (L9) as the reference {@code containedIn}, whose opposite {@code contains} EMF keeps;</li>
 *   <li>the queued deletes (L10), in order, each with {@code mergedInto} a reference to the record of the partition
 *       that took in its content. The objects and targets a delete keeps are per-object data, held as they are.</li>
 * </ul>
 *
 * <p>The lookups by resource and by root stay Java indexes beside the model, as ADR 0015 says. A record no longer
 * registered, named by no hint and no queued delete, is removed.
 *
 * <p><b>Lookup by ID.</b> EMF keeps a resource's intrinsic-ID map current as objects are attached and detached, but
 * a lookup that misses it then scans the whole resource. The bookkeeping misses often (a partition not registered,
 * a URI not queued, which the delete guard asks of every load), so {@link IndexedResource} answers from the map
 * alone.
 *
 * <p><b>Threading.</b> Every method is synchronized: an unload records a hint without the manager's lock, and an
 * EMF model, unlike the concurrent map it replaces, is not safe to change from two threads.
 */
final class EmfBookkeeping implements Bookkeeping {

    /** The metamodel's classes and features, loaded once. */
    private static final class Metamodel {
        final EClass bookkeeping;
        final EReference records;
        final EReference registered;
        final EClass record;
        final EAttribute recordId;
        final EAttribute partition;
        final EAttribute keyedRoot;
        final EReference containedIn;
        final EReference contains;
        final EClass deleteQueue;
        final EReference deletes;
        final EClass queuedDelete;
        final EAttribute uri;
        final EAttribute partitionId;
        final EAttribute modelId;
        final EAttribute token;
        final EAttribute checked;
        final EReference mergedInto;
        final EAttribute targets;
        final EAttribute objects;
        final EAttribute committed;

        private Metamodel(EPackage pkg) {
            bookkeeping = eClass(pkg, "Bookkeeping");
            records = (EReference) feature(bookkeeping, "records");
            registered = (EReference) feature(bookkeeping, "registered");
            record = eClass(pkg, "PartitionRecord");
            recordId = (EAttribute) feature(record, "id");
            partition = (EAttribute) feature(record, "partition");
            keyedRoot = (EAttribute) feature(record, "keyedRoot");
            containedIn = (EReference) feature(record, "containedIn");
            contains = (EReference) feature(record, "contains");
            deleteQueue = eClass(pkg, "DeleteQueue");
            deletes = (EReference) feature(deleteQueue, "deletes");
            queuedDelete = eClass(pkg, "QueuedDelete");
            uri = (EAttribute) feature(queuedDelete, "uri");
            partitionId = (EAttribute) feature(queuedDelete, "partitionId");
            modelId = (EAttribute) feature(queuedDelete, "modelId");
            token = (EAttribute) feature(queuedDelete, "token");
            checked = (EAttribute) feature(queuedDelete, "checked");
            mergedInto = (EReference) feature(queuedDelete, "mergedInto");
            targets = (EAttribute) feature(queuedDelete, "targets");
            objects = (EAttribute) feature(queuedDelete, "objects");
            committed = (EAttribute) feature(queuedDelete, "committed");
        }

        static Metamodel load() {
            EcorePackage.eINSTANCE.eClass(); // Ecore's own package, which the metamodel's types refer to
            ResourceSet resourceSet = new ResourceSetImpl();
            resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap()
                    .put("ecore", new EcoreResourceFactoryImpl());
            Resource resource = resourceSet.createResource(URI.createURI("tessera-bookkeeping.ecore"));
            try (InputStream in = EmfBookkeeping.class.getResourceAsStream("tessera-bookkeeping.ecore")) {
                if (in == null) {
                    throw new IllegalStateException("tessera-bookkeeping.ecore is not on the class path");
                }
                resource.load(in, Map.of());
            } catch (IOException e) {
                throw new UncheckedIOException("failed to load tessera-bookkeeping.ecore", e);
            }
            EcoreUtil.resolveAll(resource);
            return new Metamodel((EPackage) resource.getContents().get(0));
        }

        private static EClass eClass(EPackage pkg, String name) {
            EClass found = (EClass) pkg.getEClassifier(name);
            if (found == null) {
                throw new IllegalStateException("tessera-bookkeeping.ecore has no class " + name);
            }
            return found;
        }

        private static Object feature(EClass eClass, String name) {
            Object found = eClass.getEStructuralFeature(name);
            if (found == null) {
                throw new IllegalStateException(eClass.getName() + " has no feature " + name);
            }
            return found;
        }
    }

    private static final Metamodel MM = Metamodel.load();

    /**
     * A resource whose lookup by ID is its intrinsic-ID map alone. EMF keeps the map current as objects are attached
     * and detached ({@link ResourceImpl#attached}), so it is complete, and a miss need not scan.
     */
    private static final class IndexedResource extends ResourceImpl {
        IndexedResource(URI uri) {
            super(uri);
            setIntrinsicIDToEObjectMap(new HashMap<>());
        }

        @Override
        protected EObject getEObjectByID(String id) {
            return getIntrinsicIDToEObjectMap().get(id);
        }

        EObject byId(String id) {
            return getIntrinsicIDToEObjectMap().get(id);
        }
    }

    private final IndexedResource recordResource = new IndexedResource(URI.createURI("tessera:/bookkeeping/records"));
    private final IndexedResource deleteResource = new IndexedResource(URI.createURI("tessera:/bookkeeping/deletes"));
    private final EList<EObject> records;
    private final EList<EObject> registered;
    private final EList<EObject> deletes;

    private final Map<Resource, DefaultPartition> byResource = new HashMap<>();
    /** Weak, as {@link PartitionRegistry}'s: an old root holds its whole unloaded tree. */
    private final Map<EObject, DefaultPartition> byRoot = new WeakHashMap<>();
    private final Collection<DefaultPartition> all = new AbstractCollection<>() {
        @Override
        public Iterator<DefaultPartition> iterator() {
            Iterator<EObject> each = registered.iterator();
            return new Iterator<>() {
                @Override
                public boolean hasNext() {
                    return each.hasNext();
                }

                @Override
                public DefaultPartition next() {
                    return partitionOf(each.next());
                }
            };
        }

        @Override
        public int size() {
            return registered.size();
        }
    };
    private final Set<URI> queuedDeleteUris = new AbstractSet<>() {
        @Override
        public boolean contains(Object o) {
            return o instanceof URI uri && isQueuedForDelete(uri);
        }

        @Override
        public Iterator<URI> iterator() {
            Iterator<EObject> each = deletes.iterator();
            return new Iterator<>() {
                @Override
                public boolean hasNext() {
                    return each.hasNext();
                }

                @Override
                public URI next() {
                    return URI.createURI((String) each.next().eGet(MM.uri));
                }
            };
        }

        @Override
        public int size() {
            return deletes.size();
        }
    };

    @SuppressWarnings("unchecked")
    EmfBookkeeping() {
        ResourceSet resourceSet = new ResourceSetImpl();
        resourceSet.getResources().add(recordResource);
        resourceSet.getResources().add(deleteResource);
        EObject bookkeeping = EcoreUtil.create(MM.bookkeeping);
        recordResource.getContents().add(bookkeeping);
        records = (EList<EObject>) bookkeeping.eGet(MM.records);
        registered = (EList<EObject>) bookkeeping.eGet(MM.registered);
        EObject queue = EcoreUtil.create(MM.deleteQueue);
        deleteResource.getContents().add(queue);
        deletes = (EList<EObject>) queue.eGet(MM.deletes);
    }

    // Records

    private EObject record(String id) {
        return id == null ? null : recordResource.byId(id);
    }

    /** The record for {@code id}, made if there is none. */
    private EObject recordFor(String id) {
        EObject record = record(id);
        if (record == null) {
            record = EcoreUtil.create(MM.record);
            record.eSet(MM.recordId, id); // before it is attached: attaching indexes it by its ID
            records.add(record);
        }
        return record;
    }

    private static String idOf(EObject record) {
        return record == null ? null : (String) record.eGet(MM.recordId);
    }

    private static DefaultPartition partitionOf(EObject record) {
        return record == null ? null : (DefaultPartition) record.eGet(MM.partition);
    }

    /** Remove {@code record} if nothing needs it: not registered, and named by no hint and no queued delete. */
    private void prune(EObject record) {
        if (record == null || partitionOf(record) != null || record.eGet(MM.containedIn) != null
                || !((List<?>) record.eGet(MM.contains)).isEmpty()) {
            return;
        }
        for (EObject delete : deletes) {
            if (delete.eGet(MM.mergedInto) == record) {
                return;
            }
        }
        records.remove(record);
    }

    /** How many records the model holds, for tests. */
    synchronized int recordCount() {
        return records.size();
    }

    // The registry (L6)

    @Override
    public synchronized void add(DefaultPartition partition) {
        EObject record = recordFor(partition.id());
        DefaultPartition previous = partitionOf(record);
        if (previous != partition) {
            if (previous != null) {
                unregister(record, previous);
            }
            record.eSet(MM.partition, partition);
            registered.add(record);
        }
        byResource.put(partition.resource(), partition);
        keyRoot(record, partition);
    }

    @Override
    public synchronized void remove(DefaultPartition partition) {
        byResource.remove(partition.resource());
        EObject record = record(partition.id());
        if (record != null && partitionOf(record) != null) {
            unregister(record, partitionOf(record));
            prune(record);
        }
    }

    private void unregister(EObject record, DefaultPartition partition) {
        unkeyRoot(record, partition);
        byResource.remove(partition.resource(), partition);
        registered.remove(record);
        record.eSet(MM.partition, null);
    }

    @Override
    public synchronized void rekeyRoot(DefaultPartition partition) {
        EObject record = record(partition.id());
        if (record != null && partitionOf(record) == partition) {
            keyRoot(record, partition);
        }
    }

    private void keyRoot(EObject record, DefaultPartition partition) {
        unkeyRoot(record, partition);
        EObject root = partition.root();
        byRoot.put(root, partition);
        record.eSet(MM.keyedRoot, new WeakReference<>(root));
    }

    /** As {@link PartitionRegistry}: a root another partition was keyed under since keeps that key. */
    private void unkeyRoot(EObject record, DefaultPartition partition) {
        @SuppressWarnings("unchecked")
        WeakReference<EObject> keyed = (WeakReference<EObject>) record.eGet(MM.keyedRoot);
        EObject old = keyed == null ? null : keyed.get();
        if (old != null && byRoot.get(old) == partition) {
            byRoot.remove(old);
        }
        record.eSet(MM.keyedRoot, null);
    }

    @Override
    public synchronized DefaultPartition byId(String id) {
        return partitionOf(record(id));
    }

    @Override
    public synchronized DefaultPartition byResource(Resource resource) {
        return resource == null ? null : byResource.get(resource);
    }

    @Override
    public synchronized DefaultPartition byRoot(EObject root) {
        return byRoot.get(root);
    }

    @Override
    public synchronized boolean containsId(String id) {
        return byId(id) != null;
    }

    @Override
    public synchronized boolean containsRoot(EObject root) {
        return byRoot.containsKey(root);
    }

    @Override
    public Collection<DefaultPartition> all() {
        return all;
    }

    @Override
    public synchronized List<DefaultPartition> snapshot() {
        return new ArrayList<>(all);
    }

    /** The registry is one structure here, so there is no second map to disagree with the first. */
    @Override
    public synchronized List<DefaultPartition> everyEntry() {
        return snapshot();
    }

    // The containing-partition hints (L9)

    @Override
    public synchronized void recordContainingPartition(String childId, String parentId) {
        recordFor(childId).eSet(MM.containedIn, recordFor(parentId)); // EMF keeps the parent's contains
    }

    @Override
    public synchronized String containingPartitionId(String childId) {
        EObject record = record(childId);
        return record == null ? null : idOf((EObject) record.eGet(MM.containedIn));
    }

    @Override
    public synchronized Map<String, String> containingPartitions() {
        Map<String, String> hints = new LinkedHashMap<>();
        for (EObject record : records) {
            EObject parent = (EObject) record.eGet(MM.containedIn);
            if (parent != null) {
                hints.put(idOf(record), idOf(parent));
            }
        }
        return Map.copyOf(hints);
    }

    // The queued deletes (L10)

    private EObject deleteFor(URI uri) {
        return deleteResource.byId(uri.toString());
    }

    @SuppressWarnings("unchecked")
    private static QueuedDelete valueOf(EObject delete) {
        return new QueuedDelete(URI.createURI((String) delete.eGet(MM.uri)), (String) delete.eGet(MM.partitionId),
                (String) delete.eGet(MM.modelId), (String) delete.eGet(MM.token), (Boolean) delete.eGet(MM.checked),
                idOf((EObject) delete.eGet(MM.mergedInto)), (Set<String>) delete.eGet(MM.targets),
                (Set<String>) delete.eGet(MM.objects), (Boolean) delete.eGet(MM.committed));
    }

    private void write(EObject delete, QueuedDelete value) {
        EObject oldTaker = (EObject) delete.eGet(MM.mergedInto);
        delete.eSet(MM.partitionId, value.id);
        delete.eSet(MM.modelId, value.modelId);
        delete.eSet(MM.token, value.token);
        delete.eSet(MM.checked, value.checked);
        delete.eSet(MM.mergedInto, value.mergedInto == null ? null : recordFor(value.mergedInto));
        delete.eSet(MM.targets, value.targets);
        delete.eSet(MM.objects, value.objects);
        delete.eSet(MM.committed, value.committed());
        if (oldTaker != null && oldTaker != delete.eGet(MM.mergedInto)) {
            prune(oldTaker);
        }
    }

    private void append(QueuedDelete value) {
        EObject delete = EcoreUtil.create(MM.queuedDelete);
        delete.eSet(MM.uri, value.uri.toString()); // before it is attached: attaching indexes it by its ID
        write(delete, value);
        deletes.add(delete);
    }

    @Override
    public synchronized QueuedDelete queuedDelete(URI uri) {
        EObject delete = deleteFor(uri);
        return delete == null ? null : valueOf(delete);
    }

    @Override
    public synchronized boolean isQueuedForDelete(URI uri) {
        return deleteFor(uri) != null;
    }

    @Override
    public synchronized void queueDelete(QueuedDelete delete) {
        EObject queued = deleteFor(delete.uri);
        if (queued != null) {
            write(queued, delete); // in its place, as a map's put
        } else {
            append(delete);
        }
    }

    @Override
    public synchronized void queueDeleteIfAbsent(QueuedDelete delete) {
        if (deleteFor(delete.uri) == null) {
            append(delete);
        }
    }

    @Override
    public synchronized void commitDelete(URI uri) {
        EObject delete = deleteFor(uri);
        if (delete != null) {
            delete.eSet(MM.committed, true);
        }
    }

    @Override
    public synchronized void dequeueDelete(URI uri) {
        EObject delete = deleteFor(uri);
        if (delete != null) {
            EObject taker = (EObject) delete.eGet(MM.mergedInto);
            deletes.remove(delete);
            prune(taker);
        }
    }

    @Override
    public synchronized List<QueuedDelete> queuedDeletes() {
        List<QueuedDelete> values = new ArrayList<>(deletes.size());
        for (EObject delete : deletes) {
            values.add(valueOf(delete));
        }
        return values;
    }

    @Override
    public synchronized int queuedDeleteCount() {
        return deletes.size();
    }

    @Override
    public Set<URI> queuedDeleteUris() {
        return queuedDeleteUris;
    }
}
