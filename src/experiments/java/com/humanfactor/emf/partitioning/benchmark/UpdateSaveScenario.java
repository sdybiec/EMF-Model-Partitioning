// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.XMLResource;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * Small update and save, H2's workload (docs/research/experiment-plan.md, workstream 3): change k branches, and
 * save. H2 predicts that a split model's save cost tracks the changed partitions, while the monolith rewrites
 * everything.
 *
 * <p><b>Change kinds</b> ({@code change_kind}), each made in each of k branches:
 * <ul>
 *   <li>{@code A}: edit an attribute, the title of the branch's first book;</li>
 *   <li>{@code X}: a cross-partition reference with no opposite, {@code Loan.item}: the branch's first loan of one of
 *       its own books comes to lend the first book of the next branch instead. Only the loan's partition changes;</li>
 *   <li>{@code O}: an opposite-maintaining edit across partitions, {@code Book.author}: the branch's first book whose
 *       author is a shared writer gets the next branch's first writer instead. The book's partition, the new
 *       writer's and the shared writer's change: the root under {@code ROOT}, the writer region under
 *       {@code SHARDED};</li>
 *   <li>{@code S}: add an object, a new loan of the branch's first book to its first borrower, both in the branch, so
 *       only that branch's partition changes.</li>
 * </ul>
 * The k changed branches ({@code changes}) are spread evenly over the model, from branch {@value #BRANCH}; a change's
 * "next branch" is the one after it, which may be another changed branch.
 *
 * <p><b>Sessions</b> ({@code session}):
 * <ul>
 *   <li>{@code cold_open}: each iteration opens a fresh copy of the model cold, so only the partitions the changes
 *       touch are loaded and, in Tessera, registered. Opening and navigating are untimed;</li>
 *   <li>{@code build_session}: the session that built the model and wrote it, so every partition is loaded and, in
 *       Tessera, registered, which is what exposes a save's scan of the registered partitions. It is built once a
 *       fork, untimed, and every iteration changes and saves it again: {@code A}, {@code X} and {@code O} change
 *       back and forth, so each iteration changes as much as the first, and {@code S} adds another loan. With plain
 *       access only: it measures Tessera's bookkeeping, not the access mode.</li>
 * </ul>
 *
 * <p>Timed: {@code update_save_time} (the k changes and the save) and {@code save_time} (the save alone). Under EMF
 * Transaction each change is a command of its own. {@code files_written} and {@code bytes_written} count every file
 * the save writes ({@link IoCounter}), Tessera's sidecars included; {@code sidecar_files_written} and
 * {@code sidecar_bytes_written} are the sidecars' share, and {@code files_deleted} the files the save removed.
 *
 * <p><b>Write amplification</b> is {@code bytes_written} over {@code logical_bytes_changed}: the UTF-8 size of every
 * changed object's own XMI element after the changes, its start tag with every attribute and cross-reference set
 * (references as bare IDs, as the monolith writes them) and no children ({@link #logicalBytes}): the book for
 * {@code A}, the loan for {@code X} and {@code S}, the book and both writers for {@code O}. It is computed from the
 * objects, so it is the same in every mode.
 */
public final class UpdateSaveScenario implements Scenario {

    static final String NAME = "update-save";
    static final int BRANCH = 2;
    static final List<String> CHANGE_KINDS = List.of("A", "X", "O", "S");

    /** The configuration parameter holding k, the branches changed before a save, written to the {@code changes} column. */
    public static final String CHANGES = Configuration.CHANGES_PARAM;
    /** The configuration parameter holding the session type, written to the {@code session} column. */
    public static final String SESSION = Configuration.SESSION_PARAM;
    public static final String COLD_OPEN = "cold_open";
    public static final String BUILD_SESSION = "build_session";

    /**
     * Per profile: target sizes, warmup and measured iterations; the change kinds at k = 1 (cold open); the k above 1
     * (cold open, change {@code A}); and the k of the build session (change {@code A}).
     */
    private record Design(List<Long> sizes, int warmup, int iterations, List<String> kinds, List<Integer> moreChanges,
                          List<Integer> buildChanges) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(500L), 1, 2, CHANGE_KINDS, List.of(2), List.of(1, 2)),
            Profile.FULL, new Design(ScenarioSupport.FULL_SIZES, 5, 20, CHANGE_KINDS, List.of(4, 16, 64),
                    List.of(1, 16)));

    /** The primary outcome's change kinds and the one built first, at the warm fork floor; the rest is exploratory. */
    private static final List<String> FIRST_KINDS = List.of("A", "S");

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        List<Configuration> configs = new ArrayList<>();
        if (design == null) {
            return configs; // no cells in this profile (the pilot)
        }
        List<Configuration> cold = new ArrayList<>();
        List<Configuration> build = new ArrayList<>();
        for (long size : design.sizes()) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                ExtendedLibraryGenerator.Config model = ScenarioSupport.model(hub, size);
                for (String kind : design.kinds()) {
                    cold.addAll(cells(model, kind, 1, COLD_OPEN, design, profile,
                            FIRST_KINDS.contains(kind) ? ScenarioSupport.WARM_FORKS : ScenarioSupport.EXPLORATORY_FORKS));
                }
                for (int k : design.moreChanges()) {
                    if (k <= model.branches()) {
                        cold.addAll(cells(model, "A", k, COLD_OPEN, design, profile, ScenarioSupport.EXPLORATORY_FORKS));
                    }
                }
                for (int k : design.buildChanges()) {
                    if (k <= model.branches()) {
                        build.addAll(cells(model, "A", k, BUILD_SESSION, design, profile,
                                ScenarioSupport.EXPLORATORY_FORKS));
                    }
                }
            }
        }
        // The primary cells, and the change kinds at k = 1, in both access modes; the rest with plain access.
        configs.addAll(ScenarioSupport.inAccessModes(cold, profile, config -> config.intParam(CHANGES) == 1));
        configs.addAll(ScenarioSupport.inAccessModes(build, profile, config -> false));
        return configs;
    }

    private static List<Configuration> cells(ExtendedLibraryGenerator.Config model, String kind, int k, String session,
                                             Design design, Profile profile, int forks) {
        Map<String, String> params = Map.of(CHANGES, Integer.toString(k), SESSION, session);
        List<Configuration> cells = new ArrayList<>();
        cells.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, Configuration.MONOLITH, ScenarioSupport.NONE,
                model, null, null, params).withChangeKind(kind).withIterations(design.warmup(), design.iterations()),
                profile, forks));
        for (String mode : ScenarioSupport.SPLIT_MODES) {
            cells.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH, model,
                    null, null, params).withChangeKind(kind).withIterations(design.warmup(), design.iterations()),
                    profile, forks));
        }
        return cells;
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory); // a build session builds its own, in its fork
    }

    // --- the session ---------------------------------------------------------------------------------

    /** What an iteration changes and saves: the opened or built model, and how this mode saves and edits it. */
    private interface Target {
        LibraryMetamodel mm();

        ScenarioSupport.BranchLayout layout();

        EObject branch(int b);

        <T> T read(java.util.function.Supplier<T> read);

        void edit(Runnable edit);

        void save();

        /** The I/O counter of this session, counting afresh from now. */
        IoCounter io();

        /** Record the model's realised locality, where this session knows it. */
        void recordModel(Recorder recorder);

        /** Whether the session lives on across iterations, so its changes go back and forth. */
        boolean kept();
    }

    /** The build session of this fork, built at its first iteration and kept for the rest. */
    private static ScenarioSupport.Session built;
    private static String builtFor;
    private static IoCounter builtIo;

    private static Target target(Configuration config, Path directory) throws IOException {
        if (config.param(SESSION).equals(BUILD_SESSION)) {
            String key = config.encode();
            if (!key.equals(builtFor)) {
                // Beside the iterations' copies, in the fork's own scratch directory, which outlives them.
                Path home = Files.createDirectories(directory.toAbsolutePath().getParent().resolve("build-session"));
                built = ScenarioSupport.buildSession(config, home);
                builtFor = key;
                builtIo = IoCounter.install(built.resourceSet());
                ITEMS.clear();
                AUTHORS.clear();
            }
            ScenarioSupport.Session session = built;
            IoCounter io = builtIo;
            return new Target() {
                public LibraryMetamodel mm() {
                    return session.mm();
                }

                public ScenarioSupport.BranchLayout layout() {
                    return session.layout();
                }

                public EObject branch(int b) {
                    return session.branch(b);
                }

                public <T> T read(java.util.function.Supplier<T> read) {
                    return read.get();
                }

                public void edit(Runnable edit) {
                    edit.run();
                }

                public void save() {
                    session.save().run();
                }

                public IoCounter io() {
                    io.reset();
                    return io;
                }

                public void recordModel(Recorder recorder) {
                    // built in this fork; its locality is the prepared model's, which the cold-open cells record
                }

                public boolean kept() {
                    return true;
                }
            };
        }
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory);
        EObject root = cold.open();
        return new Target() {
            public LibraryMetamodel mm() {
                return cold.mm();
            }

            public ScenarioSupport.BranchLayout layout() {
                return cold.layout();
            }

            public EObject branch(int b) {
                return cold.branch(root, b);
            }

            public <T> T read(java.util.function.Supplier<T> read) {
                return cold.read(read);
            }

            public void edit(Runnable edit) {
                cold.edit(edit);
            }

            public void save() {
                cold.save();
            }

            public IoCounter io() {
                return IoCounter.install(cold.resourceSet());
            }

            public void recordModel(Recorder recorder) {
                cold.recordModel(recorder);
            }

            public boolean kept() {
                return false;
            }
        };
    }

    // --- the changes ---------------------------------------------------------------------------------

    /** One change, found by untimed navigation: the edit to make, and the objects whose elements it changes. */
    private record Change(Runnable edit, List<EObject> changed) {
    }

    /** The k branches changed: evenly spaced over the model's branches, from {@value #BRANCH}. */
    static int[] changedBranches(int branches, int k) {
        if (k > branches) {
            throw new IllegalArgumentException(k + " changes need as many branches; the model has " + branches);
        }
        int stride = Math.max(1, branches / k);
        int[] changed = new int[k];
        for (int i = 0; i < k; i++) {
            changed[i] = (BRANCH + i * stride) % branches;
        }
        return changed;
    }

    private static Change change(LibraryMetamodel mm, Target target, String kind, int b) {
        // What a kept session changed before, so it finds the same objects again and changes them back.
        Map<EObject, EObject> items = target.kept() ? ITEMS : new java.util.IdentityHashMap<>();
        Map<EObject, EObject> authors = target.kept() ? AUTHORS : new java.util.IdentityHashMap<>();
        int branches = target.layout().branches();
        EObject branch = target.branch(b);
        switch (kind) {
            case "A" -> {
                EObject book = mm.many(branch, mm.books).get(0);
                return new Change(() -> {
                    String title = String.valueOf(book.eGet(mm.bookTitle));
                    mm.set(book, mm.bookTitle, title.endsWith(REVISED)
                            ? title.substring(0, title.length() - REVISED.length()) : title + REVISED);
                }, List.of(book));
            }
            case "X" -> {
                // An item read without resolving: a proxy is in another partition, and resolving it would load that.
                EObject loan = mm.many(branch, mm.loans).stream()
                        .filter(l -> items.containsKey(l) || inside((EObject) l.eGet(mm.loanItem, false), branch))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("branch " + b + " lends none of its own books"));
                EObject own = items.computeIfAbsent(loan, l -> (EObject) l.eGet(mm.loanItem));
                EObject other = mm.many(target.branch((b + 1) % branches), mm.books).get(0);
                return new Change(() -> mm.set(loan, mm.loanItem, loan.eGet(mm.loanItem) == other ? own : other),
                        List.of(loan));
            }
            case "O" -> {
                // A book's author is one of its branch's writers or a shared one (the generator's cross-partition
                // authors are shared writers); read without resolving, as for X.
                EObject book = mm.many(branch, mm.books).stream()
                        .filter(k -> authors.containsKey(k) || !inside((EObject) k.eGet(mm.bookAuthor, false), branch))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("branch " + b + " has no book by a shared writer"));
                EObject shared = authors.computeIfAbsent(book, k -> (EObject) k.eGet(mm.bookAuthor));
                EObject other = mm.many(target.branch((b + 1) % branches), mm.writers).get(0);
                return new Change(() -> mm.set(book, mm.bookAuthor, book.eGet(mm.bookAuthor) == other ? shared : other),
                        List.of(book, shared, other));
            }
            case "S" -> {
                EObject book = mm.many(branch, mm.books).get(0);
                EObject borrower = mm.many(branch, mm.borrowers).get(0);
                EObject loan = mm.create(mm.loan);
                return new Change(() -> {
                    mm.set(loan, mm.loanCheckoutDate, 1_800_000_000_000L);
                    mm.set(loan, mm.loanDueDate, 1_800_000_000_000L + 21L * 24 * 3600 * 1000);
                    mm.set(loan, mm.loanReturned, Boolean.FALSE);
                    mm.set(loan, mm.loanItem, book);
                    mm.set(loan, mm.loanBorrower, borrower);
                    mm.add(branch, mm.loans, loan);
                }, List.of(loan));
            }
            default -> throw new IllegalArgumentException("unknown change kind " + kind);
        }
    }

    private static final String REVISED = " (revised)";

    /** Whether {@code object}, read without resolving, is in {@code branch}: loaded, and contained there. */
    private static boolean inside(EObject object, EObject branch) {
        return object != null && !object.eIsProxy() && object.eContainer() == branch;
    }

    /**
     * In a build session, the original item of each loan {@code X} changes and the shared author of each book {@code O}
     * changes, so a later iteration finds the same objects and changes them back. Cleared with each new build session;
     * a cold-open session opens a fresh copy each iteration and keeps nothing here.
     */
    private static final Map<EObject, EObject> ITEMS = new java.util.IdentityHashMap<>();
    private static final Map<EObject, EObject> AUTHORS = new java.util.IdentityHashMap<>();

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        Target target = target(config, directory);
        LibraryMetamodel mm = target.mm();
        String kind = config.changeKind();
        int[] branches = changedBranches(target.layout().branches(), config.intParam(CHANGES));
        List<Change> changes = target.read(() -> {
            List<Change> found = new ArrayList<>();
            for (int b : branches) {
                found.add(change(mm, target, kind, b));
            }
            return found;
        });
        IoCounter io = target.io();

        long start = System.nanoTime();
        for (Change change : changes) {
            target.edit(change.edit()); // under EMF Transaction, each change one command, as an application's edit
        }
        long changed = System.nanoTime();
        target.save();
        long end = System.nanoTime();

        recorder.record("update_save_time", end - start, "ns");
        recorder.record("save_time", end - changed, "ns");
        recorder.record("files_written", io.filesWritten(), "count");
        recorder.record("bytes_written", io.bytesWritten(), "bytes");
        recorder.record("sidecar_files_written", io.sidecarFilesWritten(), "count");
        recorder.record("sidecar_bytes_written", io.sidecarBytesWritten(), "bytes");
        recorder.record("files_deleted", io.filesDeleted(), "count");
        long logical = 0;
        for (Change change : changes) {
            for (EObject object : change.changed()) {
                logical += logicalBytes(object);
            }
        }
        recorder.record("logical_bytes_changed", logical, "bytes");
        recorder.record("write_amplification", (double) io.bytesWritten() / logical, "ratio");
        target.recordModel(recorder);
    }

    /**
     * The UTF-8 size of {@code object}'s own XMI element: {@code <feature xmi:id="..." a="..." r="..."/>},
     * with every attribute and non-containment reference that is set, references written as the
     * targets' IDs, and no children. Mode-independent: it reads the object, not a file.
     */
    static long logicalBytes(EObject object) {
        StringBuilder element = new StringBuilder("<").append(object.eContainmentFeature().getName())
                .append(" xmi:id=\"").append(escape(idOf(object))).append('"');
        for (EAttribute attribute : object.eClass().getEAllAttributes()) {
            if (!attribute.isTransient() && !attribute.isDerived() && object.eIsSet(attribute) && !attribute.isMany()) {
                element.append(' ').append(attribute.getName()).append("=\"").append(escape(
                        EcoreUtil.convertToString(attribute.getEAttributeType(), object.eGet(attribute)))).append('"');
            }
        }
        for (EReference reference : object.eClass().getEAllReferences()) {
            if (reference.isContainment() || reference.isContainer() || reference.isTransient()
                    || reference.isDerived() || !object.eIsSet(reference)) {
                continue;
            }
            List<String> ids = new ArrayList<>();
            Object value = object.eGet(reference, false);
            for (Object target : reference.isMany() ? (List<?>) value : List.of(value)) {
                ids.add(idOf((EObject) target));
            }
            element.append(' ').append(reference.getName()).append("=\"").append(escape(String.join(" ", ids)))
                    .append('"');
        }
        return element.append("/>").toString().getBytes(StandardCharsets.UTF_8).length;
    }

    /** An object's {@code xmi:id}, or a proxy's URI fragment, without resolving it. */
    private static String idOf(EObject object) {
        if (object.eIsProxy()) {
            return ((InternalEObject) object).eProxyURI().fragment();
        }
        return object.eResource() instanceof XMLResource xml ? xml.getID(object) : null;
    }

    private static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
