// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.BinaryResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;
import com.humanfactor.emf.partitioning.benchmark.runner.MemoryProbe;

/**
 * How Tessera's persisted bookkeeping would cost in EMF's own formats (ADR 0015, option 3): the same records as
 * today's three sharded {@code .properties} sidecars (the partition catalog, the reverse-reference index and the
 * location index), held as an EMF model and written as XMI or as EMF's binary format, in one file or sharded
 * 256 ways as today. Exploratory: one JVM, medians of repeated runs, no forks.
 *
 * <p><b>The data</b> is what Tessera itself writes: a generated library model is partitioned by Tessera at a
 * size and granularity, and the three sidecars it wrote are read back. All three are keyed by partition ID: the
 * catalog's value is the model's ID; the reverse index's, the IDs of the objects the partition refers to in other
 * partitions; the location index's, the IDs of the objects the partition holds (both comma-separated).
 *
 * <p><b>The EMF model</b> is one record per partition, which is what modelling the three sidecars together gives:
 * {@code Bookkeeping} contains {@code PartitionRecord}s with an {@code id} (the EMF ID attribute), a {@code model},
 * and two many-valued string attributes, {@code objects} and {@code targets}, non-unique so that adding to them is
 * not quadratic (a unique attribute list checks every add against the list). Dynamic EMF, as nothing is generated.
 *
 * <p><b>Formats:</b>
 * <ul>
 *   <li>{@code properties-256}: today's sidecars, three prefixes of 256 shards;</li>
 *   <li>{@code xmi-1}, {@code binary-1}: the model in one resource;</li>
 *   <li>{@code xmi-256}, {@code binary-256}: one resource per shard, a partition's record in shard
 *       {@code hash(id) & 255}, as today's sidecars shard;</li>
 *   <li>{@code xmi-csv-256}: as {@code xmi-256}, with {@code objects} and {@code targets} single comma-separated
 *       strings, as today's values are, separating what XMI's one element per value costs from the rest.</li>
 * </ul>
 *
 * <p><b>Operations</b>, each timed as the median of several runs, the files in the OS cache:
 * <ul>
 *   <li>{@code write_all}: write the whole bookkeeping, as a migration or a first save would;</li>
 *   <li>{@code read_all}: read all of it into memory, as a reverse lookup ({@code partitionsOf}, {@code referrers})
 *       does, and the heap it then holds;</li>
 *   <li>{@code point_read}: from nothing loaded, the record of one partition: its model and its objects, as a
 *       partition's load asks;</li>
 *   <li>{@code point_write}: from nothing loaded, change one partition's record (one more object) and persist it as
 *       today's saves do: read what the store holds, apply the change, write it back.</li>
 * </ul>
 */
public final class BookkeepingFormats {

    static final String[] PREFIXES = {"partition-catalog", "xref-index", "location-index"};
    static final int SHARDS = 256;

    /** One partition's records, as the three sidecars hold them. */
    record Row(String id, String model, String targets, String objects) {
    }

    // --- the bookkeeping metamodel, dynamic -------------------------------------------------------------------

    final EPackage pkg;
    final EClass bookkeeping;
    final EReference partitions;
    final EClass record;
    final EAttribute id;
    final EAttribute model;
    final EAttribute objects;
    final EAttribute targets;

    BookkeepingFormats(boolean csv) {
        EcoreFactory f = EcoreFactory.eINSTANCE;
        pkg = f.createEPackage();
        pkg.setName("bookkeeping");
        pkg.setNsPrefix("bk");
        pkg.setNsURI("http://humanfactor.com/tessera/bookkeeping/1.0" + (csv ? "/csv" : ""));
        record = f.createEClass();
        record.setName("PartitionRecord");
        id = attribute(f, "id", 1);
        id.setID(true);
        model = attribute(f, "model", 1);
        objects = attribute(f, "objects", csv ? 1 : -1);
        targets = attribute(f, "targets", csv ? 1 : -1);
        bookkeeping = f.createEClass();
        bookkeeping.setName("Bookkeeping");
        partitions = f.createEReference();
        partitions.setName("partitions");
        partitions.setEType(record);
        partitions.setContainment(true);
        partitions.setUpperBound(-1);
        bookkeeping.getEStructuralFeatures().add(partitions);
        pkg.getEClassifiers().add(bookkeeping);
        pkg.getEClassifiers().add(record);
    }

    private EAttribute attribute(EcoreFactory f, String name, int upper) {
        EAttribute a = f.createEAttribute();
        a.setName(name);
        a.setEType(EcorePackage.Literals.ESTRING);
        a.setUpperBound(upper);
        a.setUnique(false);
        record.getEStructuralFeatures().add(a);
        return a;
    }

