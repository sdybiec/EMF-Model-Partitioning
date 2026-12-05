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
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import org.eclipse.emf.common.util.BasicDiagnostic;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.DiagnosticChain;
import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EValidator;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.DynamicEObjectImpl;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.impl.EValidatorRegistryImpl;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.util.EObjectValidator;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.impl.EcoreResourceFactoryImpl;

import com.humanfactor.emf.partitioning.eviction.EvictionMarks;

/**
 * {@link Bookkeeping} as an EMF model (ADR 0015): the metamodel in {@code tessera-bookkeeping.ecore}, held
 * as dynamic EMF in a resource set of its own, never the managed one, so that no adapter, maintenance or undo
 * history of the application's sees it. Chosen in place of {@link MapBookkeeping} by
 * {@code -Dtessera.bookkeeping=emf} ({@link Bookkeeping#create}), to run every test under it.
 *
 * <p>What the model holds:
 * <ul>
 *   <li>a {@code PartitionRecord} for each partition ID the bookkeeping knows of: one registered, or one a hint or a
 *       queued delete names. The ID is the record's EMF ID. A registered record holds its {@link DefaultPartition}
 *       in a transient attribute, and {@code Bookkeeping.registered} lists the registered records in the order
 *       registered. A registered record is also its partition's {@link PartitionCell}: the partition's state, root,
 *       store token and version are held there, and nowhere else;</li>
 *   <li>a {@code Model} for each model with a registered partition, with its partitions (opposite
 *       {@code PartitionRecord.model}) and its root partition;</li>
 *   <li>the hints (L9) as the reference {@code containedIn}, whose opposite {@code contains} EMF keeps;</li>
 *   <li>the eviction manager's marks ({@link #evictionMarks()}): each partition's pin and holds on its record, and the
 *       partitions a structural move holds, with the open operations and suspensions, on the bookkeeping;</li>
 *   <li>the queued deletes (L10), in order, each with {@code mergedInto} a reference to the record of the partition
 *       that took in its content. The objects and targets a delete keeps are per-object data, held as they are.</li>
 * </ul>
 *
 * <p>The lookups by resource and by root stay Java indexes beside the model, as ADR 0015 says. A record no longer
 * registered, named by no hint and no queued delete, is removed; its partition keeps it as its cell. The rules about
 * the bookkeeping alone are EMF constraints, checked by {@link #validate}.
 *
 * <p><b>Lookup by ID.</b> EMF keeps a resource's intrinsic-ID map current as objects are attached and detached, but
 * a lookup that misses it then scans the whole resource. The bookkeeping misses often (a partition not registered,
 * a URI not queued, which the delete guard asks of every load), so {@link IndexedResource} answers from the map
 * alone.
 *
 * <p><b>Threading.</b> Every method is synchronized: an unload records a hint and moves a partition's state without
 * the manager's lock, and an EMF model, unlike the concurrent map it replaces, is not safe to change from two threads.
 * The locks are taken in one order: the eviction manager's, then a partition's, then this bookkeeping's.
 */
final class EmfBookkeeping implements Bookkeeping {

