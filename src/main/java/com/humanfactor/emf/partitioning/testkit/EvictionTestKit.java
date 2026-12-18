// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.testkit;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

/**
 * Runs an application's script of what it does with its model in several cells, and reports where the cells differ
 * from a model in one resource, with no Tessera:
 *
 * <ul>
 *   <li><b>one resource:</b> the model in one XMI file, in a plain resource set: what the application was written for,
 *       and what every other cell is judged against;
 *   <li><b>Tessera:</b> the model partitioned, with no eviction;
 *   <li><b>Tessera, budget B:</b> with a {@link DefaultEvictionManager} keeping at most B partitions loaded, for each
 *       budget given.
 * </ul>
 *
 * <p>The script runs once in each cell, against a {@link Session}. It records what the application would see with
 * {@link Session#observe} and {@link Session#step}: a step's observation is compared by its text, so it should not
 * show identities or hash codes. After the script, the kit reads the stored model back in a fresh session and
 * compares it with the one-resource cell's, object by object, by containment path. A cell that differs anywhere is
 * reported:
 *
 * <pre>{@code
 * EvictionTestKit.Report report = EvictionTestKit.builder()
 *         .model(() -> MyModels.sample())                          // the model, built in memory
 *         .manager(base -> MyApp.configure(new DefaultPartitionManager(base)))  // packages, strategy
 *         .budgets(2, 4)
 *         .directory(tempDir)
 *         .run(session -> {
 *             MyEditor editor = new MyEditor(session.resourceSet(), session.root());
 *             session.step("select", () -> editor.select("Task 3"));
 *             session.step("browse", editor::expandAll);
 *             session.step("rename", () -> editor.rename("Task 3", "Done"));
 *             session.observe("title shown", editor::selectedTitle);
 *             session.save();
 *         });
 * report.assertNoDifferences();
 * }</pre>
 *
 * <p>The manager factory is called for each session a cell opens, and must configure it as the application does: its
 * packages and its partitioning strategy. The kit installs the eviction manager itself.
 *
 * @since 2.5.0
 */
public final class EvictionTestKit {

    /** The name of the cell every other is judged against. */
    public static final String ONE_RESOURCE = "one resource";

    private Supplier<? extends EObject> model;
    private Function<URI, DefaultPartitionManager> manager;
    private int[] budgets = {2};
    private Path directory;

    private EvictionTestKit() {
    }

    /** A kit to configure. */
    public static EvictionTestKit builder() {
        return new EvictionTestKit();
    }

    /** The model each cell starts from, built in memory. Called once; each cell gets its own copy. */
    public EvictionTestKit model(Supplier<? extends EObject> model) {
        this.model = model;
        return this;
    }

    /** A manager over the store at a base URI, configured as the application configures it. */
    public EvictionTestKit manager(Function<URI, DefaultPartitionManager> manager) {
        this.manager = manager;
        return this;
    }

    /** The eviction budgets to run under, in partitions, besides no eviction. By default, 2. */
    public EvictionTestKit budgets(int... budgets) {
        for (int budget : budgets) {
            if (budget < 1) {
                throw new IllegalArgumentException("a budget is at least 1: " + budget);
            }
        }
        this.budgets = budgets.clone();
        return this;
    }

    /** The directory the cells' stores go in, one subdirectory each. */
    public EvictionTestKit directory(Path directory) {
        this.directory = directory;
        return this;
    }