    boolean csv() {
        return !objects.isMany();
    }

    EObject toRecord(Row row) {
        EObject r = pkg.getEFactoryInstance().create(record);
        r.eSet(id, row.id());
        r.eSet(model, row.model());
        if (csv()) {
            r.eSet(objects, row.objects());
            r.eSet(targets, row.targets());
        } else {
            addAll(r, objects, row.objects());
            addAll(r, targets, row.targets());
        }
        return r;
    }

    @SuppressWarnings("unchecked")
    private static void addAll(EObject r, EAttribute attribute, String csv) {
        if (csv != null && !csv.isEmpty()) {
            ((EList<String>) r.eGet(attribute)).addAll(Arrays.asList(csv.split(",")));
        }
    }

    @SuppressWarnings("unchecked")
    void addObject(EObject r, String object) {
        if (csv()) {
            String now = (String) r.eGet(objects);
            r.eSet(objects, now == null || now.isEmpty() ? object : now + "," + object);
        } else {
            ((EList<String>) r.eGet(objects)).add(object);
        }
    }

    ResourceSet resourceSet() {
        ResourceSet set = new ResourceSetImpl();
        set.getPackageRegistry().put(pkg.getNsURI(), pkg);
        set.getResourceFactoryRegistry().getExtensionToFactoryMap().put("xmi", (Resource.Factory) uri -> new XMIResourceImpl(uri) {
            @Override
            protected boolean useUUIDs() {
                return false;
            }
        });
        set.getResourceFactoryRegistry().getExtensionToFactoryMap().put("bin", (Resource.Factory) BinaryResourceImpl::new);
        return set;
    }

    // --- the data ---------------------------------------------------------------------------------------------

    /** Partition a generated model with Tessera under {@code dir} and read back the three sidecars it wrote. */
    static List<Row> generate(long objects, String granularity, Path dir) throws IOException {
        Configuration config = ScenarioSupport.configuration("bookkeeping-formats", Configuration.TESSERA, granularity,
                ScenarioSupport.model(HubPolicy.SHARDED, objects), null, null, Map.of())
                .withParam(ExperimentRunner.DATA_SEED_PARAM, "1");
        ScenarioSupport.build(config, dir).write().get();
        Map<String, Map<String, String>> sidecars = new HashMap<>();
        for (String prefix : PREFIXES) {
            Map<String, String> all = new HashMap<>();
            for (int s = 0; s < SHARDS; s++) {
                all.putAll(readProperties(dir.resolve(String.format("%s-%02x.properties", prefix, s))));
            }
            sidecars.put(prefix, all);
        }
        List<Row> rows = new ArrayList<>();
        for (Map.Entry<String, String> catalog : new TreeMap<>(sidecars.get("partition-catalog")).entrySet()) {
            String p = catalog.getKey();
            rows.add(new Row(p, catalog.getValue(), sidecars.get("xref-index").getOrDefault(p, ""),
                    sidecars.get("location-index").getOrDefault(p, "")));
        }
        return rows;
    }

    static int shardOf(String key) {
        return key.hashCode() & (SHARDS - 1);
    }

    // --- formats ----------------------------------------------------------------------------------------------

    /** A way of persisting the rows under a directory. */
    interface Format {
        String name();

        void writeAll(List<Row> rows, Path dir);

        /** Read everything; returns what it holds, kept reachable for the heap reading. */
        Object readAll(Path dir);

        /** From nothing loaded: partition {@code p}'s model and number of objects. */
        String pointRead(Path dir, String p);

        /** From nothing loaded: add {@code object} to partition {@code p}'s objects and persist that. */
        void pointWrite(Path dir, String p, String object);
    }

    /** Today's sidecars: three prefixes of 256 {@code .properties} shards, read and merged on write. */
    static final class PropertiesFormat implements Format {
        @Override
        public String name() {
            return "properties-256";
        }

        @Override
        public void writeAll(List<Row> rows, Path dir) {
            List<Map<String, Map<String, String>>> byPrefix = new ArrayList<>();
            for (int i = 0; i < PREFIXES.length; i++) {
                byPrefix.add(new HashMap<>());
            }
            for (Row row : rows) {
                String shard = String.format("%02x", shardOf(row.id()));
                String[] values = {row.model(), row.targets(), row.objects()};
                for (int i = 0; i < PREFIXES.length; i++) {
                    byPrefix.get(i).computeIfAbsent(shard, k -> new HashMap<>()).put(row.id(), values[i]);
                }
            }
            for (int i = 0; i < PREFIXES.length; i++) {
                for (Map.Entry<String, Map<String, String>> shard : byPrefix.get(i).entrySet()) {
                    writeProperties(dir.resolve(PREFIXES[i] + "-" + shard.getKey() + ".properties"), shard.getValue());
                }
            }
        }