    /** The metamodel's classes and features, loaded once. */
    private static final class Metamodel {
        final EPackage pkg;
        final EClass bookkeeping;
        final EReference records;
        final EReference registered;
        final EReference heldForOperation;
        final EAttribute operations;
        final EAttribute suspensions;
        final EAttribute pinned;
        final EAttribute holds;
        final EClass record;
        final EAttribute recordId;
        final EAttribute partition;
        final EAttribute keyedRoot;
        final EReference containedIn;
        final EReference contains;
        final EReference model;
        final EAttribute state;
        final EAttribute root;
        final EAttribute storeToken;
        final EAttribute version;
        /** The literal of each {@link PartitionState}, by its ordinal. */
        final EEnumLiteral[] states;
        final EClass models;
        final EReference modelList;
        final EClass modelClass;
        final EAttribute modelKey;
        final EReference modelRoot;
        final EReference modelPartitions;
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
            this.pkg = pkg;
            bookkeeping = eClass(pkg, "Bookkeeping");
            records = (EReference) feature(bookkeeping, "records");
            registered = (EReference) feature(bookkeeping, "registered");
            heldForOperation = (EReference) feature(bookkeeping, "heldForOperation");
            operations = (EAttribute) feature(bookkeeping, "operations");
            suspensions = (EAttribute) feature(bookkeeping, "suspensions");
            record = eClass(pkg, "PartitionRecord");
            recordId = (EAttribute) feature(record, "id");
            partition = (EAttribute) feature(record, "partition");
            keyedRoot = (EAttribute) feature(record, "keyedRoot");
            containedIn = (EReference) feature(record, "containedIn");
            contains = (EReference) feature(record, "contains");
            model = (EReference) feature(record, "model");
            state = (EAttribute) feature(record, "state");
            root = (EAttribute) feature(record, "root");
            storeToken = (EAttribute) feature(record, "storeToken");
            version = (EAttribute) feature(record, "version");
            pinned = (EAttribute) feature(record, "pinned");
            holds = (EAttribute) feature(record, "holds");
            EEnum stateEnum = (EEnum) state.getEType();
            states = new EEnumLiteral[PartitionState.values().length];
            for (PartitionState each : PartitionState.values()) {
                states[each.ordinal()] = stateEnum.getEEnumLiteral(each.name());
                if (states[each.ordinal()] == null) {
                    throw new IllegalStateException("PartitionState in tessera-bookkeeping.ecore has no " + each);
                }
            }
            models = eClass(pkg, "Models");
            modelList = (EReference) feature(models, "models");
            modelClass = eClass(pkg, "Model");
            modelKey = (EAttribute) feature(modelClass, "id");
            modelRoot = (EReference) feature(modelClass, "root");
            modelPartitions = (EReference) feature(modelClass, "partitions");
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

    /**
     * A partition record: a dynamic EMF object of class {@code PartitionRecord} that is also the
     * {@link PartitionCell} of the partition it registers. Its accessors take the bookkeeping's lock, as every
     * other method here does: the state is read and written on unload, without the manager's lock.
     */
    private static final class Record extends DynamicEObjectImpl implements PartitionCell {
        private static final PartitionState[] STATES = PartitionState.values();

        private final EmfBookkeeping owner;

        Record(EmfBookkeeping owner, String id) {
            super(MM.record);
            this.owner = owner;
            eSet(MM.recordId, id); // before it is attached: attaching indexes it by its ID
        }

        @Override
        public PartitionState state() {
            synchronized (owner) {
                if (!eIsSet(MM.state)) {
                    return null;
                }
                return STATES[((EEnumLiteral) eGet(MM.state)).getValue()];
            }
        }

        @Override
        public void setState(PartitionState state) {
            synchronized (owner) {
                if (state == null) {
                    eUnset(MM.state);
                } else {
                    eSet(MM.state, MM.states[state.ordinal()]);
                }
            }
        }

        @Override
        public EObject root() {
            synchronized (owner) {
                return (EObject) eGet(MM.root);
            }
        }

        @Override
        public void setRoot(EObject root) {
            synchronized (owner) {
                eSet(MM.root, root);
            }
        }

        @Override
        public String storeToken() {
            synchronized (owner) {
                return (String) eGet(MM.storeToken);
            }
        }

        @Override
        public void setStoreToken(String token) {
            synchronized (owner) {
                eSet(MM.storeToken, token);
            }
        }

        @Override
        public long version() {
            synchronized (owner) {
                return (Long) eGet(MM.version);
            }
        }

        @Override
        public void setVersion(long version) {
            synchronized (owner) {
                eSet(MM.version, version);
            }
        }
    }

