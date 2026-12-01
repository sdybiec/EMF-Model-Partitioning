// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.heap;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The live objects of an HPROF heap dump ({@code JAVA PROFILE 1.0.2}, as {@code HotSpotDiagnosticMXBean.dumpHeap}
 * writes it), as a compact graph: objects numbered {@code 0 .. size() - 1} in ascending ID order, each with
 * its class, an estimated shallow size and its outgoing references, and one more node, the
 * {@link #superRoot()}, whose references are the dump's GC roots.
 *
 * <p><b>Shallow sizes are estimates</b>, as every dump analyser's are: a dump records field values, not
 * the object layout. This one assumes a 64-bit HotSpot JVM with compressed references and class pointers
 * (the default below a 32 GB heap): a 12-byte object header, 16-byte array header and 4-byte references.
 * An instance's size follows Eclipse MAT's rule, so the two agree object for object: each class in the
 * hierarchy adds its own fields to its superclass's size, rounded up to 4 bytes, and the total is aligned
 * to 8. Arrays are their header plus their elements, aligned to 8. Class objects count 0 (their statics
 * and metadata are runtime overhead the breakdown does not need). {@link #totalShallow()} can be checked against {@code MemoryMXBean}'s heap
 * used after a full collection.
 *
 * <p>An instance references its class object (as Eclipse MAT models it); a class object references its
 * superclass, class loader and the objects in its static fields. The {@code referent} of a
 * {@code java.lang.ref.Reference} (weak, soft, phantom and final references) is not a reference: it does
 * not keep its object alive, so it is no edge, as in MAT. Without that, a weak map such as EMF's
 * {@code XMLResourceImpl.DETACHED_EOBJECT_TO_ID_MAP} would seem to hold every object it has seen.
 *
 * <p>Two passes over the file: the first reads strings and classes, the second the objects, so it does
 * not depend on the order HotSpot writes them in. {@link Capture Captures} read one int or boolean field
 * of chosen instances on the way (a resource's {@code isLoaded}, an EMF object's flags).
 */
public final class HeapGraph {

    /** An int or boolean instance field to read, by the class declaring it and its name. */
    public record Capture(String declaringClass, String field) {
    }

    private static final int HEADER = 12;
    private static final int ARRAY_HEADER = 16;
    private static final int REFERENCE = 4;

    private final int size;
    private final long[] ids;
    private final int[] classOf;
    private final int[] shallow;
    private final int[] edgeStart;
    private final int[] edges;
    private final List<String> classNames;
    private final int[] superClass;
    private final Map<Capture, int[]> captured;

    private HeapGraph(int size, long[] ids, int[] classOf, int[] shallow, int[] edgeStart, int[] edges,
                      List<String> classNames, int[] superClass, Map<Capture, int[]> captured) {
        this.size = size;
        this.ids = ids;
        this.classOf = classOf;
        this.shallow = shallow;
        this.edgeStart = edgeStart;
        this.edges = edges;
        this.classNames = classNames;
        this.superClass = superClass;
        this.captured = captured;
    }

    /** Objects in the dump (the super root not included). */
    public int size() {
        return size;
    }

    /** The virtual node whose references are the GC roots: index {@link #size()}. */
    public int superRoot() {
        return size;
    }

    public long id(int object) {
        return ids[object];
    }

    /** The object's class, as an index into {@link #className}; for a class object, {@code java.lang.Class}'s. */
    public int classOf(int object) {
        return classOf[object];
    }

    public String className(int classIndex) {
        return classNames.get(classIndex);
    }

    public int classCount() {
        return classNames.size();
    }

    /** The superclass's index, or -1. */
    public int superClass(int classIndex) {
        return superClass[classIndex];
    }

    /** Whether class {@code classIndex} is {@code className} or a subclass of it. */
    public boolean isSubclass(int classIndex, String name) {
        for (int c = classIndex; c >= 0; c = superClass[c]) {
            if (classNames.get(c).equals(name)) {
                return true;
            }
        }
        return false;
    }

    public int shallowSize(int object) {
        return object == size ? 0 : shallow[object];
    }

    /** The sum of every object's shallow size. */
    public long totalShallow() {
        long total = 0;
        for (int s : shallow) {
            total += s;
        }
        return total;
    }

    /** Where {@code node}'s references start in {@link #edge}; they end at {@code edgeStart(node + 1)}. */
    public int edgeStart(int node) {
        return edgeStart[node];
    }

    public int edge(int offset) {
        return edges[offset];
    }

    public int edgeCount() {
        return edges.length;
    }

    /** The captured value of {@code capture} for {@code object}, or {@link Integer#MIN_VALUE} if none. */
    public int captured(Capture capture, int object) {
        int[] values = captured.get(capture);
        return values == null || object >= size ? Integer.MIN_VALUE : values[object];
    }

    /** The object with dump ID {@code id}, or -1. */
    public int indexOf(long id) {
        int index = Arrays.binarySearch(ids, id);
        return index >= 0 ? index : -1;
    }

    // --- reading ---------------------------------------------------------------------------------------

    private static final int UTF8 = 0x01;
    private static final int LOAD_CLASS = 0x02;
    private static final int HEAP_DUMP = 0x0C;
    private static final int HEAP_DUMP_SEGMENT = 0x1C;

    private static final int CLASS_DUMP = 0x20;
    private static final int INSTANCE_DUMP = 0x21;
    private static final int OBJ_ARRAY_DUMP = 0x22;
    private static final int PRIM_ARRAY_DUMP = 0x23;

    private static final int OBJECT_TYPE = 2;

    /** A class from a CLASS DUMP: its object ID, superclass, loader, instance fields and static references. */
    private static final class ClassInfo {
        long id;
        long superId;
        long loaderId;
        long[] fieldNames;
        byte[] fieldTypes;
        long[] staticRefs;
        int index;
        ClassInfo superInfo;
        int[] captureSlot; // per field: the capture it fills, or -1
        int weakSlot = -1; // the field that is java.lang.ref.Reference's referent, if this is that class
        int unalignedSize = -1; // MAT's per-level size: superclass size + own fields, rounded up to 4

        int unalignedSize() {
            if (unalignedSize < 0) {
                int own = 0;
                for (byte type : fieldTypes) {
                    own += Reader.memorySize(type);
                }
                unalignedSize = superInfo == null ? HEADER : (superInfo.unalignedSize() + own + 3) & ~3;
            }
            return unalignedSize;
        }
    }

    public static HeapGraph read(Path file, List<Capture> captures) throws IOException {
        return read(file, captures, false);
    }

    /**
     * As {@link #read(Path, List)}; with {@code followReferents}, a {@code Reference}'s referent is an
     * edge after all, as Eclipse MAT counts it. Only for comparing with MAT.
     */
    public static HeapGraph read(Path file, List<Capture> captures, boolean followReferents) throws IOException {
        Reader reader = new Reader(captures, followReferents);
        reader.firstPass(file);
        reader.secondPass(file);
        return reader.build();
    }

    private static final class Reader {
        private final List<Capture> captures;
        private int idSize;
        private final Map<Long, String> strings = new HashMap<>();
        private final Map<Long, Long> classNameIds = new HashMap<>(); // class object id -> name string id
        private final Map<Long, ClassInfo> classes = new HashMap<>();
        private final List<ClassInfo> classList = new ArrayList<>();
        private int classClassIndex = -1;

        // pass 2, in file order
        private int count;
        private long[] ids = new long[1 << 16];
        private int[] classOf = new int[1 << 16];
        private int[] shallow = new int[1 << 16];
        private int[] edgeEnd = new int[1 << 16]; // exclusive end of this object's targets in targets
        private int[][] capturedInFileOrder;
        private long[] targets = new long[1 << 18];
        private int targetCount;
        private long[] roots = new long[1 << 12];
        private int rootCount;

        private final boolean followReferents;

        Reader(List<Capture> captures, boolean followReferents) {
            this.followReferents = followReferents;
            this.captures = List.copyOf(captures);
            capturedInFileOrder = new int[captures.size()][1 << 16];
        }

        private DataInputStream open(Path file) throws IOException {
            InputStream in = new BufferedInputStream(Files.newInputStream(file), 1 << 20);
            DataInputStream data = new DataInputStream(in);
            StringBuilder format = new StringBuilder();
            for (int b = data.read(); b > 0; b = data.read()) {
                format.append((char) b);
            }
            if (!format.toString().startsWith("JAVA PROFILE 1.0")) {
                throw new IOException("not an HPROF heap dump: " + format);
            }
            idSize = data.readInt();
            if (idSize != 4 && idSize != 8) {
                throw new IOException("unsupported identifier size " + idSize);
            }
            data.readLong(); // timestamp
            return data;
        }

        private long readId(DataInputStream in) throws IOException {
            return idSize == 8 ? in.readLong() : in.readInt() & 0xFFFF_FFFFL;
        }

        void firstPass(Path file) throws IOException {
            try (DataInputStream in = open(file)) {
                while (true) {
                    int tag;
                    try {
                        tag = in.readUnsignedByte();
                    } catch (EOFException end) {
                        break;
                    }
                    in.readInt(); // time
                    long length = in.readInt() & 0xFFFF_FFFFL;
                    switch (tag) {
                        case UTF8 -> {
                            long id = readId(in);
                            byte[] bytes = new byte[(int) (length - idSize)];
                            in.readFully(bytes);
                            strings.put(id, new String(bytes, StandardCharsets.UTF_8));
                        }
                        case LOAD_CLASS -> {
                            in.readInt();
                            long classId = readId(in);
                            in.readInt();
                            classNameIds.put(classId, readId(in));
                        }
                        case HEAP_DUMP, HEAP_DUMP_SEGMENT -> readClasses(in, length);
                        default -> in.skipNBytes(length);
                    }
                }
            }
            for (ClassInfo info : classList) {
                info.superInfo = classes.get(info.superId);
            }
            for (ClassInfo info : classList) {
                if ("java.lang.Class".equals(name(info))) {
                    classClassIndex = info.index;
                }
                if ("java.lang.ref.Reference".equals(name(info))) {
                    for (int f = 0; f < info.fieldNames.length; f++) {
                        if ("referent".equals(strings.get(info.fieldNames[f]))) {
                            info.weakSlot = f;
                        }
                    }
                }
                info.captureSlot = new int[info.fieldNames.length];
                for (int f = 0; f < info.fieldNames.length; f++) {
                    info.captureSlot[f] = -1;
                    for (int c = 0; c < captures.size(); c++) {
                        Capture capture = captures.get(c);
                        if (capture.declaringClass().equals(name(info))
                                && capture.field().equals(strings.get(info.fieldNames[f]))) {
                            info.captureSlot[f] = c;
                        }
                    }
                }
            }
        }

        private String name(ClassInfo info) {
            Long nameId = classNameIds.get(info.id);
            String name = nameId == null ? null : strings.get(nameId);
            return name == null ? "unknown@" + Long.toHexString(info.id) : name.replace('/', '.');
        }

        private void readClasses(DataInputStream in, long length) throws IOException {
            long end = length;
            long read = 0;
            while (read < end) {
                int sub = in.readUnsignedByte();
                read += 1;
                if (sub == CLASS_DUMP) {
                    ClassInfo info = new ClassInfo();
                    info.id = readId(in);
                    in.readInt();
                    info.superId = readId(in);
                    info.loaderId = readId(in);
                    readId(in); // signers
                    readId(in); // protection domain
                    readId(in);
                    readId(in);
                    in.readInt(); // instance size
                    read += 7L * idSize + 8;
                    int constants = in.readUnsignedShort();
                    read += 2;
                    for (int i = 0; i < constants; i++) {
                        in.readUnsignedShort();
                        int type = in.readUnsignedByte();
                        read += 3 + skipValue(in, type);
                    }
                    int statics = in.readUnsignedShort();
                    read += 2;
                    long[] refs = new long[statics];
                    int refCount = 0;
                    for (int i = 0; i < statics; i++) {
                        readId(in);
                        int type = in.readUnsignedByte();
                        read += idSize + 1;
                        if (type == OBJECT_TYPE) {
                            long ref = readId(in);
                            read += idSize;
                            if (ref != 0) {
                                refs[refCount++] = ref;
                            }
                        } else {
                            read += skipValue(in, type);
                        }
                    }
                    info.staticRefs = Arrays.copyOf(refs, refCount);
                    int fields = in.readUnsignedShort();
                    read += 2;
                    info.fieldNames = new long[fields];
                    info.fieldTypes = new byte[fields];
                    for (int i = 0; i < fields; i++) {
                        info.fieldNames[i] = readId(in);
                        info.fieldTypes[i] = (byte) in.readUnsignedByte();
                        read += idSize + 1;
                    }
                    info.index = classList.size();
                    classList.add(info);
                    classes.put(info.id, info);
                } else {
                    read += skipSubRecord(in, sub);
                }
            }
        }

        /** Skip one heap-dump sub-record other than a class dump; returns the bytes it took after its tag. */
        private long skipSubRecord(DataInputStream in, int sub) throws IOException {
            switch (sub) {
                case INSTANCE_DUMP -> {
                    in.skipNBytes(idSize + 4L + idSize);
                    int bytes = in.readInt();
                    in.skipNBytes(bytes);
                    return 2L * idSize + 8 + bytes;
                }
                case OBJ_ARRAY_DUMP -> {
                    in.skipNBytes(idSize + 4L);
                    int length = in.readInt();
                    in.skipNBytes(idSize + (long) length * idSize);
                    return idSize + 8L + idSize + (long) length * idSize;
                }
                case PRIM_ARRAY_DUMP -> {
                    in.skipNBytes(idSize + 4L);
                    int length = in.readInt();
                    int type = in.readUnsignedByte();
                    long bytes = (long) length * valueSize(type);
                    in.skipNBytes(bytes);
                    return idSize + 9L + bytes;
                }
                default -> {
                    long bytes = rootBytes(sub);
                    in.skipNBytes(bytes);
                    return bytes;
                }
            }
        }

        /** The size of a GC-root sub-record after its tag. */
        private long rootBytes(int sub) throws IOException {
            return switch (sub) {
                case 0xFF, 0x05, 0x07 -> idSize;                 // unknown, sticky class, monitor used
                case 0x01 -> 2L * idSize;                          // JNI global
                case 0x02, 0x03, 0x08 -> idSize + 8L;              // JNI local, Java frame, thread object
                case 0x04, 0x06 -> idSize + 4L;                    // native stack, thread block
                default -> throw new IOException("unknown heap dump sub-record 0x" + Integer.toHexString(sub));
            };
        }

        private long skipValue(DataInputStream in, int type) throws IOException {
            int bytes = valueSize(type);
            in.skipNBytes(bytes);
            return bytes;
        }

        private int valueSize(int type) throws IOException {
            return switch (type) {
                case OBJECT_TYPE -> idSize;
                case 4, 8 -> 1;          // boolean, byte
                case 5, 9 -> 2;          // char, short
                case 6, 10 -> 4;         // float, int
                case 7, 11 -> 8;         // double, long
                default -> throw new IOException("unknown basic type " + type);
            };
        }

        /** The in-memory size of a field or array element of {@code type} (references compressed). */
        private static int memorySize(int type) {
            return switch (type) {
                case OBJECT_TYPE -> REFERENCE;
                case 4, 8 -> 1;
                case 5, 9 -> 2;
                case 6, 10 -> 4;
                default -> 8;
            };
        }

        void secondPass(Path file) throws IOException {
            for (ClassInfo info : classList) { // class objects first
                int object = newObject(info.id, classClassIndex, 0);
                addTarget(info.superId);
                addTarget(info.loaderId);
                for (long ref : info.staticRefs) {
                    addTarget(ref);
                }
                edgeEnd[object] = targetCount;
            }
            try (DataInputStream in = open(file)) {
                while (true) {
                    int tag;
                    try {
                        tag = in.readUnsignedByte();
                    } catch (EOFException end) {
                        break;
                    }
                    in.readInt();
                    long length = in.readInt() & 0xFFFF_FFFFL;
                    if (tag == HEAP_DUMP || tag == HEAP_DUMP_SEGMENT) {
                        readObjects(in, length);
                    } else {
                        in.skipNBytes(length);
                    }
                }
            }
        }

        private void readObjects(DataInputStream in, long length) throws IOException {
            long read = 0;
            while (read < length) {
                int sub = in.readUnsignedByte();
                read += 1;
                switch (sub) {
                    case CLASS_DUMP -> read += skipClassDump(in);
                    case INSTANCE_DUMP -> {
                        long id = readId(in);
                        in.readInt();
                        ClassInfo info = classes.get(readId(in));
                        int bytes = in.readInt();
                        read += 2L * idSize + 8 + bytes;
                        if (info == null) {
                            in.skipNBytes(bytes);
                            continue;
                        }
                        int object = newObject(id, info.index, 0);
                        addTarget(info.id); // an instance holds its class
                        for (ClassInfo c = info; c != null; c = c.superInfo) {
                            for (int f = 0; f < c.fieldTypes.length; f++) {
                                int type = c.fieldTypes[f];
                                if (type == OBJECT_TYPE) {
                                    long target = readId(in);
                                    if (f != c.weakSlot || followReferents) {
                                        addTarget(target);
                                    }
                                } else {
                                    int slot = c.captureSlot[f];
                                    long value = readValue(in, type);
                                    if (slot >= 0) {
                                        capturedInFileOrder[slot][object] = (int) value;
                                    }
                                }
                            }
                        }
                        shallow[object] = align(info.unalignedSize());
                        edgeEnd[object] = targetCount;
                    }
                    case OBJ_ARRAY_DUMP -> {
                        long id = readId(in);
                        in.readInt();
                        int elements = in.readInt();
                        ClassInfo info = classes.get(readId(in));
                        read += 2L * idSize + 8 + (long) elements * idSize;
                        int object = newObject(id, info == null ? classClassIndex : info.index,
                                align(ARRAY_HEADER + elements * REFERENCE));
                        if (info != null) {
                            addTarget(info.id);
                        }
                        for (int e = 0; e < elements; e++) {
                            addTarget(readId(in));
                        }
                        edgeEnd[object] = targetCount;
                    }
                    case PRIM_ARRAY_DUMP -> {
                        long id = readId(in);
                        in.readInt();
                        int elements = in.readInt();
                        int type = in.readUnsignedByte();
                        long bytes = (long) elements * valueSize(type);
                        in.skipNBytes(bytes);
                        read += idSize + 9L + bytes;
                        int object = newObject(id, primitiveArrayClass(type),
                                align((int) Math.min(Integer.MAX_VALUE, ARRAY_HEADER + (long) elements * memorySize(type))));
                        edgeEnd[object] = targetCount;
                    }
                    default -> {
                        long rootId = readId(in);
                        long rest = rootBytes(sub) - idSize;
                        in.skipNBytes(rest);
                        read += idSize + rest;
                        if (rootCount == roots.length) {
                            roots = Arrays.copyOf(roots, roots.length * 2);
                        }
                        roots[rootCount++] = rootId;
                    }
                }
            }
        }

        private final Map<Integer, Integer> primitiveArrayClasses = new HashMap<>();

        /** A synthetic class index for primitive arrays of {@code type} (their class is not in the dump as an object). */
        private int primitiveArrayClass(int type) {
            return primitiveArrayClasses.computeIfAbsent(type, t -> {
                ClassInfo info = new ClassInfo();
                info.index = classList.size();
                info.fieldNames = new long[0];
                info.fieldTypes = new byte[0];
                info.staticRefs = new long[0];
                info.captureSlot = new int[0];
                classList.add(info);
                syntheticNames.put(info.index, switch (t) {
                    case 4 -> "boolean[]";
                    case 5 -> "char[]";
                    case 6 -> "float[]";
                    case 7 -> "double[]";
                    case 8 -> "byte[]";
                    case 9 -> "short[]";
                    case 10 -> "int[]";
                    default -> "long[]";
                });
                return info.index;
            });
        }

        private final Map<Integer, String> syntheticNames = new HashMap<>();

        private long readValue(DataInputStream in, int type) throws IOException {
            return switch (type) {
                case 4, 8 -> in.readByte();
                case 5, 9 -> in.readShort();
                case 6, 10 -> in.readInt();
                default -> in.readLong();
            };
        }

        private long skipClassDump(DataInputStream in) throws IOException {
            long read = 7L * idSize + 8;
            in.skipNBytes(read);
            int constants = in.readUnsignedShort();
            read += 2;
            for (int i = 0; i < constants; i++) {
                in.readUnsignedShort();
                int type = in.readUnsignedByte();
                read += 3 + skipValue(in, type);
            }
            int statics = in.readUnsignedShort();
            read += 2;
            for (int i = 0; i < statics; i++) {
                readId(in);
                int type = in.readUnsignedByte();
                read += idSize + 1 + skipValue(in, type);
            }
            int fields = in.readUnsignedShort();
            read += 2;
            in.skipNBytes((long) fields * (idSize + 1));
            return read + (long) fields * (idSize + 1);
        }

        private int newObject(long id, int classIndex, int size) {
            if (count == ids.length) {
                int grown = ids.length * 2;
                ids = Arrays.copyOf(ids, grown);
                classOf = Arrays.copyOf(classOf, grown);
                shallow = Arrays.copyOf(shallow, grown);
                edgeEnd = Arrays.copyOf(edgeEnd, grown);
                for (int c = 0; c < capturedInFileOrder.length; c++) {
                    capturedInFileOrder[c] = Arrays.copyOf(capturedInFileOrder[c], grown);
                }
            }
            ids[count] = id;
            classOf[count] = classIndex;
            shallow[count] = size;
            edgeEnd[count] = targetCount;
            for (int[] values : capturedInFileOrder) {
                values[count] = Integer.MIN_VALUE;
            }
            return count++;
        }

        private void addTarget(long id) {
            if (id == 0) {
                return;
            }
            if (targetCount == targets.length) {
                targets = Arrays.copyOf(targets, targets.length * 2);
            }
            targets[targetCount++] = id;
        }

        HeapGraph build() {
            int n = count;
            long[] sorted = Arrays.copyOf(ids, n);
            Arrays.sort(sorted);
            int[] position = new int[n];
            for (int i = 0; i < n; i++) {
                position[i] = Arrays.binarySearch(sorted, ids[i]);
            }
            int[] sortedClass = new int[n];
            int[] sortedShallow = new int[n];
            List<int[]> sortedCaptured = new ArrayList<>();
            for (int c = 0; c < captures.size(); c++) {
                sortedCaptured.add(new int[n]);
            }
            int[] degree = new int[n + 2];
            int[] resolved = new int[targetCount];
            for (int i = 0; i < n; i++) {
                int p = position[i];
                sortedClass[p] = classOf[i];
                sortedShallow[p] = shallow[i];
                for (int c = 0; c < captures.size(); c++) {
                    sortedCaptured.get(c)[p] = capturedInFileOrder[c][i];
                }
                int start = i == 0 ? 0 : edgeEnd[i - 1];
                for (int t = start; t < edgeEnd[i]; t++) {
                    int target = Arrays.binarySearch(sorted, targets[t]);
                    resolved[t] = target;
                    if (target >= 0) {
                        degree[p + 1]++;
                    }
                }
            }
            int[] rootTargets = new int[rootCount];
            int rootEdges = 0;
            for (int r = 0; r < rootCount; r++) {
                int target = Arrays.binarySearch(sorted, roots[r]);
                if (target >= 0) {
                    rootTargets[rootEdges++] = target;
                }
            }
            degree[n + 1] = rootEdges;
            int[] start = new int[n + 2];
            for (int i = 1; i <= n + 1; i++) {
                start[i] = start[i - 1] + degree[i];
            }
            int[] edges = new int[start[n + 1]];
            int[] fill = Arrays.copyOf(start, n + 1);
            for (int i = 0; i < n; i++) {
                int p = position[i];
                int begin = i == 0 ? 0 : edgeEnd[i - 1];
                for (int t = begin; t < edgeEnd[i]; t++) {
                    if (resolved[t] >= 0) {
                        edges[fill[p]++] = resolved[t];
                    }
                }
            }
            System.arraycopy(rootTargets, 0, edges, start[n], rootEdges);

            List<String> names = new ArrayList<>();
            int[] supers = new int[classList.size()];
            for (ClassInfo info : classList) {
                String synthetic = syntheticNames.get(info.index);
                names.add(synthetic != null ? synthetic : name(info));
                supers[info.index] = info.superInfo == null ? -1 : info.superInfo.index;
            }
            Map<Capture, int[]> capturedValues = new HashMap<>();
            for (int c = 0; c < captures.size(); c++) {
                capturedValues.put(captures.get(c), sortedCaptured.get(c));
            }
            return new HeapGraph(n, sorted, sortedClass, sortedShallow, start, edges, names, supers, capturedValues);
        }

        private static int align(int size) {
            return (size + 7) & ~7;
        }
    }
}