    /** Runs {@code script} in each cell and reports the differences. */
    public Report run(Script script) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(manager, "manager");
        Objects.requireNonNull(directory, "directory");
        EObject original = model.get();
        List<CellResult> results = new ArrayList<>();
        results.add(runCell(new Cell(ONE_RESOURCE, false, 0), original, script));
        results.add(runCell(new Cell("Tessera", true, 0), original, script));
        for (int budget : budgets) {
            results.add(runCell(new Cell("Tessera, budget " + budget, true, budget), original, script));
        }
        return new Report(results);
    }

    private CellResult runCell(Cell cell, EObject original, Script script) {
        Path dir = directory.resolve(cell.name.replace(", ", "-").replace(' ', '-'));
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        URI base = URI.createFileURI(dir.toAbsolutePath().toString());
        Store store = cell.partitioned ? new TesseraStore(base, manager, cell.budget) : new OneResourceStore(base);
        store.create(EcoreUtil.copy(original));
        Session session = new Session(cell.name, store);
        session.open();
        try {
            script.run(session);
        } catch (Exception | AssertionError e) {
            session.record("(the script)", "threw " + e.getClass().getSimpleName());
        }
        List<String> stored;
        try {
            stored = ModelDump.of(store.readBack());
        } catch (RuntimeException e) {
            stored = List.of("(the stored model could not be read: " + e.getClass().getSimpleName() + ")");
        }
        return new CellResult(cell.name, session.observations(), stored);
    }

    /** An application's script: what it does with its model, and what it would see. */
    @FunctionalInterface
    public interface Script {
        void run(Session session) throws Exception;
    }

    private record Cell(String name, boolean partitioned, int budget) {
    }

    /** One run of the script: the model as the cell opened it, and what the script has seen. */
    public static final class Session {

        private final String cell;
        private final Store store;
        private final List<Map.Entry<String, String>> observations = new ArrayList<>();
        private final java.util.Map<String, Integer> seen = new java.util.HashMap<>();
        private EObject root;

        private Session(String cell, Store store) {
            this.cell = cell;
            this.store = store;
        }

        private void open() {
            root = store.open();
        }

        /** The cell's name. */
        public String cell() {
            return cell;
        }

        /** The model's root, as this session opened it. */
        public EObject root() {
            return root;
        }

        /** The resource set the model is in: the application builds its editing domain over it. */
        public ResourceSet resourceSet() {
            return store.resourceSet();
        }

        /** Whether Tessera partitions the model in this cell. */
        public boolean partitioned() {
            return store.manager() != null;
        }

        /** The partition manager, or {@code null} in the one-resource cell. */
        public DefaultPartitionManager manager() {
            return store.manager();
        }

        /** The eviction manager, or {@code null} in a cell without eviction. */
        public DefaultEvictionManager eviction() {
            return store.eviction();
        }

        /** Records what {@code value} gives, by its text, or the exception it throws, by its class. */
        public void observe(String name, Supplier<?> value) {
            String text;
            try {
                text = String.valueOf(value.get());
            } catch (RuntimeException e) {
                text = "threw " + e.getClass().getSimpleName();
            }
            record(name, text);
        }

        /** Runs {@code action}, and records whether it returned or which exception it threw. */
        public void step(String name, Runnable action) {
            String text;
            try {
                action.run();
                text = "done";
            } catch (RuntimeException e) {
                text = "threw " + e.getClass().getSimpleName();
            }
            record(name, text);
        }

        /** Saves the model, as the application saves it: Tessera's save, or the one resource's. */
        public void save() {
            store.save();
        }

        /** Opens the model again from what is stored, as a new session would, and returns its root. */
        public EObject reopen() {
            root = store.reopen();
            return root;
        }

        private void record(String name, String text) {
            int count = seen.merge(name, 1, Integer::sum);
            observations.add(Map.entry(count == 1 ? name : name + " #" + count, text));
        }

        private List<Map.Entry<String, String>> observations() {
            return Collections.unmodifiableList(observations);
        }
    }

    private interface Store {
        void create(EObject root);

        EObject open();

        EObject reopen();

        void save();

        ResourceSet resourceSet();

        DefaultPartitionManager manager();

        DefaultEvictionManager eviction();

        EObject readBack();
    }

    private static final class OneResourceStore implements Store {
        private final URI file;
        private Map<String, EPackage> packages;
        private ResourceSet resourceSet;

        OneResourceStore(URI base) {
            this.file = base.appendSegment("model.xmi");
        }

        @Override
        public void create(EObject root) {
            packages = ModelDump.packagesOf(root);
            Resource resource = plain().createResource(file);
            resource.getContents().add(root);
            saveResource(resource);
        }

        @Override
        public EObject open() {
            resourceSet = plain();
            return resourceSet.getResource(file, true).getContents().get(0);
        }

        @Override
        public EObject reopen() {
            return open();
        }

        @Override
        public void save() {
            saveResource(resourceSet.getResource(file, false));
        }

        @Override
        public ResourceSet resourceSet() {
            return resourceSet;
        }

        @Override
        public DefaultPartitionManager manager() {
            return null;
        }

        @Override
        public DefaultEvictionManager eviction() {
            return null;
        }

        @Override
        public EObject readBack() {
            return plain().getResource(file, true).getContents().get(0);
        }

        private ResourceSet plain() {
            ResourceSet set = new ResourceSetImpl();
            set.getResourceFactoryRegistry().getExtensionToFactoryMap().put("xmi", new XMIResourceFactoryImpl());
            set.getPackageRegistry().putAll(packages);
            return set;
        }

        private static void saveResource(Resource resource) {
            try {
                resource.save(Map.of());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private static final class TesseraStore implements Store {
        private final URI base;
        private final Function<URI, DefaultPartitionManager> factory;
        private final int budget;
        private String rootId;
        private DefaultPartitionManager manager;
        private DefaultEvictionManager eviction;

        TesseraStore(URI base, Function<URI, DefaultPartitionManager> factory, int budget) {
            this.base = base;
            this.factory = factory;
            this.budget = budget;
        }

        @Override
        public void create(EObject root) {
            DefaultPartitionManager builder = factory.apply(base);
            Resource monolith = builder.resourceSet().createResource(base.appendSegment("model.xmi"));
            // through the access strategy: a transactional resource set takes contents only in a write transaction
            builder.accessStrategy().write(() -> monolith.getContents().add(root));
            rootId = builder.partition(monolith).id();
            builder.save();
        }

        @Override
        public EObject open() {
            manager = factory.apply(base);
            eviction = null;
            if (budget > 0) {
                eviction = new DefaultEvictionManager();
                eviction.setResidentBudget(budget);
                manager.installEviction(eviction);
            }
            return manager.attachModel(rootId).root();
        }

        @Override
        public EObject reopen() {
            return open();
        }

        @Override
        public void save() {
            manager.save();
        }

        @Override
        public ResourceSet resourceSet() {
            return manager.resourceSet();
        }

        @Override
        public DefaultPartitionManager manager() {
            return manager;
        }

        @Override
        public DefaultEvictionManager eviction() {
            return eviction;
        }

        @Override
        public EObject readBack() {
            return factory.apply(base).attachModel(rootId).root(); // no eviction: the dump reads all of it
        }
    }

    /** What one cell saw, and the model it stored. */
    public record CellResult(String cell, List<Map.Entry<String, String>> observations, List<String> stored) {
    }

    /** One way a cell differs from the one-resource cell. */
    public record Difference(String cell, String what, String expected, String actual) {
        @Override
        public String toString() {
            return cell + ": " + what + ": expected " + expected + ", was " + actual;
        }
    }

    /** The cells' results, and where each differs from the one-resource cell. */
    public static final class Report {

        private final List<CellResult> results;
        private final List<Difference> differences = new ArrayList<>();

        private Report(List<CellResult> results) {
            this.results = List.copyOf(results);
            CellResult reference = results.get(0);
            for (CellResult result : results.subList(1, results.size())) {
                compare(reference, result);
            }
        }

        private void compare(CellResult reference, CellResult result) {
            java.util.Map<String, String> expected = new java.util.LinkedHashMap<>();
            reference.observations().forEach(e -> expected.put(e.getKey(), e.getValue()));
            java.util.Map<String, String> actual = new java.util.LinkedHashMap<>();
            result.observations().forEach(e -> actual.put(e.getKey(), e.getValue()));
            for (String step : expected.keySet()) {
                String was = actual.getOrDefault(step, "(not reached)");
                if (!expected.get(step).equals(was)) {
                    differences.add(new Difference(result.cell(), step, expected.get(step), was));
                }
            }
            for (String step : actual.keySet()) {
                if (!expected.containsKey(step)) {
                    differences.add(new Difference(result.cell(), step, "(not reached)", actual.get(step)));
                }
            }
            List<String> missing = new ArrayList<>(reference.stored());
            missing.removeAll(result.stored());
            List<String> extra = new ArrayList<>(result.stored());
            extra.removeAll(reference.stored());
            for (String line : missing) {
                differences.add(new Difference(result.cell(), "stored model", line, "(absent or different)"));
            }
            for (String line : extra) {
                differences.add(new Difference(result.cell(), "stored model", "(absent or different)", line));
            }
        }

        /** Each cell's result, the one-resource cell first. */
        public List<CellResult> results() {
            return results;
        }

        /** Every difference from the one-resource cell. */
        public List<Difference> differences() {
            return List.copyOf(differences);
        }

        /** The differences in one cell. */
        public List<Difference> differences(String cell) {
            return differences.stream().filter(d -> d.cell().equals(cell)).toList();
        }

        /** Whether any cell differs. */
        public boolean hasDifferences() {
            return !differences.isEmpty();
        }

        /** Throws an {@link AssertionError} listing the differences, if there are any. */
        public void assertNoDifferences() {
            if (hasDifferences()) {
                throw new AssertionError("the cells differ from the one-resource cell:\n" + toMarkdown());
            }
        }

        /** The report as Markdown: each cell's steps beside the one-resource cell's, then the differences. */
        public String toMarkdown() {
            StringBuilder out = new StringBuilder("| Step |");
            results.forEach(r -> out.append(' ').append(r.cell()).append(" |"));
            out.append("\n|---|").append("---|".repeat(results.size())).append('\n');
            for (Map.Entry<String, String> step : results.get(0).observations()) {
                out.append("| ").append(step.getKey()).append(" |");
                for (CellResult result : results) {
                    String value = result.observations().stream().filter(e -> e.getKey().equals(step.getKey()))
                            .map(Map.Entry::getValue).findFirst().orElse("(not reached)");
                    boolean differs = !value.equals(step.getValue());
                    out.append(' ').append(differs ? "**" + value + "**" : value).append(" |");
                }
                out.append('\n');
            }
            out.append('\n');
            if (differences.isEmpty()) {
                out.append("No cell differs from the one-resource cell.\n");
            } else {
                differences.forEach(d -> out.append("- ").append(d).append('\n'));
            }
            return out.toString();
        }
    }
}