    private final IndexedResource recordResource = new IndexedResource(URI.createURI("tessera:/bookkeeping/records"));
    private final IndexedResource deleteResource = new IndexedResource(URI.createURI("tessera:/bookkeeping/deletes"));
    private final IndexedResource modelResource = new IndexedResource(URI.createURI("tessera:/bookkeeping/models"));
    private final EObject root;
    private final EList<EObject> records;
    private final EList<EObject> models;
    private final EList<EObject> heldForOperation;
    private final EvictionMarks marks = new Marks();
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
        resourceSet.getResources().add(modelResource);
        root = EcoreUtil.create(MM.bookkeeping);
        recordResource.getContents().add(root);
        records = (EList<EObject>) root.eGet(MM.records);
        registered = (EList<EObject>) root.eGet(MM.registered);
        heldForOperation = (EList<EObject>) root.eGet(MM.heldForOperation);
        EObject queue = EcoreUtil.create(MM.deleteQueue);
        deleteResource.getContents().add(queue);
        deletes = (EList<EObject>) queue.eGet(MM.deletes);
        EObject modelsRoot = EcoreUtil.create(MM.models);
        modelResource.getContents().add(modelsRoot);
        models = (EList<EObject>) modelsRoot.eGet(MM.modelList);
    }

    // Records

    private EObject record(String id) {
        return id == null ? null : recordResource.byId(id);
    }

    /** The record for {@code id}, made if there is none. */
    private EObject recordFor(String id) {
        EObject record = record(id);
        if (record == null) {
            record = new Record(this, id);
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

    // The rules (ADR 0015): the bookkeeping's own, as EMF constraints

    /** The context key for the {@link PartitionCatalog} the R4 constraint reads. */
    static final String CATALOG = "tessera.catalog";
    /** The context key for the partitions the eviction manager counts as resident, which R6 compares; optional. */
    static final String RESIDENT = "tessera.resident";

    /**
     * The violations of the bookkeeping's own rules, as {@link PartitionInvariants} words them, checked by EMF's
     * {@link Diagnostician} through {@link Validator}: R10 (lifecycle), R4 (the catalog's side, and the partition's
     * model), R6 (eviction accounting, if {@code context} has {@link #RESIDENT}) and R7 (nothing left over), with
     * EMF's own constraints on the model, such as paired opposites. Reads only.
     */
    synchronized List<String> validate(Map<Object, Object> context) {
        Map<Object, Object> withRoot = new HashMap<>(context);
        BasicDiagnostic diagnostics = new BasicDiagnostic();
        DIAGNOSTICIAN.validate(root, diagnostics, withRoot);
        DIAGNOSTICIAN.validate(modelResource.getContents().get(0), diagnostics, withRoot);
        List<String> violations = new ArrayList<>();
        for (Diagnostic each : diagnostics.getChildren()) {
            if (each.getSeverity() >= Diagnostic.WARNING) {
                violations.add(each.getSource().equals(Validator.SOURCE)
                        ? each.getMessage() : "bookkeeping model: " + each.getMessage());
            }
        }
        return violations;
    }

    private static final Diagnostician DIAGNOSTICIAN;

    static {
        EValidator.Registry registry = new EValidatorRegistryImpl(); // this package only: none registered globally
        registry.put(MM.pkg, new Validator());
        DIAGNOSTICIAN = new Diagnostician(registry);
    }

    /**
     * The bookkeeping's rules as an {@link EValidator}: EMF's own constraints on every object ({@link EObjectValidator}),
     * and Tessera's. A state transition is checked where it is made ({@link DefaultPartition#moveTo}); at rest, a
     * registered partition's state must be one a registered partition can have.
     */
    private static final class Validator extends EObjectValidator {
        static final String SOURCE = "com.humanfactor.emf.partitioning.bookkeeping";

        @Override
        protected EPackage getEPackage() {
            return MM.pkg;
        }

        @Override
        public boolean validate(EClass eClass, EObject object, DiagnosticChain diagnostics, Map<Object, Object> context) {
            boolean valid = super.validate(eClass, object, diagnostics, context);
            List<String> found = new ArrayList<>();
            if (eClass == MM.record && partitionOf(object) != null) {
                record(object, partitionOf(object), context, found);
            } else if (eClass == MM.bookkeeping) {
                bookkeeping(object, context, found);
            }
            for (String violation : found) {
                diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, SOURCE, 0, violation, new Object[] {object}));
            }
            return valid && found.isEmpty();
        }

        /** R10, and R4: the catalog's side, and the model the record is in. */
        private static void record(EObject record, DefaultPartition partition, Map<Object, Object> context,
                                   List<String> found) {
            PartitionState state = partition.state();
            boolean loaded = partition.resource().isLoaded();
            if (state == PartitionState.DELETED || state == PartitionState.RELEASED) {
                found.add("R10 partition " + partition.id() + " is registered but " + state);
            } else if (loaded != (state != PartitionState.EVICTED)) {
                found.add("R10 partition " + partition.id() + " is " + state + " but "
                        + (loaded ? "loaded" : "not loaded"));
            }
            if (context.get(CATALOG) instanceof PartitionCatalog catalog) {
                String recorded = catalog.modelIdOf(partition.id());
                if (recorded != null && !recorded.equals(partition.modelId())) {
                    found.add("R4 partition " + partition.id() + " is in model " + partition.modelId()
                            + ", the catalog says " + recorded);
                }
            }
            EObject model = (EObject) record.eGet(MM.model);
            String modelId = model == null ? null : (String) model.eGet(MM.modelKey);
            if (!partition.modelId().equals(modelId)) {
                found.add("R4 partition " + partition.id() + " is in model " + partition.modelId()
                        + ", but its record is in model " + modelId);
            } else if (partition.id().equals(modelId) != (model.eGet(MM.modelRoot) == record)) {
                found.add("R4 partition " + partition.id() + (partition.id().equals(modelId)
                        ? " roots model " + modelId + " but the model does not name it its root"
                        : " is named the root of model " + modelId));
            }
        }

        /** R6, if the context has the resident partitions, and R7: what the eviction manager's marks leave over. */
        @SuppressWarnings("unchecked")
        private static void bookkeeping(EObject root, Map<Object, Object> context, List<String> found) {
            if (context.get(RESIDENT) instanceof Collection<?> counted) {
                Set<Object> resident = Collections.newSetFromMap(new IdentityHashMap<>());
                resident.addAll(counted);
                List<EObject> registered = (List<EObject>) root.eGet(MM.registered);
                Map<String, DefaultPartition> byId = new HashMap<>();
                for (EObject record : registered) {
                    DefaultPartition partition = partitionOf(record);
                    byId.put(partition.id(), partition);
                    if (partition.isLoaded() && !resident.contains(partition)) {
                        found.add("R6 partition " + partition.id() + " is loaded but not counted against the budget");
                    }
                }
                for (Object each : counted) {
                    Partition partition = (Partition) each;
                    if (byId.get(partition.id()) != partition) {
                        found.add("R6 partition " + partition.id()
                                + " is counted against the budget but not registered");
                    } else if (!partition.isLoaded()) {
                        found.add("R6 partition " + partition.id() + " is counted against the budget but not loaded");
                    }
                }
            }
            if (!((List<EObject>) root.eGet(MM.heldForOperation)).isEmpty()) {
                found.add("R7 a structural move still holds partitions resident");
            }
            if ((Integer) root.eGet(MM.operations) > 0) {
                found.add("R7 an operation is still open");
            }
        }
    }

