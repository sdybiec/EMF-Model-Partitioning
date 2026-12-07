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
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.InternalEList;
import org.eclipse.emf.ecore.xmi.XMLParserPool;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import org.eclipse.emf.ecore.xmi.impl.XMLParserPoolImpl;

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
 * <p><b>Stored in its {@link SidecarFormat}</b>, which {@link ShardedSidecar} sets before it reads or writes the shard:
 * <ul>
 *   <li>{@code .properties}, as before ADR 0017: one line a partition, its ID the key, its one value the value (a
 *       model ID, or an {@link IdList} as its comma-separated string). So a shard written here reads the same in an
 *       earlier Tessera, and one written there reads here.</li>
 *   <li>XMI (step 2, the default from 2.0): the entries as the stored sidecar model's objects, through EMF's own
 *       {@link XMIResourceImpl}, over a resource set that knows only that model's package. An {@link IdList} is the
 *       string its data type converts it to. A file whose objects are not this shard's class of entry fails its
 *       read. XMI shards are read with parsers from one pool
 *       ({@link #PARSER_POOL}): a session's first re-home reads two sidecars whole, up to 512 shards, and a parser
 *       made for each costs as much as the read.</li>
 * </ul>
 * In every format the entries are written in the order of their partitions' IDs, with no date, so a shard whose
 * entries are the same is written as the same bytes.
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
    /** The format the shard is read and written in: {@code .properties} unless {@link ShardedSidecar} sets another. */
    private SidecarFormat format = SidecarFormat.PROPERTIES;

    /** When {@link ShardedSidecar} last asked for this shard, on its store's clock ({@link SidecarStore#tick}). */
    long lastUsed;
    /** {@link #estimatedBytes()}, once worked out; -1 until then, and again after a change. */
    private long estimate = -1;

    /**
     * The heap an entry holds besides its two strings' characters: the entry object, its place in the contents and in
     * the ID map, the strings' headers, and for an index the {@link IdList} that wraps its string. Measured at about
     * 160 to 220 bytes; the larger is taken.
     */
    static final long ENTRY_BYTES = 220;
    /** The heap a shard holds with no entries: the resource, its contents list and its ID map. */
    static final long SHARD_BYTES = 2_048;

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

    /**
     * An estimate of the heap this shard holds: {@link #SHARD_BYTES}, and for each entry {@link #ENTRY_BYTES} and its
     * ID's and value's characters, one byte each, as Java stores a Latin-1 string. Worked out once, and again after a
     * change; for the sidecars' memory budget (ADR 0017, step 3), which needs to be about right, not exact.
     */
    long estimatedBytes() {
        if (estimate < 0) {
            long bytes = SHARD_BYTES;
            for (Map.Entry<String, SidecarEntry> entry : byId.entrySet()) {
                bytes += ENTRY_BYTES + entry.getKey().length() + entry.getValue().eGet(value).toString().length();
            }
            estimate = bytes;
        }
        return estimate;
    }

    /** Read and write the shard in {@code format} from now on. */
    void setFormat(SidecarFormat format) {
        this.format = format;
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
            estimate = -1;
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
        copy.format = format;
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
            estimate = -1;
        }
    }

    @Override
    public void detached(EObject eObject) {
        super.detached(eObject);
        if (eObject instanceof SidecarEntry entry) {
            byId.remove(entry.getPartition(), entry);
            estimate = -1;
        }
    }

    /** Read the shard in its format. */
    @Override
    protected void doLoad(InputStream in, Map<?, ?> options) throws IOException {
        if (format == SidecarFormat.PROPERTIES) {
            loadProperties(in);
            return;
        }
        Resource stored = scratch();
        stored.load(in, XMI_LOAD_OPTIONS);
        List<EObject> entries = new ArrayList<>(stored.getContents());
        for (EObject entry : entries) {
            if (!entryClass.isInstance(entry)) {
                throw new IOException("sidecar shard " + getURI().lastSegment() + " holds a " + entry.eClass().getName()
                        + " where it holds " + entryClass.getName() + "s");
            }
        }
        stored.getContents().clear(); // out of the scratch resource, into this one
        ((InternalEList<EObject>) getContents()).addAllUnique(entries);
    }

    /** Write the shard in its format: in the order of the partitions' IDs, with no date. */
    @Override
    protected void doSave(OutputStream out, Map<?, ?> options) throws IOException {
        if (format == SidecarFormat.PROPERTIES) {
            saveProperties(out);
            return;
        }
        Resource stored = scratch();
        List<EObject> entries = new ArrayList<>(byId.size());
        new TreeMap<>(byId).forEach((partition, entry) -> entries.add(entry(partition, entry.eGet(value))));
        ((InternalEList<EObject>) stored.getContents()).addAllUnique(entries); // copies: the values are shared
        stored.save(out, XMI_OPTIONS);
    }

    private static final Map<String, Object> XMI_OPTIONS = Map.of(XMLResource.OPTION_ENCODING, "UTF-8");

    /**
     * The SAX parsers XMI shards are read with, kept between reads, by every shard of every manager in the JVM, as
     * EMF's pool is meant to be shared; it hands a parser to one read at a time.
     */
    private static final XMLParserPool PARSER_POOL = new XMLParserPoolImpl();

    private static final Map<String, Object> XMI_LOAD_OPTIONS = Map.of(XMLResource.OPTION_USE_PARSER_POOL, PARSER_POOL);

    /**
     * An empty XMI resource of EMF's for this shard, in a resource set of its own that knows the stored sidecar model's
     * package, and no other: never the managed resource set, nor EMF's global registry.
     */
    private Resource scratch() {
        ResourceSet set = new ResourceSetImpl();
        set.getPackageRegistry().put(SidecarPackage.eNS_URI, SidecarPackage.eINSTANCE);
        Resource stored = new XMIResourceImpl(getURI());
        set.getResources().add(stored);
        return stored;
    }

    /** Read a {@code .properties} shard: each key a partition, each value its entry's value as stored. */
    private void loadProperties(InputStream in) throws IOException {
        Properties properties = new Properties();
        properties.load(in);
        List<EObject> entries = new ArrayList<>(properties.size());
        properties.forEach((partition, stored) -> entries.add(entry((String) partition, fromString((String) stored))));
        ((InternalEList<EObject>) getContents()).addAllUnique(entries);
    }

    /** Write the shard as {@code .properties}: keys in order, after the header comment, with no date. */
    private void saveProperties(OutputStream out) throws IOException {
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
