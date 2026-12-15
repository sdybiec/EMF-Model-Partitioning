// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.workbench;

import java.io.BufferedReader;
import java.io.FilterOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.URIConverter;
import org.eclipse.emf.ecore.resource.URIHandler;
import org.eclipse.emf.ecore.resource.impl.URIHandlerImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.PartitionWalk;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * Measures what Tessera's settings do to a workload on a given model: for each candidate set of fragmenting
 * references, the model is partitioned into a store of its own; then, for each eviction budget, each workload is run
 * in a fresh JVM, repeated, after a warm-up, and its latency, heap, save time and bytes written are recorded.
 *
 * <p>The workloads are generic, so they run on any model:
 *
 * <ul>
 *   <li>{@code open}: open the store and load the root, from a cold start;</li>
 *   <li>{@code read}: read random objects, each by its URI, as an application resolving references would;</li>
 *   <li>{@code follow}: read random objects and resolve every cross-reference they hold;</li>
 *   <li>{@code update}: change a string attribute of a random object, then save; repeated;</li>
 *   <li>{@code walk}: visit the whole model with Tessera's evicting walk.</li>
 * </ul>
 *
 * <p>The forks load the metamodel from its {@code .ecore} file, so they measure dynamic EMF objects; Tessera's study
 * found generated code within a few percent of them. Heap is measured after two garbage collections, so it is
 * approximate. Results are the median of the repeats with their range; they hold for the machine they ran on.
 *
 * @since 2.3.0
 */
public final class WorkloadBench {

    /** The workloads, in the order they are reported. */
    public static final List<String> WORKLOADS = List.of("open", "read", "follow", "update", "walk");

    private static final String PREFIX = "BENCH ";

    /** What to run. */
    public record Settings(Map<String, Set<EReference>> candidates, List<Long> budgets, List<String> workloads,
            int repeats, int reads, int warmup, int updates, String heap, long seed, boolean forked) {

        /** Checks the settings. */
        public Settings {
            if (candidates.isEmpty()) {
                throw new IllegalArgumentException("at least one candidate is needed");
            }
            for (String w : workloads) {
                if (!WORKLOADS.contains(w)) {
                    throw new IllegalArgumentException("unknown workload " + w + "; known: " + WORKLOADS);
                }
            }
            if (repeats < 1 || reads < 1 || warmup < 0 || updates < 1) {
                throw new IllegalArgumentException("repeats, reads and updates must be at least 1, warm-up 0");
            }
        }
    }

    /** One measured cell: a candidate, a budget and a workload, with each metric's values across repeats. */
    public record Cell(String candidate, long budget, String workload, Map<String, double[]> metrics) {

        /** The median of a metric across the repeats, or NaN. */
        public double median(String metric) {
            double[] values = metrics.get(metric);
            if (values == null || values.length == 0) {
                return Double.NaN;
            }
            double[] sorted = values.clone();
            Arrays.sort(sorted);
            int n = sorted.length;
            return n % 2 == 1 ? sorted[n / 2] : (sorted[n / 2 - 1] + sorted[n / 2]) / 2;
        }
    }

    private WorkloadBench() {
    }

    /**
     * Partitions the model for each candidate and runs every workload under every budget.
     *
     * @param model     the model's root, which stays unchanged: each candidate partitions a copy
     * @param metamodel the {@code .ecore} file the forks load the metamodel from
     * @param work      a directory for the candidates' stores; it must be empty or absent
     * @param settings  what to run
     * @param progress  told of each fork as it finishes
     * @return the cells, candidate by candidate, budget by budget, workload by workload
     * @throws IOException if a store cannot be written or a fork fails
     */
    public static List<Cell> run(EObject model, Path metamodel, Path work, Settings settings,
            Consumer<String> progress) throws IOException {
        if (Files.isDirectory(work)) {
            try (Stream<Path> entries = Files.list(work)) {
                if (entries.findAny().isPresent()) {
                    throw new IOException("the work directory is not empty: " + work);
                }
            }
        }
        Files.createDirectories(work);
        List<Cell> cells = new ArrayList<>();
        for (Map.Entry<String, Set<EReference>> candidate : settings.candidates().entrySet()) {
            Path store = work.resolve(safe(candidate.getKey()));
            String rootId = prepare(model, candidate.getValue(), store);
            for (long budget : settings.budgets()) {
                for (String workload : settings.workloads()) {
                    Map<String, List<Double>> values = new TreeMap<>();
                    for (int r = 0; r < settings.repeats(); r++) {
                        String[] args = {store.toString(), metamodel.toString(), rootId, Long.toString(budget),
                            workload, Integer.toString(settings.reads()), Integer.toString(settings.warmup()),
                            Integer.toString(settings.updates()), Long.toString(settings.seed() + r)};
                        Map<String, Double> result = settings.forked() ? fork(args, settings.heap())
                                : measure(args);
                        result.forEach((k, v) -> values.computeIfAbsent(k, x -> new ArrayList<>()).add(v));
                        progress.accept(candidate.getKey() + ", budget " + budgetLabel(budget) + ", " + workload
                                + ", repeat " + (r + 1) + " of " + settings.repeats());
                    }
                    Map<String, double[]> metrics = new LinkedHashMap<>();
                    values.forEach((k, v) -> metrics.put(k, v.stream().mapToDouble(Double::doubleValue).toArray()));
                    cells.add(new Cell(candidate.getKey(), budget, workload, metrics));
                }
            }
        }
        return cells;
    }