    // The eviction manager's marks

    @Override
    public EvictionMarks evictionMarks() {
        return marks;
    }

    /** The record of {@code partition} if it is a partition of this bookkeeping, or {@code null}. */
    private Record recordOf(Partition partition) {
        return partition instanceof DefaultPartition dp && dp.cell() instanceof Record record && record.owner == this
                ? record : null;
    }

    private Record requireRecord(Partition partition) {
        Record record = recordOf(partition);
        if (record == null) {
            throw new IllegalArgumentException("not a partition of this manager: " + partition);
        }
        return record;
    }

    /**
     * {@link EvictionMarks} in the model: a partition's pin and holds on its record, which it keeps registered or
     * not, and the rest on the bookkeeping. Under this bookkeeping's lock, which the eviction manager's lock comes
     * before.
     */
    private final class Marks implements EvictionMarks {

        @Override
        public void pin(Partition partition) {
            synchronized (EmfBookkeeping.this) {
                requireRecord(partition).eSet(MM.pinned, true);
            }
        }

        @Override
        public void unpin(Partition partition) {
            synchronized (EmfBookkeeping.this) {
                Record record = recordOf(partition);
                if (record != null) {
                    record.eSet(MM.pinned, false);
                }
            }
        }

        @Override
        public boolean isPinned(Partition partition) {
            synchronized (EmfBookkeeping.this) {
                Record record = recordOf(partition);
                return record != null && (Boolean) record.eGet(MM.pinned);
            }
        }

