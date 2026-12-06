// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.util.InternalEList;

import com.humanfactor.emf.partitioning.internal.IdList;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarEntry;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarFactory;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage;

/**
 * One shard of a sidecar as an EMF resource (ADR 0017, step 1): its contents are the shard's entries, all of one
 * class of Tessera's stored sidecar model, one a partition, found by the partition's ID. This is the seam the stored
 * format turns on: it reads and writes the shard's bytes; {@link ShardedSidecar} decides which shards to read and
 * write, and merges.
 *
 * <p><b>Stored as {@code .properties}</b>, as before ADR 0017: one line a partition, its ID the key, its one value
 * the value (a model ID, or an {@link IdList} as its comma-separated string). So a shard written here reads the same
 * in an earlier Tessera, and one written there reads here. The lines are in the order of their keys, with no date, so
 * a shard whose entries are the same is written as the same bytes.
 *
 * <p><b>Its own ID map.</b> EMF's resource finds an object by ID through an optional map that, on a miss, scans every
 * object of the resource, and a lookup of a partition the shard does not hold is the common miss. So the entries are
 * kept in a map of the resource's own, in step with its contents ({@link #attached}, {@link #detached}), and the
 * contents are added without EMF's check for a duplicate, which would cost the whole list an add: the keys of a
 * {@code .properties} file are unique already.
 *
 * <p>Modification is not tracked: a shard is written when a stored value in it changed, which {@link #put} and
 * {@link #remove} report, never on a touch.
 */
final class SidecarResource extends ResourceImpl {

    private final EClass entryClass;
    /** The entries' one stored value besides the ID. */
    private final EAttribute value;
    private final String header;
    private final Map<String, SidecarEntry> byId = new HashMap<>();

    /**
     * @param uri        the shard's file
     * @param entryClass the class of its entries, one of the stored sidecar model's
     * @param header     the comment its file begins with
     */
    SidecarResource(URI uri, EClass entryClass, String header) {
        super(uri);
        this.entryClass = entryClass;
        this.value = valueAttribute(entryClass);
        this.header = header;
    }

    /** The one attribute of {@code entryClass} besides the partition's ID: what a sidecar stores for a partition. */
    static EAttribute valueAttribute(EClass entryClass) {
        EAttribute found = null;
        for (EAttribute attribute : entryClass.getEAllAttributes()) {
            if (attribute != SidecarPackage.Literals.SIDECAR_ENTRY__PARTITION) {
                if (found != null) {
                    throw new IllegalArgumentException(entryClass.getName() + " stores more than one value");
                }
                found = attribute;
            }
        }
        if (found == null || !SidecarPackage.Literals.SIDECAR_ENTRY.isSuperTypeOf(entryClass)) {
            throw new IllegalArgumentException(entryClass.getName() + " is not a sidecar entry with a value");
        }
        return found;
    }

    /** The value stored for {@code partition}, or {@code null} if the shard has no entry for it. */
    Object get(String partition) {
        SidecarEntry entry = byId.get(partition);
        return entry == null ? null : entry.eGet(value);
    }

    /**
     * Store {@code newValue} for {@code partition}, a {@code String} or an {@link IdList} as the entry class has it.
     *
     * @return whether the stored value changed: {@code false} if the shard held that value already
     */
    boolean put(String partition, Object newValue) {
        SidecarEntry entry = byId.get(partition);
        if (entry != null) {
            if (newValue.equals(entry.eGet(value))) {
                return false;
            }
            entry.eSet(value, newValue);
            return true;
        }
        ((InternalEList<EObject>) getContents()).addUnique(entry(partition, newValue));
        return true;
    }

    /** Remove {@code partition}'s entry; returns whether there was one. */
    boolean remove(String partition) {
        SidecarEntry entry = byId.get(partition);
        if (entry == null) {
            return false;
        }
        getContents().remove(entry);
        return true;
    }

    boolean isEmpty() {
        return byId.isEmpty();
    }

    /** The entries, by partition ID, read-only. */
    Map<String, SidecarEntry> entries() {
        return Collections.unmodifiableMap(byId);
    }

    /** The stored value of {@code entry}. */
    Object valueOf(SidecarEntry entry) {
        return entry.eGet(value);
    }

    /** A copy of this shard, as a resource of its own for {@code uri}: the values are immutable, and shared. */
    SidecarResource copy() {
        SidecarResource copy = new SidecarResource(getURI(), entryClass, header);
        List<EObject> entries = new ArrayList<>(byId.size());
        byId.forEach((partition, entry) -> entries.add(copy.entry(partition, entry.eGet(value))));
        ((InternalEList<EObject>) copy.getContents()).addAllUnique(entries);
        return copy;
    }

    private SidecarEntry entry(String partition, Object entryValue) {
        SidecarEntry entry = (SidecarEntry) SidecarFactory.eINSTANCE.create(entryClass);
        entry.setPartition(partition);
        entry.eSet(value, entryValue);
        return entry;
    }

    @Override
    protected EObject getEObjectByID(String id) {
        return byId.get(id);
    }

    @Override
    public void attached(EObject eObject) {
        super.attached(eObject);
        if (eObject instanceof SidecarEntry entry) {
            byId.put(entry.getPartition(), entry);
        }
    }

    @Override
    public void detached(EObject eObject) {
        super.detached(eObject);
        if (eObject instanceof SidecarEntry entry) {
            byId.remove(entry.getPartition(), entry);
        }
    }

    /** Read a {@code .properties} shard: each key a partition, each value its entry's value as stored. */
    @Override
    protected void doLoad(InputStream in, Map<?, ?> options) throws IOException {
        Properties properties = new Properties();
        properties.load(in);
        List<EObject> entries = new ArrayList<>(properties.size());
        properties.forEach((partition, stored) -> entries.add(entry((String) partition, fromString((String) stored))));
        ((InternalEList<EObject>) getContents()).addAllUnique(entries);
    }

    /** Write the shard as {@code .properties}: keys in order, after the header comment, with no date. */
    @Override
    protected void doSave(OutputStream out, Map<?, ?> options) throws IOException {
        Properties sorted = new Sorted();
        byId.forEach((partition, entry) -> sorted.setProperty(partition, entry.eGet(value).toString()));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        sorted.store(bytes, header); // ISO 8859-1, anything beyond it escaped, as before ADR 0017
        // Properties.store writes the header, then the date, each a comment line: leave the date out.
        String written = bytes.toString(StandardCharsets.ISO_8859_1);
        int afterHeader = written.indexOf('\n') + 1;
        int afterDate = written.indexOf('\n', afterHeader) + 1;
        String withoutDate = written.substring(0, afterHeader) + written.substring(afterDate);
        out.write(withoutDate.getBytes(StandardCharsets.ISO_8859_1));
    }

    private Object fromString(String stored) {
        return value.getEAttributeType() == SidecarPackage.Literals.ID_LIST ? IdList.valueOf(stored) : stored;
    }

    /** Properties whose {@code store} writes its entries in the order of their keys. */
    private static final class Sorted extends Properties {
        private static final long serialVersionUID = 1L;

        @Override
        public Set<Map.Entry<Object, Object>> entrySet() {
            TreeMap<Object, Object> ordered = new TreeMap<>();
            for (Map.Entry<Object, Object> entry : super.entrySet()) {
                ordered.put(entry.getKey(), entry.getValue());
            }
            return Collections.synchronizedSet(ordered.entrySet());
        }
    }
}