        @Override
        public Object readAll(Path dir) {
            List<Map<String, String>> all = new ArrayList<>();
            for (String prefix : PREFIXES) {
                Map<String, String> entries = new HashMap<>();
                for (int s = 0; s < SHARDS; s++) {
                    entries.putAll(readProperties(dir.resolve(String.format("%s-%02x.properties", prefix, s))));
                }
                all.add(entries);
            }
            return all;
        }

        @Override
        public String pointRead(Path dir, String p) {
            String shard = String.format("%02x", shardOf(p));
            String model = readProperties(dir.resolve("partition-catalog-" + shard + ".properties")).get(p);
            String objects = readProperties(dir.resolve("location-index-" + shard + ".properties")).get(p);
            return model + ":" + objects.split(",").length;
        }

        @Override
        public void pointWrite(Path dir, String p, String object) {
            // A save that adds an object writes the location index's shard; the catalog and the reverse index are
            // unchanged for it, and today's sidecars write only the shards that changed.
            Path file = dir.resolve(String.format("location-index-%02x.properties", shardOf(p)));
            Map<String, String> shard = readProperties(file);
            shard.put(p, shard.get(p) + "," + object);
            writeProperties(file, shard);
        }
    }

    /** The EMF model, as XMI or binary, in one resource or 256. */
    static final class EmfFormat implements Format {
        private final BookkeepingFormats meta;
        private final String extension;
        private final boolean sharded;

        EmfFormat(BookkeepingFormats meta, String extension, boolean sharded) {
            this.meta = meta;
            this.extension = extension;
            this.sharded = sharded;
        }

        @Override
        public String name() {
            return (extension.equals("bin") ? "binary" : "xmi") + (meta.csv() ? "-csv" : "") + (sharded ? "-256" : "-1");
        }

        private URI uri(Path dir, String shard) {
            return URI.createFileURI(dir.resolve("bookkeeping" + (shard == null ? "" : "-" + shard) + "." + extension)
                    .toAbsolutePath().toString());
        }

        private URI uriFor(Path dir, String p) {
            return uri(dir, sharded ? String.format("%02x", shardOf(p)) : null);
        }

        @Override
        public void writeAll(List<Row> rows, Path dir) {
            ResourceSet set = meta.resourceSet();
            Map<URI, EObject> roots = new LinkedHashMap<>();
            for (Row row : rows) {
                EObject root = roots.computeIfAbsent(uriFor(dir, row.id()), u -> {
                    EObject r = meta.pkg.getEFactoryInstance().create(meta.bookkeeping);
                    set.createResource(u).getContents().add(r);
                    return r;
                });
                list(root).add(meta.toRecord(row));
            }
            for (Resource resource : set.getResources()) {
                save(resource);
            }
        }

        @SuppressWarnings("unchecked")
        private EList<EObject> list(EObject root) {
            return (EList<EObject>) root.eGet(meta.partitions);
        }

        @Override
        public Object readAll(Path dir) {
            ResourceSet set = meta.resourceSet();
            if (sharded) {
                for (int s = 0; s < SHARDS; s++) {
                    URI u = uri(dir, String.format("%02x", s));
                    if (Files.exists(Path.of(u.toFileString()))) {
                        load(set, u);
                    }
                }
            } else {
                load(set, uri(dir, null));
            }
            return set;
        }

        @Override
        public String pointRead(Path dir, String p) {
            Resource resource = load(meta.resourceSet(), uriFor(dir, p));
            EObject r = resource.getEObject(p); // by the ID attribute
            Object o = r.eGet(meta.objects);
            int count = o instanceof List<?> l ? l.size() : ((String) o).split(",").length;
            return r.eGet(meta.model) + ":" + count;
        }

        @Override
        public void pointWrite(Path dir, String p, String object) {
            Resource resource = load(meta.resourceSet(), uriFor(dir, p));
            meta.addObject(resource.getEObject(p), object);
            save(resource);
        }