        @Override
        public void hold(Partition partition) {
            synchronized (EmfBookkeeping.this) {
                Record record = requireRecord(partition);
                record.eSet(MM.holds, (Integer) record.eGet(MM.holds) + 1);
            }
        }

        @Override
        public void release(Partition partition) {
            synchronized (EmfBookkeeping.this) {
                Record record = recordOf(partition);
                int holds = record == null ? 0 : (Integer) record.eGet(MM.holds);
                if (holds > 0) {
                    record.eSet(MM.holds, holds - 1);
                }
            }
        }

        @Override
        public boolean isHeld(Partition partition) {
            synchronized (EmfBookkeeping.this) {
                Record record = recordOf(partition);
                return record != null && (Integer) record.eGet(MM.holds) > 0;
            }
        }

        @Override
        public void holdForOperation(Partition partition) {
            synchronized (EmfBookkeeping.this) {
                Record record = requireRecord(partition);
                if (!heldForOperation.contains(record)) {
                    heldForOperation.add(record);
                }
            }
        }

        @Override
        public void releaseForOperation() {
            synchronized (EmfBookkeeping.this) {
                heldForOperation.clear();
            }
        }

        @Override
        public boolean isHeldForOperation(Partition partition) {
            synchronized (EmfBookkeeping.this) {
                Record record = recordOf(partition);
                return record != null && heldForOperation.contains(record);
            }
        }

        @Override
        public boolean anyHeldForOperation() {
            synchronized (EmfBookkeeping.this) {
                return !heldForOperation.isEmpty();
            }
        }

        @Override
        public void forget(Partition partition) {
            synchronized (EmfBookkeeping.this) {
                Record record = recordOf(partition);
                if (record != null) {
                    record.eSet(MM.pinned, false);
                    record.eSet(MM.holds, 0);
                    heldForOperation.remove(record);
                }
            }
        }

        @Override
        public int operations() {
            synchronized (EmfBookkeeping.this) {
                return (Integer) root.eGet(MM.operations);
            }
        }

        @Override
        public void setOperations(int operations) {
            synchronized (EmfBookkeeping.this) {
                root.eSet(MM.operations, operations);
            }
        }

        @Override
        public int suspensions() {
            synchronized (EmfBookkeeping.this) {
                return (Integer) root.eGet(MM.suspensions);
            }
        }

        @Override
        public void setSuspensions(int suspensions) {
            synchronized (EmfBookkeeping.this) {
                root.eSet(MM.suspensions, suspensions);
            }
        }

        @Override
        public List<Partition> pinned() {
            synchronized (EmfBookkeeping.this) {
                List<Partition> pinned = new ArrayList<>();
                for (EObject record : registered) {
                    if ((Boolean) record.eGet(MM.pinned)) {
                        pinned.add(partitionOf(record));
                    }
                }
                return pinned;
            }
        }

        @Override
        public Map<Partition, Integer> holds() {
            synchronized (EmfBookkeeping.this) {
                Map<Partition, Integer> holds = new HashMap<>();
                for (EObject record : registered) {
                    int count = (Integer) record.eGet(MM.holds);
                    if (count > 0) {
                        holds.put(partitionOf(record), count);
                    }
                }
                return holds;
            }
        }

        @Override
        public List<Partition> heldForOperation() {
            synchronized (EmfBookkeeping.this) {
                List<Partition> held = new ArrayList<>();
                for (EObject record : heldForOperation) {
                    held.add(partitionOf(record));
                }
                return held;
            }
        }
    }

    /** How many records the model holds, for tests. */
    synchronized int recordCount() {
        return records.size();
    }