    /** A budget as reported: the number of partitions kept loaded, or "none". */
    public static String budgetLabel(long budget) {
        return budget <= 0 ? "none" : Long.toString(budget);
    }

    private static String safe(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /**
     * Partitions a copy of the model into the store and lists, beside it, every object's URI and the objects with a
     * string attribute that {@code update} can change.
     */
    static String prepare(EObject model, Set<EReference> fragmenting, Path store) throws IOException {
        Files.createDirectories(store);
        DefaultPartitionManager manager = new DefaultPartitionManager(URI.createFileURI(store.toString()));
        PartitioningStrategy.Builder strategy = PartitioningStrategy.newBuilder();
        fragmenting.forEach(strategy::fragmentOn);
        manager.setStrategy(strategy.build());
        ResourceSet resources = manager.resourceSet();
        register(resources, model.eClass().getEPackage());
        Resource mono = resources.createResource(URI.createFileURI(store.resolve("model.xmi").toString()));
        mono.getContents().add(EcoreUtil.copy(model));
        String rootId = manager.partition(mono).id();
        manager.save();
        List<String> objects = new ArrayList<>();
        List<String> writable = new ArrayList<>();
        EObject root = manager.partitionById(rootId).root();
        List<EObject> all = new ArrayList<>(List.of(root));
        root.eAllContents().forEachRemaining(all::add);
        for (EObject object : all) {
            String uri = EcoreUtil.getURI(object).toString();
            objects.add(uri);
            for (EAttribute attribute : object.eClass().getEAllAttributes()) {
                if (attribute.getEAttributeType().getInstanceClass() == String.class && !attribute.isMany()
                        && attribute.isChangeable() && !attribute.isDerived() && !attribute.isTransient()
                        && !attribute.isID()) {
                    writable.add(uri + "\t" + attribute.getName());
                    break;
                }
            }
        }
        Files.write(store.resolveSibling(store.getFileName() + ".objects"), objects, StandardCharsets.UTF_8);
        Files.write(store.resolveSibling(store.getFileName() + ".writable"), writable, StandardCharsets.UTF_8);
        return rootId;
    }

    private static void register(ResourceSet resources, EPackage pkg) {
        EPackage top = pkg;
        while (top.getESuperPackage() != null) {
            top = top.getESuperPackage();
        }
        top.eAllContents().forEachRemaining(o -> {
            if (o instanceof EPackage p) {
                resources.getPackageRegistry().put(p.getNsURI(), p);
            }
        });
        resources.getPackageRegistry().put(top.getNsURI(), top);
    }

    // ---------------------------------------------------------------- the fork

    /**
     * The entry point of a fork: measures one workload once and prints its metrics, one per line.
     *
     * @param args store, metamodel, root id, budget, workload, reads, warm-up, updates, seed
     * @throws IOException if the store cannot be read
     */
    public static void main(String[] args) throws IOException {
        measure(args).forEach((k, v) -> System.out.println(PREFIX + k + " " + v));
    }

    static Map<String, Double> measure(String[] args) throws IOException {
        Path store = Path.of(args[0]);
        Path metamodel = Path.of(args[1]);
        String rootId = args[2];
        long budget = Long.parseLong(args[3]);
        String workload = args[4];
        int reads = Integer.parseInt(args[5]);
        int warmup = Integer.parseInt(args[6]);
        int updates = Integer.parseInt(args[7]);
        Random random = new Random(Long.parseLong(args[8]));
        List<String> objects = Files.readAllLines(store.resolveSibling(store.getFileName() + ".objects"));
        List<String> writable = Files.readAllLines(store.resolveSibling(store.getFileName() + ".writable"));
        Map<String, Double> out = new TreeMap<>();

        long t0 = System.nanoTime();
        DefaultPartitionManager manager = new DefaultPartitionManager(URI.createFileURI(store.toString()));
        ResourceSet resources = manager.resourceSet();
        CountingHandler counter = CountingHandler.install(resources.getURIConverter());
        resources.getResourceFactoryRegistry().getExtensionToFactoryMap()
                .put("ecore", new org.eclipse.emf.ecore.xmi.impl.EcoreResourceFactoryImpl());
        Workbench.registerMetamodel(resources, metamodel.toString());
        if (budget > 0) {
            DefaultEvictionManager eviction = new DefaultEvictionManager();
            eviction.setResidentBudget(budget);
            manager.installEviction(eviction);
        }
        EObject root = manager.attachModel(rootId).root();
        out.put("open ms", ms(System.nanoTime() - t0));
        if (workload.equals("open")) {
            out.put("heap MiB", heapMiB());
            return out;
        }
        if (workload.equals("read") || workload.equals("follow")) {
            for (int i = 0; i < warmup; i++) {
                read(resources, objects.get(random.nextInt(objects.size())), false);
            }
            double[] latencies = new double[reads];
            long loads = 0;
            for (int i = 0; i < reads; i++) {
                long start = System.nanoTime();
                loads += read(resources, objects.get(random.nextInt(objects.size())), workload.equals("follow"));
                latencies[i] = ms(System.nanoTime() - start);
            }
            Arrays.sort(latencies);
            out.put("p50 ms", latencies[(int) Math.ceil(0.50 * reads) - 1]);
            out.put("p95 ms", latencies[(int) Math.ceil(0.95 * reads) - 1]);
            out.put("total ms", Arrays.stream(latencies).sum());
            if (workload.equals("follow")) {
                out.put("references followed", (double) loads);
            }
            out.put("heap MiB", heapMiB());
        } else if (workload.equals("update")) {
            if (writable.isEmpty()) {
                throw new IllegalStateException("the model has no string attribute to update");
            }
            for (int i = 0; i < warmup && i < 5; i++) {
                update(manager, resources, writable.get(random.nextInt(writable.size())), random);
            }
            double[] saves = new double[updates];
            double[] written = new double[updates];
            for (int i = 0; i < updates; i++) {
                long writtenBefore = counter.bytes;
                long start = System.nanoTime();
                update(manager, resources, writable.get(random.nextInt(writable.size())), random);
                saves[i] = ms(System.nanoTime() - start);
                written[i] = counter.bytes - writtenBefore;
            }
            Arrays.sort(saves);
            Arrays.sort(written);
            out.put("save p50 ms", saves[(updates - 1) / 2]);
            out.put("save p95 ms", saves[(int) Math.ceil(0.95 * updates) - 1]);
            out.put("bytes written p50", written[(updates - 1) / 2]);
            out.put("heap MiB", heapMiB());
        } else if (workload.equals("walk")) {
            long start = System.nanoTime();
            long visited = 1;
            try (PartitionWalk walk = manager.walk(root)) {
                while (walk.hasNext()) {
                    walk.next();
                    visited++;
                }
            }
            out.put("walk ms", ms(System.nanoTime() - start));
            out.put("objects visited", (double) visited);
            out.put("heap MiB", heapMiB());
        }
        return out;
    }

    /** Reads one object, and with {@code follow} resolves its cross-references; returns how many it resolved. */
    private static long read(ResourceSet resources, String uri, boolean follow) {
        EObject object = resources.getEObject(URI.createURI(uri), true);
        if (object == null) {
            throw new IllegalStateException("not found: " + uri);
        }
        object.eClass();
        if (!follow) {
            return 0;
        }
        long resolved = 0;
        for (EReference reference : object.eClass().getEAllReferences()) {
            if (reference.isContainment() || reference.isContainer() || reference.isDerived()) {
                continue;
            }
            for (EObject target : ModelStatistics.values(object, reference)) {
                if (EcoreUtil.resolve(target, object) != null) {
                    resolved++;
                }
            }
        }
        return resolved;
    }

    private static void update(DefaultPartitionManager manager, ResourceSet resources, String line, Random random) {
        int tab = line.indexOf('\t');
        EObject object = resources.getEObject(URI.createURI(line.substring(0, tab)), true);
        EAttribute attribute = (EAttribute) object.eClass().getEStructuralFeature(line.substring(tab + 1));
        // Unique every time: a repeat picks the same objects, and setting a value a store already holds changes
        // nothing, so there would be nothing to save. The length stays the same, so the bytes written compare.
        object.eSet(attribute, String.format(Locale.ROOT, "u%016x", random.nextLong() ^ System.nanoTime()));
        manager.save();
    }

    /**
     * Counts the bytes Tessera writes, partitions and sidecars alike: every write goes through the resource set's
     * URI converter, so a handler placed first in its list sees all of them. File times would miss writes, because
     * a file system's clock ticks every few milliseconds.
     */
    static final class CountingHandler extends URIHandlerImpl {
        private final URIHandler next;
        volatile long bytes;

        private CountingHandler(URIHandler next) {
            this.next = next;
        }

        static CountingHandler install(URIConverter converter) {
            URI probe = URI.createFileURI(System.getProperty("java.io.tmpdir"));
            URIHandler file = converter.getURIHandlers().stream().filter(h -> h.canHandle(probe)).findFirst()
                    .orElseThrow(() -> new IllegalStateException("no handler for file URIs"));
            CountingHandler counter = new CountingHandler(file);
            converter.getURIHandlers().add(0, counter);
            return counter;
        }

        @Override
        public boolean canHandle(URI uri) {
            return next.canHandle(uri);
        }

        @Override
        public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
            return new FilterOutputStream(next.createOutputStream(uri, options)) {
                @Override
                public void write(int b) throws IOException {
                    out.write(b);
                    bytes++;
                }

                @Override
                public void write(byte[] b, int off, int len) throws IOException {
                    out.write(b, off, len);
                    bytes += len;
                }
            };
        }

        @Override
        public InputStream createInputStream(URI uri, Map<?, ?> options) throws IOException {
            return next.createInputStream(uri, options);
        }

        @Override
        public void delete(URI uri, Map<?, ?> options) throws IOException {
            next.delete(uri, options);
        }

        @Override
        public boolean exists(URI uri, Map<?, ?> options) {
            return next.exists(uri, options);
        }

        @Override
        public Map<String, ?> getAttributes(URI uri, Map<?, ?> options) {
            return next.getAttributes(uri, options);
        }

        @Override
        public void setAttributes(URI uri, Map<String, ?> attributes, Map<?, ?> options) throws IOException {
            next.setAttributes(uri, attributes, options);
        }

        @Override
        public Map<String, ?> contentDescription(URI uri, Map<?, ?> options) throws IOException {
            return next.contentDescription(uri, options);
        }
    }