        private Resource load(ResourceSet set, URI u) {
            Resource resource = set.createResource(u);
            try {
                resource.load(extension.equals("xmi") ? XmiOptions.LOAD : Map.of());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return resource;
        }

        private static void save(Resource resource) {
            try {
                resource.save(Map.of());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    // --- files ------------------------------------------------------------------------------------------------

    static Map<String, String> readProperties(Path file) {
        Map<String, String> entries = new HashMap<>();
        if (!Files.exists(file)) {
            return entries;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            props.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (String key : props.stringPropertyNames()) {
            entries.put(key, props.getProperty(key));
        }
        return entries;
    }

    static void writeProperties(Path file, Map<String, String> entries) {
        Properties props = new Properties();
        entries.forEach(props::setProperty);
        try (OutputStream out = Files.newOutputStream(file)) {
            props.store(out, null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static long bytesUnder(Path dir, String glob) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            var matcher = dir.getFileSystem().getPathMatcher("glob:" + glob);
            long total = 0;
            for (Path file : files.filter(f -> matcher.matches(f.getFileName())).toList()) {
                total += Files.size(file);
            }
            return total;
        }
    }

    static void clean(Path dir) throws IOException {
        if (Files.exists(dir)) {
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path file : files.sorted(Collections.reverseOrder()).toList()) {
                    Files.delete(file);
                }
            }
        }
        Files.createDirectories(dir);
    }

    // --- measuring --------------------------------------------------------------------------------------------

    static long medianNanos(int runs, Runnable before, Runnable op) {
        long[] times = new long[runs];
        for (int i = 0; i < runs; i++) {
            before.run();
            long start = System.nanoTime();
            op.run();
            times[i] = System.nanoTime() - start;
        }
        Arrays.sort(times);
        return times[runs / 2];
    }

    static <T> T keep(Supplier<T> op) {
        return op.get();
    }

    /**
     * {@code args}: an output CSV, then cells as {@code objects:granularity} ({@code branch} or {@code book}), e.g.
     * {@code out.csv 10000:branch 100000:book}. The working directory is beside the CSV.
     */
    public static void main(String[] args) throws IOException {
        Path out = Path.of(args[0]).toAbsolutePath();
        Path work = out.resolveSibling("bookkeeping-formats-work");
        List<String> lines = new ArrayList<>();
        lines.add("objects,granularity,partitions,format,bytes,files,write_all_ms,read_all_ms,heap_after_read_all,"
                + "point_read_us,point_write_us");
        for (String cell : Arrays.copyOfRange(args, 1, args.length)) {
            long objects = Long.parseLong(cell.split(":")[0]);
            String granularity = cell.split(":")[1];
            Path source = work.resolve("source");
            clean(source);
            List<Row> rows = generate(objects, granularity, source);
            clean(source);
            System.out.printf(Locale.ROOT, "%d objects at %s: %d partitions%n", objects, granularity, rows.size());
            BookkeepingFormats lists = new BookkeepingFormats(false);
            BookkeepingFormats csvs = new BookkeepingFormats(true);
            List<Format> formats = List.of(new PropertiesFormat(), new EmfFormat(lists, "xmi", false),
                    new EmfFormat(lists, "bin", false), new EmfFormat(lists, "xmi", true), new EmfFormat(lists, "bin", true),
                    new EmfFormat(csvs, "xmi", true));
            int wholeRuns = rows.size() > 50_000 ? 3 : 5;
            Random random = new Random(7);
            List<String> sample = new ArrayList<>();
            for (int i = 0; i < 101; i++) {
                sample.add(rows.get(random.nextInt(rows.size())).id());
            }
            for (Format format : formats) {
                Path dir = work.resolve(format.name());
                long write = medianNanos(wholeRuns, () -> uncheckedClean(dir), () -> format.writeAll(rows, dir));
                long bytes = bytesUnder(dir, "*");
                long files;
                try (Stream<Path> list = Files.list(dir)) {
                    files = list.count();
                }
                long read = medianNanos(wholeRuns, () -> { }, () -> format.readAll(dir));
                long before = MemoryProbe.settledHeap().usedBytes();
                Object held = keep(() -> format.readAll(dir));
                long heap = MemoryProbe.settledHeap().usedBytes() - before;
                java.lang.ref.Reference.reachabilityFence(held);
                int[] next = {0};
                long pointRead = medianNanos(sample.size(), () -> { },
                        () -> format.pointRead(dir, sample.get(next[0]++ % sample.size())));
                int[] write2 = {0};
                long pointWrite = medianNanos(sample.size(), () -> { }, () -> {
                    int i = write2[0]++;
                    format.pointWrite(dir, sample.get(i % sample.size()), "o-added-" + i);
                });
                String line = String.format(Locale.ROOT, "%d,%s,%d,%s,%d,%d,%.1f,%.1f,%d,%.0f,%.0f", objects, granularity,
                        rows.size(), format.name(), bytes, files, write / 1e6, read / 1e6, heap, pointRead / 1e3,
                        pointWrite / 1e3);
                System.out.println(line);
                lines.add(line);
                clean(dir);
            }
            Files.write(out, lines);
        }
        clean(work);
        Files.delete(work);
    }

    private static void uncheckedClean(Path dir) {
        try {
            clean(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