    /** The IDs of the partitions registered in model {@code modelId}, in the order registered; for tests. */
    @SuppressWarnings("unchecked")
    synchronized List<String> partitionsOfModel(String modelId) {
        EObject model = modelResource.byId(modelId);
        List<String> ids = new ArrayList<>();
        if (model != null) {
            for (EObject record : (List<EObject>) model.eGet(MM.modelPartitions)) {
                ids.add(idOf(record));
            }
        }
        return ids;
    }

    /** The ID of model {@code modelId}'s root partition, while it is registered; for tests. */
    synchronized String rootOfModel(String modelId) {
        EObject model = modelResource.byId(modelId);
        return model == null ? null : idOf((EObject) model.eGet(MM.modelRoot));
    }

    /** How many models the bookkeeping holds, for tests. */
    synchronized int modelCount() {
        return models.size();
    }

    // The registry (L6)

    /**
     * Register {@code partition}, with its record as its cell. The partition keeps a record of this bookkeeping once
     * it has one, registered or not: so its state, read after it is removed, is its own. A record another partition
     * of the same ID left, or one a hint or a queued delete made, is replaced by this one, which takes over the hints
     * and merges that name it.
     */
    @Override
    public void add(DefaultPartition partition) {
        Record mine = cellFor(partition);
        partition.moveCellTo(mine); // outside this lock: the partition's lock is always taken first
        synchronized (this) {
            register(partition, mine);
        }
    }

    private synchronized Record cellFor(DefaultPartition partition) {
        return partition.cell() instanceof Record record && record.owner == this
                ? record : new Record(this, partition.id());
    }

    private void register(DefaultPartition partition, Record mine) {
        EObject existing = record(partition.id());
        if (existing != null && existing != mine) {
            DefaultPartition previous = partitionOf(existing);
            if (previous != null) {
                unregister(existing, previous);
            }
            takeOver(existing, mine);
            records.remove(existing);
        }
        if (mine.eResource() == null) {
            records.add(mine); // attaching indexes it by its ID
        }
        if (partitionOf(mine) != partition) {
            mine.eSet(MM.partition, partition);
            registered.add(mine);
            EObject model = modelFor(partition.modelId());
            mine.eSet(MM.model, model); // EMF adds it to the model's partitions
            if (partition.id().equals(partition.modelId())) {
                model.eSet(MM.modelRoot, mine);
            }
        }
        byResource.put(partition.resource(), partition);
        keyRoot(mine, partition);
    }

    /** Move the hints and merges that name {@code from} to {@code to}. */
    @SuppressWarnings("unchecked")
    private void takeOver(EObject from, EObject to) {
        EObject parent = (EObject) from.eGet(MM.containedIn);
        if (parent != null) {
            from.eSet(MM.containedIn, null);
            if (to.eGet(MM.containedIn) == null) {
                to.eSet(MM.containedIn, parent == from ? to : parent);
            }
        }
        for (EObject child : new ArrayList<>((List<EObject>) from.eGet(MM.contains))) {
            child.eSet(MM.containedIn, to);
        }
        for (EObject delete : deletes) {
            if (delete.eGet(MM.mergedInto) == from) {
                delete.eSet(MM.mergedInto, to);
            }
        }
    }

    /** The model {@code id}, made if there is none. */
    private EObject modelFor(String id) {
        EObject model = modelResource.byId(id);
        if (model == null) {
            model = EcoreUtil.create(MM.modelClass);
            model.eSet(MM.modelKey, id); // before it is attached: attaching indexes it by its ID
            models.add(model);
        }
        return model;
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

    @SuppressWarnings("unchecked")
    private void unregister(EObject record, DefaultPartition partition) {
        unkeyRoot(record, partition);
        byResource.remove(partition.resource(), partition);
        registered.remove(record);
        record.eSet(MM.partition, null);
        EObject model = (EObject) record.eGet(MM.model);
        if (model != null) {
            record.eSet(MM.model, null); // EMF removes it from the model's partitions
            if (model.eGet(MM.modelRoot) == record) {
                model.eSet(MM.modelRoot, null);
            }
            if (((List<EObject>) model.eGet(MM.modelPartitions)).isEmpty()) {
                models.remove(model);
            }
        }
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