    private static double ms(long nanos) {
        return nanos / 1e6;
    }

    private static double heapMiB() {
        System.gc();
        System.gc();
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() / (1024.0 * 1024);
    }

    // ---------------------------------------------------------------- forking

    private static Map<String, Double> fork(String[] args, String heap) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-Xms" + heap);
        command.add("-Xmx" + heap);
        command.add("-cp");
        command.add(classpath());
        command.add(WorkloadBench.class.getName());
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        Map<String, Double> out = new TreeMap<>();
        StringBuilder log = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.startsWith(PREFIX)) {
                    String rest = line.substring(PREFIX.length());
                    int space = rest.lastIndexOf(' ');
                    out.put(rest.substring(0, space), Double.parseDouble(rest.substring(space + 1)));
                } else {
                    log.append(line).append('\n');
                }
            }
        }
        try {
            int status = process.waitFor();
            if (status != 0) {
                throw new IOException("a fork exited with " + status + ":\n" + log);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while waiting for a fork", e);
        }
        return out;
    }

    /** This JVM's class path, with the URLs of an enclosing class loader (as under Maven's exec:java). */
    static String classpath() {
        List<String> entries = new ArrayList<>();
        for (ClassLoader loader = WorkloadBench.class.getClassLoader(); loader != null; loader = loader.getParent()) {
            if (loader instanceof URLClassLoader urls) {
                for (URL url : urls.getURLs()) {
                    try {
                        entries.add(Path.of(url.toURI()).toString());
                    } catch (Exception e) {
                        // not a file URL; skip it
                    }
                }
            }
        }
        entries.addAll(List.of(System.getProperty("java.class.path").split(java.io.File.pathSeparator)));
        return String.join(java.io.File.pathSeparator, entries.stream().distinct().toList());
    }

    /** A number as a report shows it. */
    static String format(double value) {
        if (Double.isNaN(value)) {
            return "-";
        }
        return Math.abs(value) >= 100 ? String.format(Locale.ROOT, "%.0f", value)
                : String.format(Locale.ROOT, "%.2f", value);
    }
}
