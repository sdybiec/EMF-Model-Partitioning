// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiPredicate;
import java.util.stream.Stream;

import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.PartitionInvariants;
import com.humanfactor.emf.partitioning.core.PartitionReadException;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;

/**
 * One equivalence sequence in progress (docs/research/experiment-plan.md, workstream 5): the same
 * generated model as a monolith and as Tessera, the operations applied so far, and the comparison of the
 * two. It is the state the jqwik property ({@code TesseraEquivalenceProperties}) transforms one operation
 * at a time, and the replayer of recorded regression sequences.
 *
 * <p>Each operation names objects by persistent ID; its containment paths and the references a removal
 * clears are read off the monolith, the reference arm, and both arms then look each object up afresh and
 * apply the same EMF calls ({@link Op#apply}). After every save, reopen, eviction, split and merge, and
 * at the end (save, reopen cold, compare), the arms' canonical dumps must be equal ({@link Dump}); after
 * a reopen and at the end every reference must also resolve, and Tessera must pass the
 * {@link Invariants}. Any difference, or an exception from Tessera, is an {@link AssertionError}, which
 * the property shrinks.
 */
public final class EquivalenceRun implements AutoCloseable {

    /**
     * What a sequence runs on.
     *
     * @param seed     the data seed (the generated model)
     * @param objects  the model size
     * @param hub      the hub policy
     * @param budget   Tessera's resident-partition budget, the root counting 1
     * @param storage  where Tessera's partitions and sidecars are kept
     * @param access   Tessera's access strategy
     * @param eviction Tessera's eviction manager
     * @param bookkeeping how Tessera keeps its partition-level bookkeeping
     * @param sidecars the format a store's sidecars are written in, when it is new
     */
    public record Cell(long seed, long objects, HubPolicy hub, int budget, Storage storage, Access access,
                       Eviction eviction, Bookkeeping bookkeeping, Sidecars sidecars) {

        /** A cell with {@code .properties} sidecars. */
        public Cell(long seed, long objects, HubPolicy hub, int budget, Storage storage, Access access,
                    Eviction eviction, Bookkeeping bookkeeping) {
            this(seed, objects, hub, budget, storage, access, eviction, bookkeeping, Sidecars.PROPERTIES_SIDECARS);
        }

        /** This cell with its sidecars in {@code format}. */
        public Cell withSidecars(Sidecars format) {
            return new Cell(seed, objects, hub, budget, storage, access, eviction, bookkeeping, format);
        }

        /** A cell with the map bookkeeping. */
        public Cell(long seed, long objects, HubPolicy hub, int budget, Storage storage, Access access,
                    Eviction eviction) {
            this(seed, objects, hub, budget, storage, access, eviction, Bookkeeping.MAP_BOOKKEEPING);
        }

        /** A cell on local files, plain access and the default eviction manager. */
        public Cell(long seed, long objects, HubPolicy hub, int budget) {
            this(seed, objects, hub, budget, Storage.FILE);
        }

        /** A cell with plain access and the default eviction manager. */
        public Cell(long seed, long objects, HubPolicy hub, int budget, Storage storage) {
            this(seed, objects, hub, budget, storage, Access.PLAIN, Eviction.DEFAULT);
        }

        /**
         * The model: the generator's default branches (89 objects each), as many as bring it closest to
         * {@code objects}. Below {@link #TINY}, where that would be one branch, a <em>tiny</em> model instead, for
         * the exhaustive sequences ({@link ExhaustiveSequences}): {@link #TINY_BRANCHES} small branches, more than
         * the smallest budget keeps resident, sharing out the objects the 20 shared writers and the root leave.
         */
        ExtendedLibraryGenerator.Config model() {
            ExtendedLibraryGenerator.Config defaults = ExtendedLibraryGenerator.Config.defaults(seed, 1).withHubPolicy(hub, 16);
            if (objects < TINY) {
                int perBranch = (int) Math.max(4, (objects - 21) / TINY_BRANCHES);
                return defaults.withBranches(TINY_BRANCHES).withObjectsPerBranch(perBranch);
            }
            return defaults.withObjects(objects);
        }

        /** Below this many objects a cell's model is tiny: one default branch and the shared writers are 110. */
        static final long TINY = 110;
        static final int TINY_BRANCHES = 5;

        /**
         * As {@code seed 6, 500 objects, SHARDED, B = 4}, followed by the storage, access strategy, eviction manager,
         * bookkeeping and sidecar format when they are not the defaults:
         * {@code , S3, EMF_TRANSACTION, FAIR, EMF_BOOKKEEPING, XMI_SIDECARS}.
         */
        @Override
        public String toString() {
            return "seed " + seed + ", " + objects + " objects, " + hub + ", B = " + budget
                    + (storage == Storage.FILE ? "" : ", " + storage)
                    + (access == Access.PLAIN ? "" : ", " + access)
                    + (eviction == Eviction.DEFAULT ? "" : ", " + eviction)
                    + (bookkeeping == Bookkeeping.MAP_BOOKKEEPING ? "" : ", " + bookkeeping)
                    + (sidecars == Sidecars.PROPERTIES_SIDECARS ? "" : ", " + sidecars);
        }

        /** Parse what {@link #toString} wrote; the optional parts in any order. */
        public static Cell parse(String text) {
            String[] parts = text.replace(",", "").split(" ");
            Storage storage = Storage.FILE;
            Access access = Access.PLAIN;
            Eviction eviction = Eviction.DEFAULT;
            Bookkeeping bookkeeping = Bookkeeping.MAP_BOOKKEEPING;
            Sidecars sidecars = Sidecars.PROPERTIES_SIDECARS;
            for (int i = 8; i < parts.length; i++) {
                String part = parts[i];
                if (isConstant(Storage.class, part)) {
                    storage = Storage.valueOf(part);
                } else if (isConstant(Access.class, part)) {
                    access = Access.valueOf(part);
                } else if (isConstant(Bookkeeping.class, part)) {
                    bookkeeping = Bookkeeping.valueOf(part);
                } else if (isConstant(Sidecars.class, part)) {
                    sidecars = Sidecars.valueOf(part);
                } else {
                    eviction = Eviction.valueOf(part);
                }
            }
            return new Cell(Long.parseLong(parts[1]), Long.parseLong(parts[2]), HubPolicy.valueOf(parts[4]),
                    Integer.parseInt(parts[7]), storage, access, eviction, bookkeeping, sidecars);
        }

        private static <E extends Enum<E>> boolean isConstant(Class<E> type, String name) {
            for (E constant : type.getEnumConstants()) {
                if (constant.name().equals(name)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Where Tessera keeps its partitions and sidecars. */
    public enum Storage {
        /** Local files, written by EMF's own resource saving. */
        FILE,
        /** An object store: {@code S3PartitionStore} over an in-memory S3, with ETag compare-and-set writes. */
        S3
    }

    /**
     * Tessera's access strategy (spec §11). Under EMF Transaction the arm edits inside write transactions and
     * reads its dumps inside read transactions, as an application on a transactional editing domain does.
     */
    public enum Access {
        /** {@code PlainModelAccessStrategy}. */
        PLAIN,
        /**
         * {@code EmfTransactionModelAccessStrategy}, compiled only with {@code -Pemf-transaction}: available when
         * that profile is on ({@link #available()}).
         */
        EMF_TRANSACTION;

        static final String TRANSACTION_STRATEGY =
                "com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy";

        /** Whether this strategy is on the class path. */
        public boolean available() {
            if (this == PLAIN) {
                return true;
            }
            try {
                Class.forName(TRANSACTION_STRATEGY, false, EquivalenceRun.class.getClassLoader());
                return true;
            } catch (ClassNotFoundException e) {
                return false;
            }
        }
    }

    /**
     * Tessera's eviction manager. With one model, grouping by model would make the fair and weighted managers
     * the default one, so they group partitions three ways by a hash of their ID: each group's floor or quota
     * then protects partitions the default manager would evict.
     */
    public enum Eviction {
        /** {@code DefaultEvictionManager}: LRU, sparing what a load or walk is using. */
        DEFAULT,
        /** {@code FairEvictionManager}: each group keeps its most recently used partition. */
        FAIR,
        /** {@code WeightedEvictionManager}: each group keeps a share of the budget weighted 1, 2 and 3. */
        WEIGHTED
    }

    /**
     * How Tessera keeps its partition-level bookkeeping: the registry, the containing-partition hints and the
     * queued deletes (ADR 0015). Tessera chooses it once, as a manager is made, by the internal switch
     * {@code tessera.bookkeeping}; {@link #construct} sets the switch around making one.
     */
    public enum Bookkeeping {
        /** {@code MapBookkeeping}: Java maps, as Tessera kept it before ADR 0016. */
        MAP_BOOKKEEPING("map"),
        /** {@code EmfBookkeeping}: an EMF model, Tessera's default since ADR 0016. */
        EMF_BOOKKEEPING("emf");

        static final String SWITCH = "tessera.bookkeeping";
        static final Object LOCK = new Object(); // the sidecar format's switch is set under it too

        private final String value;

        Bookkeeping(String value) {
            this.value = value;
        }

        /** The switch's value for this bookkeeping: {@code map} or {@code emf}. */
        public String value() {
            return value;
        }

        /**
         * A manager {@code make} makes, keeping this bookkeeping. The switch is a system property, so it is set and
         * put back under a lock; a manager another thread makes meanwhile, outside this method, would see it too.
         */
        public <M> M construct(java.util.function.Supplier<M> make) {
            synchronized (LOCK) {
                String before = System.setProperty(SWITCH, value);
                try {
                    return make.get();
                } finally {
                    if (before == null) {
                        System.clearProperty(SWITCH);
                    } else {
                        System.setProperty(SWITCH, before);
                    }
                }
            }
        }
    }

    /**
     * The format Tessera writes a new store's sidecars in (ADR 0017, step 2): {@code .properties}, as before 2.0 and
     * the cells' baseline, or the stored sidecar model as XMI, 2.0's default. Tessera chooses it as a manager is
     * made, by the internal switch {@code tessera.sidecars}; {@link #construct} sets the switch around making one. A
     * store keeps the format it was first written in (its marker), so every manager of a cell writes the cell's.
     */
    public enum Sidecars {
        PROPERTIES_SIDECARS("properties"),
        XMI_SIDECARS("xmi");

        static final String SWITCH = "tessera.sidecars";

        private final String value;

        Sidecars(String value) {
            this.value = value;
        }

        /** The switch's value for this format: {@code properties} or {@code xmi}. */
        public String value() {
            return value;
        }

        /** The format the switch's value {@code value} names. */
        public static Sidecars of(String value) {
            for (Sidecars format : values()) {
                if (format.value.equals(value)) {
                    return format;
                }
            }
            throw new IllegalArgumentException("not a sidecar format: " + value + " (properties or xmi)");
        }

        /** A manager {@code make} makes, writing a new store's sidecars in this format; as {@link Bookkeeping#construct}. */
        public <M> M construct(java.util.function.Supplier<M> make) {
            synchronized (Bookkeeping.LOCK) {
                String before = System.setProperty(SWITCH, value);
                try {
                    return make.get();
                } finally {
                    if (before == null) {
                        System.clearProperty(SWITCH);
                    } else {
                        System.setProperty(SWITCH, before);
                    }
                }
            }
        }
    }

    /**
     * Totals over every sequence run in this JVM: what the long run reports. The property restores them
     * after shrinking a failing sequence, so the replays shrinking runs are not counted.
     */
    public static final class Totals {
        public static final AtomicLong SEQUENCES = new AtomicLong();
        public static final AtomicLong OPERATIONS = new AtomicLong();
        public static final AtomicLong APPLIED = new AtomicLong();
        public static final AtomicLong CHECKPOINTS = new AtomicLong();
        public static final AtomicLong MISMATCHES = new AtomicLong();
        public static final AtomicLong UNLOADS = new AtomicLong();
        public static final AtomicLong SPLITS = new AtomicLong();
        public static final AtomicLong MERGES = new AtomicLong();
        public static final AtomicLong REFRESHES = new AtomicLong();
        public static final AtomicLong MOVES_WITHIN = new AtomicLong();
        public static final AtomicLong MOVES_ACROSS = new AtomicLong();
        /** Injected storage failures that fired ({@code FAULT}): above 0 shows failures were exercised. */
        public static final AtomicLong FAULTS = new AtomicLong();
        /** Injected read failures that fired ({@code FAULT_READ}), each followed by a retry. */
        public static final AtomicLong READ_FAULTS = new AtomicLong();
        /** Commits another session made ({@code OTHER}). */
        public static final AtomicLong OTHER_COMMITS = new AtomicLong();
        /** Saves of this session that another session's commit made conflict, each the end of its sequence. */
        public static final AtomicLong CONFLICTS = new AtomicLong();

        private Totals() {
        }

        /** Every total by name, in a fixed order. */
        public static Map<String, Long> snapshot() {
            Map<String, Long> all = new LinkedHashMap<>();
            all.put("sequences", SEQUENCES.get());
            all.put("operations", OPERATIONS.get());
            all.put("operations_applied", APPLIED.get());
            all.put("checkpoints", CHECKPOINTS.get());
            all.put("mismatches", MISMATCHES.get());
            all.put("unloads", UNLOADS.get());
            all.put("splits", SPLITS.get());
            all.put("merges", MERGES.get());
            all.put("refreshes", REFRESHES.get());
            all.put("moves_within_partition", MOVES_WITHIN.get());
            all.put("moves_across_partitions", MOVES_ACROSS.get());
            all.put("faults_injected", FAULTS.get());
            all.put("read_faults_injected", READ_FAULTS.get());
            all.put("other_session_commits", OTHER_COMMITS.get());
            all.put("conflicts", CONFLICTS.get());
            return all;
        }

        /** Set every total back to what {@link #snapshot} returned. */
        public static void restore(Map<String, Long> snapshot) {
            SEQUENCES.set(snapshot.get("sequences"));
            OPERATIONS.set(snapshot.get("operations"));
            APPLIED.set(snapshot.get("operations_applied"));
            CHECKPOINTS.set(snapshot.get("checkpoints"));
            MISMATCHES.set(snapshot.get("mismatches"));
            UNLOADS.set(snapshot.get("unloads"));
            SPLITS.set(snapshot.get("splits"));
            MERGES.set(snapshot.get("merges"));
            REFRESHES.set(snapshot.get("refreshes"));
            MOVES_WITHIN.set(snapshot.get("moves_within_partition"));
            MOVES_ACROSS.set(snapshot.get("moves_across_partitions"));
            FAULTS.set(snapshot.get("faults_injected"));
            READ_FAULTS.set(snapshot.getOrDefault("read_faults_injected", 0L));
            OTHER_COMMITS.set(snapshot.get("other_session_commits"));
            CONFLICTS.set(snapshot.get("conflicts"));
        }

        public static void reset() {
            for (AtomicLong total : List.of(SEQUENCES, OPERATIONS, APPLIED, CHECKPOINTS, MISMATCHES, UNLOADS, SPLITS,
                    MERGES, REFRESHES, MOVES_WITHIN, MOVES_ACROSS, FAULTS, READ_FAULTS, OTHER_COMMITS, CONFLICTS)) {
                total.set(0);
            }
        }
    }

    /** For the harness's own tests: when it returns true, Tessera skips that operation, a planted divergence. */
    static volatile BiPredicate<Arm, Op> faultForTesting;

    private final Cell cell;
    private final Path work;
    private final Arm.Monolith monolith;
    private final Arm.Tessera tessera;
    private final String idPrefix;
    private final List<Op> ops = new ArrayList<>();
    private int applied;
    private int checkpoints;
    /** Whether a conflict ended the sequence ({@link #applyOther}): what follows is not applied. */
    private boolean ended;
    /**
     * Why the store holds no consistent commit until the next save succeeds, or {@code null} if it does: another
     * session would read it. An injected failure interrupted a write, and Tessera's save is not atomic across
     * partitions. (A merge leaves the last commit whole: the merged partition's stored copy is deleted only by the
     * save that writes its content elsewhere, finding 39.)
     */
    private String storeInconsistent;
    /**
     * The partitions this session deleted since its last save that succeeded (a merge, for one): an unsaved change
     * to each, which a commit of it by another session conflicts with, as with a dirty one.
     */
    private final Set<String> deletedSinceSave = new HashSet<>();
    /**
     * With {@link #checkCrashes}: the monolith's model at each operation boundary since the last save this sequence
     * made, oldest first. What is stored must be one of them: Tessera writes the store only in a save, its own at
     * the end of an operation included, and a save writes the model as it is then.
     */
    private List<List<String>> committable;
    /** Whether another session has committed since this one last saved: the store then holds its edit too. */
    private boolean otherCommitted;
    /**
     * With {@link #checkCrashesInsideSaves}: the stored model as read cold after each of Tessera's writes and deletes
     * in the operation running, in order, each the point a crash could stop at; {@code null} when not checked.
     */
    private List<MidSave> midSave;
    /** Whether the store held a consistent commit as the operation running began, so its crash points are judged. */
    private boolean midSaveJudged;
    /** With {@link #checkCrashesInsideSaves}: whether a torn crash point fails the run, or is only counted. */
    private boolean tornFails;
    private long crashPoints;
    private long crashTorn;
    private long crashUnreadable;
    private String firstTorn;

    /** One crash point: the stored model as read cold, or why it could not be read. */
    private record MidSave(List<String> stored, String unreadable) {
    }
    /**
     * Whether an edit, an undo or a redo has been applied since this session's last save that succeeded: a
     * {@code REFRESH} would drop it from the partition it reloads, which the monolith cannot follow.
     */
    private boolean editedSinceSave;

    private EquivalenceRun(Cell cell, Path work) {
        this.cell = cell;
        this.work = work;
        LibraryMetamodel mm = LibraryMetamodel.dynamic();
        monolith = new Arm.Monolith(mm, work.resolve("monolith"), cell.model(),
                cell.access() == Access.EMF_TRANSACTION ? UndoDriver.load() : null);
        tessera = new Arm.Tessera(mm, work.resolve("tessera"), cell.model(), cell.budget(), cell.storage(),
                cell.access(), cell.eviction(), cell.bookkeeping(), cell.sidecars());
        idPrefix = "n" + Long.toUnsignedString(cell.seed(), 36) + "-";
    }

    /** Build both arms of {@code cell} in a new directory under {@code parent}. */
    public static EquivalenceRun start(Cell cell, Path parent) {
        try {
            Files.createDirectories(parent);
            return new EquivalenceRun(cell, Files.createTempDirectory(parent, "sequence-"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Cell cell() {
        return cell;
    }

    /**
     * Check, after every operation from now, what a crash at that moment would leave: the stored model, read cold
     * by another manager, must be the model as last saved, whole. It is the model at one of the operation
     * boundaries since this sequence's last save, as Tessera may have saved since to evict. Not checked while the
     * store holds no consistent commit (after an injected failure, until a save succeeds), nor while it holds
     * another session's commit this one has not saved over. Costs a cold read of the whole model per operation,
     * so it is for small models.
     */
    public void checkCrashes() {
        committable = new ArrayList<>();
        committable.add(Dump.of(monolith.root(), true));
    }

    /**
     * As {@link #checkCrashes}, and also at every point <em>inside</em> an operation where a crash could stop it: after
     * each of Tessera's storage writes and deletes, the stored model is read cold by another manager. Once the
     * operation ends, each must be a model a crash may leave: one of those {@link #checkCrashes} accepts before the
     * operation, or the model after it. One that is neither is a <em>torn</em> crash point, as a save of several
     * partitions that stops part way leaves; so is one that cannot be read. Judged only where the store held a
     * consistent commit as the operation began, and the operation did not fail. A cold read per write: for small
     * models.
     *
     * @param tornFails whether a torn crash point fails the run (a mismatch), or is only counted
     *     ({@link #crashPoints}, {@link #crashTorn}, {@link #crashUnreadable})
     */
    public void checkCrashesInsideSaves(boolean tornFails) {
        checkCrashes();
        this.tornFails = tornFails;
        midSave = new ArrayList<>();
        tessera.afterEachWrite(() -> {
            try {
                midSave.add(new MidSave(tessera.storedDumpAfterCrash(), null));
            } catch (RuntimeException e) {
                midSave.add(new MidSave(null, e.toString()));
            }
        });
    }

    /** With {@link #checkCrashesInsideSaves}: the crash points judged so far. */
    public long crashPoints() {
        return crashPoints;
    }

    /** Of {@link #crashPoints}, those that left a stored model that was never the model, but could be read. */
    public long crashTorn() {
        return crashTorn;
    }

    /** Of {@link #crashPoints}, those that left a stored model that could not be read. */
    public long crashUnreadable() {
        return crashUnreadable;
    }

    /** The first torn or unreadable crash point, described; {@code null} if none. */
    public String firstTorn() {
        return firstTorn;
    }

    /** The operations offered so far, applied or skipped. */
    public List<Op> ops() {
        return List.copyOf(ops);
    }

    public int applied() {
        return applied;
    }

    public int checkpoints() {
        return checkpoints;
    }

    Arm.Monolith monolith() {
        return monolith;
    }

    Arm.Tessera tessera() {
        return tessera;
    }

    /** Tessera's partition unloads so far: above 0 shows eviction was exercised. */
    public long unloads() {
        return tessera.unloads();
    }

    /** Whether {@link #generate} draws the editor's operations too ({@link Op#EDITOR}). */
    private boolean editor;

    /**
     * Draw the editor's operations too: a kept selection, and edits to it through EMF.Edit's command stack after
     * {@code current} (ADR 0019). Off by default, so that other runs draw what they drew before.
     */
    public EquivalenceRun withEditor() {
        editor = true;
        return this;
    }

    /** A random operation valid against the current model; a save if none can be drawn. */
    public Op generate(Random random) {
        Set<String> local = tessera.librariesInRootPartition();
        for (int attempt = 0; attempt < 50; attempt++) {
            Op op = Op.generate(monolith, random, local, idPrefix + ops.size() + "x" + attempt,
                    cell.access() == Access.EMF_TRANSACTION, otherSessions(), editor);
            if (op != null) {
                return op;
            }
        }
        return new Op(Op.Type.SAVE, List.of());
    }

    /** The storage reads Tessera's part of the last operation made, for {@link ExhaustiveSequences} to fail each. */
    private long lastOperationReads;
    /** Whether an armed read failure may fire in the operation being applied. */
    private boolean readsMayFail = true;

    long lastOperationReads() {
        return lastOperationReads;
    }

    /**
     * Whether Tessera holds a read failure to report: its next operation, opened and closed here, reports it. The
     * close's eviction pass may save, and meet a write fault armed and not reached yet: a failed save, which both
     * callers treat the step as already, with the held report suppressed in it.
     */
    private boolean heldReport() {
        try (var next = tessera.manager().operation()) {
            return false; // nothing held, unless closing it reports one
        } catch (PartitionReadException held) {
            return true;
        } catch (RuntimeException closing) {
            if (!writeFault(closing)) {
                throw closing;
            }
            Totals.FAULTS.incrementAndGet();
            for (Throwable suppressed : closing.getSuppressed()) {
                if (suppressed instanceof PartitionReadException) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * An injected read failure ({@code FAULT_READ}) interrupted Tessera's {@code op}: nothing was written, and the
     * operation stopped where the read failed, perhaps part way through a plan (a refresh's reload, a restore). What
     * must hold: Tessera's records agree with one another at once, and the application's retry succeeds. The
     * comparisons that follow then judge the retried operation as any other.
     */
    /** Whether {@code failure} says a command rolled back: an EMF Transaction {@code RollbackException} caused it. */
    private static boolean rolledBack(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t.getClass().getName().equals("org.eclipse.emf.transaction.RollbackException")) {
                return true;
            }
            for (Throwable suppressed : t.getSuppressed()) {
                if (rolledBack(suppressed)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Make {@code op} again after an injected read failure rolled it back, as the application would. Returns whether an
     * injected <em>write</em> fault interrupted the retry: one armed before and not yet reached when the read failed, so
     * it fires now, in the save the retry makes (the one that ends the operation to evict, say). That is a failed save,
     * which the caller treats as any other.
     */
    private boolean retryAfterReadFailure(Op op, Runnable attempt) {
        Totals.READ_FAULTS.incrementAndGet();
        checkInvariants(false, "right after an injected read failure interrupted " + describe(op));
        try {
            attempt.run(); // the fault has fired: this read succeeds
        } catch (RuntimeException again) {
            if (writeFault(again)) {
                return true;
            }
            // A failure the application saw first as a symptom (an unresolved proxy where it navigated, outside any
            // operation) Tessera reports at the next operation's close: once, then the retry must succeed.
            if (!(again instanceof PartitionReadException) && !(again.getCause() instanceof PartitionReadException)) {
                throw mismatch("Tessera threw retrying " + describe(op) + " after an injected read failure: " + again,
                        again);
            }
            try {
                attempt.run();
            } catch (RuntimeException third) {
                if (writeFault(third)) {
                    return true;
                }
                throw mismatch("Tessera threw retrying " + describe(op) + " again after an injected read failure: "
                        + third, third);
            }
        }
        return false;
    }

    /** Whether {@code thrown} is an injected write or delete failure, not a read one. */
    private static boolean writeFault(Throwable thrown) {
        return FaultInjector.causedBy(thrown) && !FaultInjector.causedByRead(thrown);
    }

    /**
     * Apply {@code op} to both arms, then compare them if it is a checkpoint. An operation that names an
     * object the model no longer has (possible in a shrunk or replayed sequence) is skipped.
     *
     * <p>A storage failure a {@code FAULT} armed may interrupt Tessera's operation ({@link FaultInjector}). That is
     * no mismatch: Tessera reports it, and the application carries on. What it must not do is lose anything. So
     * after an injected failure the logical models are compared at once, and Tessera's invariants at rest are
     * checked. The checks that assume a save completed (nothing pending, everything evictable, storage consistent)
     * wait for the next save that succeeds, and then hold in full.
     *
     * @throws AssertionError if the arms differ, or Tessera throws
     */
    public void apply(Op op) {
        ops.add(op);
        Totals.OPERATIONS.incrementAndGet();
        if (ended || !applicable(op)) {
            return;
        }
        if (midSave != null) {
            midSave.clear();
            // Another session's commit is the harness's simulation, not a save of this session's to judge.
            midSaveJudged = op.type() != Op.Type.OTHER && storeInconsistent == null && !otherCommitted;
        }
        if (op.type() == Op.Type.OTHER) {
            // Another session's commit, and this session's refresh of what it changed: the harness's own simulation,
            // where an injected read failure would test the harness. None is aimed here.
            tessera.disarmReadFault();
            lastOperationReads = 0;
            applyOther(op);
            return;
        }
        List<Op.Clear> clears = op.type() == Op.Type.REMOVE_BOOK || op.type() == Op.Type.REMOVE_LOAN
                || op.type() == Op.Type.REMOVE_BRANCH ? Op.clearsFor(monolith, op.args().get(0)) : List.of();
        Map<String, List<String>> paths = paths(op, clears);
        countKind(op, paths);
        try {
            if (Op.EDITS.contains(op.type())) {
                monolith.edit(() -> op.apply(monolith, paths, clears)); // a command, on an EMF Transaction cell
            } else {
                op.apply(monolith, paths, clears);
            }
        } catch (RuntimeException e) {
            throw new IllegalStateException("harness error: the monolith failed " + describe(op), e);
        }
        BiPredicate<Arm, Op> fault = faultForTesting;
        Set<String> registered = partitionIds();
        boolean recuttable = op.type() == Op.Type.SPLIT || op.type() == Op.Type.MERGE;
        boolean rootedBefore = recuttable && tessera.rootsPartition(op.args().get(0));
        boolean failed = false; // an injected storage failure interrupted Tessera's operation
        long readsBefore = tessera.storageReads();
        long readFailuresBefore = tessera.readsFailed();
        long writeFailuresBefore = tessera.writesFailed();
        if (fault == null || !fault.test(tessera, op)) {
            Runnable attempt = () -> {
                if (Op.EDITS.contains(op.type())) {
                    tessera.edit(() -> op.apply(tessera, paths, clears)); // in a write transaction, if any
                } else {
                    op.apply(tessera, paths, clears); // the manager brackets its own work
                }
            };
            boolean retried = false;
            readsMayFail = !(Op.EDITS.contains(op.type()) && cell.access() == Access.PLAIN);
            if (!readsMayFail) {
                // A plain edit is not atomic: a read that fails part way leaves the part made before it, as in plain
                // EMF, for the application to deal with. Read failures are injected in Tessera's own calls and, under
                // EMF Transaction, in edits, whose commands roll back.
                tessera.disarmReadFault();
            }
            try {
                attempt.run();
            } catch (RuntimeException e) {
                boolean readFailed = tessera.readsFailed() > readFailuresBefore;
                if (readFailed && Op.EDITS.contains(op.type()) && rolledBack(e)) {
                    // A read failed in an edit, a command that rolled back (EMF Transaction): the application saw it,
                    // as Tessera's report or as an unresolved proxy where it navigated, and makes the edit again. One
                    // that committed, a read failing after it (in the save that eviction makes as the operation
                    // ends), stands: that is a failed save, below.
                    retried = true;
                    if (retryAfterReadFailure(op, attempt)) {
                        // The retry's save failed on a write fault that had not fired yet: a failed save, as below.
                        failed = true;
                        storeInconsistent = "an injected failure interrupted " + describe(op);
                        Totals.FAULTS.incrementAndGet();
                    }
                } else if (readFailed && op.type() == Op.Type.SELECT) {
                    // Selecting loaded the book's partition, and that read failed: the editor shows the failure, and
                    // the user selects again. Nothing was written. The retry may fail on a write fault armed and not
                    // yet reached (the save that eviction makes as the selection ends): a failed save, as below.
                    retried = true;
                    Totals.READ_FAULTS.incrementAndGet();
                    checkInvariants(false, "right after an injected read failure interrupted " + describe(op));
                    heldReport();
                    try {
                        attempt.run();
                    } catch (RuntimeException again) {
                        if (!FaultInjector.causedBy(again) || FaultInjector.causedByRead(again)) {
                            throw mismatch("Tessera threw retrying " + describe(op) + ": " + again, again);
                        }
                        failed = true;
                        storeInconsistent = "an injected failure interrupted " + describe(op);
                        Totals.FAULTS.incrementAndGet();
                    }
                } else if (!readFailed && !FaultInjector.causedBy(e)) {
                    throw mismatch("Tessera threw on " + describe(op) + ": " + e, e);
                } else {
                    // A write failed, or a read in Tessera's own call (a save, a split, a refresh): Tessera reports
                    // it, nothing in the logical model is lost, and the next save that succeeds completes the rest.
                    retried = readFailed;
                    if (readFailed) {
                        Totals.READ_FAULTS.incrementAndGet();
                        checkInvariants(false, "right after an injected read failure interrupted " + describe(op));
                        heldReport(); // seen as a symptom first, it is the application's next operation's report too
                    }
                    failed = true;
                    storeInconsistent = "an injected failure interrupted " + describe(op);
                    Totals.FAULTS.incrementAndGet();
                    if (op.type() == Op.Type.REOPEN) {
                        // The monolith has reopened; Tessera's save failed, so it kept its session (and its undo
                        // history). An application whose close failed tries again, until it succeeds. Each injected
                        // fault fires once, but a write fault and a read fault can both be armed, and the one that
                        // interrupted the first try may have come before the other was reached: the read fault the
                        // reopen's reads met, say, before the save's write that the write fault was waiting for. So
                        // a try may fail on a fault that had not fired yet, at most one for each kind; once both have
                        // fired, the reopen must succeed.
                        for (int tries = 1; ; tries++) {
                            try {
                                tessera.reopen();
                                break;
                            } catch (RuntimeException again) {
                                if (tries < 2 && FaultInjector.causedBy(again)) {
                                    if (FaultInjector.causedByRead(again)) {
                                        // Reported, as the try's failure: no held report is owed for it.
                                        retried = true;
                                        Totals.READ_FAULTS.incrementAndGet();
                                        checkInvariants(false, "right after an injected read failure interrupted a"
                                                + " retry of " + describe(op));
                                    } else {
                                        Totals.FAULTS.incrementAndGet();
                                    }
                                    continue; // the other armed fault fired: try again
                                }
                                throw mismatch("Tessera threw retrying " + describe(op) + " after an injected failure"
                                        + (tries > 1 ? " (try " + (tries + 1) + ")" : "") + ": " + again, again);
                            }
                        }
                    }
                }
            }
            if (!failed && tessera.writesFailed() > writeFailuresBefore) {
                // A write failed after the save committed, as it applied the journal (ADR 0018): the save stands,
                // and the next save or open finishes it. Nothing was reported, as nothing was lost.
                Totals.FAULTS.incrementAndGet();
            }
            if (!retried && tessera.readsFailed() > readFailuresBefore) {
                // A read failed that nothing reported yet: the application's own navigation met it, as an unresolved
                // proxy, and did not call Tessera after (there was nothing to split, say). Tessera holds it for its
                // next operation, which must report it.
                if (!heldReport()) {
                    throw mismatch("a read failed in " + describe(op) + " and Tessera reported nothing: an edit made"
                            + " through the unresolved proxy EMF gave back would be lost", null);
                }
                Totals.READ_FAULTS.incrementAndGet();
                checkInvariants(false, "right after an injected read failure interrupted " + describe(op));
                failed = true;
                storeInconsistent = "an injected failure interrupted " + describe(op);
            }
        }
        lastOperationReads = readsMayFail ? tessera.storageReads() - readsBefore : 0; // none to fail in a plain edit
        if (op.type() != Op.Type.FAULT_READ) {
            tessera.disarmReadFault(); // one armed for this operation, not for the harness's own reads that follow
        }
        applied++;
        Totals.APPLIED.incrementAndGet();
        String after = describe(op) + (failed ? ", which an injected storage failure interrupted" : "");
        // A split or a merge that changed the cut saved (docs/adr/0012-split-and-merge-save.md): what was unsaved,
        // then the cut. One that changed nothing (a split of an object that roots a partition already, loaded or
        // not, or a merge of one that roots none) saved nothing.
        Set<String> now = partitionIds();
        boolean recut = recuttable && rootedBefore != tessera.rootsPartition(op.args().get(0));
        boolean savedNow = !failed && (op.type() == Op.Type.SAVE || recut);
        boolean saved = savedNow || !failed && op.type() == Op.Type.REOPEN;
        registered.removeAll(now);
        deletedSinceSave.addAll(registered); // eviction keeps partitions registered: these were deleted
        if (op.type() == Op.Type.MERGE && tessera.manager().partitionById(op.args().get(0)) == null) {
            deletedSinceSave.add(op.args().get(0)); // and the merged one, which it may have loaded only to merge
        }
        if (Op.EDITS.contains(op.type()) || Op.UNDO_REDO.contains(op.type())) {
            editedSinceSave = true;
        }
        if (saved) {
            storeInconsistent = null; // a save that succeeded completes what was left
            deletedSinceSave.clear(); // ... and deletes them in the store
            editedSinceSave = false;
        }
        checkInvariants(saved, "right after " + after);
        if (savedNow) {
            checkNothingPending("right after " + after);
        }
        if (Op.CHECKPOINTS.contains(op.type()) || failed) {
            compare(op.type() == Op.Type.REOPEN, "after " + after);
            checkInvariants(saved, "after " + after + " and its comparison");
        }
        if (savedNow) {
            checkEvictable("after " + after + " and its comparison");
        }
        if (saved) {
            checkPersisted("after " + after);
        }
        checkCrash(saved, "after " + after);
    }

    /** {@link #checkCrashes}: record this operation boundary, and check what is stored against them. */
    private void checkCrash(boolean saved, String where) {
        if (committable == null) {
            return;
        }
        // What a crash inside the operation may leave: what was committable as it began, or the model after it.
        List<List<String>> crashable = midSave == null ? null : new ArrayList<>(committable);
        if (saved) {
            committable.clear();
            otherCommitted = false;
        }
        committable.add(Dump.of(monolith.root(), true));
        if (crashable != null) {
            crashable.add(committable.get(committable.size() - 1));
            judgeCrashPoints(crashable, where);
        }
        if (storeInconsistent != null || otherCommitted || ended) {
            return;
        }
        List<String> stored;
        try {
            stored = tessera.storedDump();
        } catch (RuntimeException e) {
            throw mismatch("a crash " + where + " would leave a stored model that cannot be read: " + e, e);
        }
        for (int at = committable.size() - 1; at >= 0; at--) {
            if (committable.get(at).equals(stored)) {
                committable.subList(0, at).clear(); // the store never goes back
                return;
            }
        }
        throw mismatch("a crash " + where + " would leave a stored model that was never saved: neither the model as"
                + " last saved by this sequence nor as at any operation since (last saved -, stored +):\n"
                + Dump.firstDifference(committable.get(0), stored), null);
    }

    /** {@link #checkCrashesInsideSaves}: judge the operation's crash points against {@code crashable}. */
    private void judgeCrashPoints(List<List<String>> crashable, String where) {
        List<MidSave> points = new ArrayList<>(midSave);
        midSave.clear();
        if (!midSaveJudged || storeInconsistent != null || ended) {
            return; // no consistent commit to judge against, or an injected failure interrupted the operation
        }
        List<String> after = crashable.get(crashable.size() - 1);
        for (int i = 0; i < points.size(); i++) {
            MidSave point = points.get(i);
            crashPoints++;
            String torn;
            if (point.unreadable() != null) {
                crashUnreadable++;
                torn = "a crash after write " + (i + 1) + " of " + points.size() + " " + where
                        + " would leave a stored model that cannot be read: " + point.unreadable();
            } else if (crashable.contains(point.stored())) {
                continue;
            } else {
                crashTorn++;
                torn = "a crash after write " + (i + 1) + " of " + points.size() + " " + where
                        + " would leave a stored model that was never the model (after the operation -, stored +):\n"
                        + Dump.firstDifference(after, point.stored());
            }
            if (firstTorn == null) {
                firstTorn = torn;
            }
            if (tornFails) {
                throw mismatch(torn, null);
            }
        }
    }

    /** The IDs of the partitions Tessera's manager has registered. */
    private Set<String> partitionIds() {
        Set<String> ids = new HashSet<>();
        for (Partition partition : tessera.manager().partitions()) {
            ids.add(partition.id());
        }
        return ids;
    }

    /** Whether another session commits in this cell's sequences: on the object store, with plain access. */
    boolean otherSessions() {
        return cell.storage() == Storage.S3 && cell.access() == Access.PLAIN;
    }

    /**
     * Another session on the same store makes {@code op}'s edit and commits it; the monolith makes it too. Then,
     * as an application told of the commit would, this session refreshes each partition the commit wrote that it
     * holds loaded, and the arms are compared.
     *
     * <p>Not while the store holds no consistent commit, until a save succeeds: after an injected failure, as a save
     * is not atomic across partitions. Another session would read it whatever it did. After a merge it may: the
     * merged partition's stored copy stays until the save (docs/research/experiment-plan.md, finding 39).
     *
     * <p>Unless this session has unsaved changes in a partition the commit wrote, or has deleted it since its last
     * save (a merge, for one). Then its next save must throw
     * a {@code ConflictException} and leave the other session's commit in the store, and that ends the sequence:
     * Tessera's save is not atomic across partitions, so the one that conflicted may have written others first,
     * and nothing can be compared after it.
     */
    private void applyOther(Op op) {
        if (storeInconsistent != null) {
            return; // the store holds no consistent commit, whatever another reader did: not applied
        }
        Op edit = op.inner();
        List<Op.Clear> clears = List.of(); // the other session makes content-only edits (Op.CONTENT_ONLY)
        Arm.Tessera.OtherCommit commit;
        try {
            // The other session sees what is committed, not this session's unsaved changes, so it finds the objects
            // in its own model; one that is not there yet (made by an unsaved change) leaves it nothing to edit.
            commit = tessera.otherSession(host -> {
                Map<String, List<String>> there = host.pathsOf(edit.operands());
                if (there == null || !positionsExist(host, edit, there)) {
                    return false;
                }
                host.edit(() -> edit.apply(host, there, clears));
                return true;
            });
        } catch (RuntimeException e) {
            throw mismatch("the other session threw on " + describe(op) + ": " + e, e);
        }
        if (commit == null) {
            return; // not applied, to either arm
        }
        if (commit.partitions().isEmpty() && commit.others().isEmpty()) {
            // Its edit changed nothing the store holds: it set what was stored already. It committed nothing, so
            // nothing this session holds changes, its own unsaved changes included; the monolith, which stands for
            // what this session sees, must not take the edit either. It did, and overwrote this session's unsaved
            // change, which Tessera, rightly, kept.
            return;
        }
        Map<String, List<String>> paths = paths(edit, clears);
        try {
            monolith.edit(() -> edit.apply(monolith, paths, clears));
        } catch (RuntimeException e) {
            throw new IllegalStateException("harness error: the monolith failed " + describe(op), e);
        }
        applied++;
        Totals.APPLIED.incrementAndGet();
        Totals.OTHER_COMMITS.incrementAndGet();
        otherCommitted = true; // the store is ahead of what this session saved, until it saves again
        for (Map.Entry<String, byte[][]> changed : commit.others().entrySet()) {
            String problem = lostToThisSession(changed.getKey(), changed.getValue()[0], changed.getValue()[1]);
            if (problem != null) {
                throw mismatch("the other session's content-only edit " + describe(op) + " changed "
                        + changed.getKey() + ", which this session cannot refresh: " + problem, null);
            }
        }
        List<String> conflicting = commit.partitions().keySet().stream().filter(id -> {
            Partition partition = tessera.manager().partitionById(id);
            // One deleted and made again (a split of the same object) is a partition again: its changes count.
            return partition != null ? partition.isDirty() : deletedSinceSave.contains(id);
        }).toList();
        if (!conflicting.isEmpty()) {
            tessera.disarmFault(); // the save below must fail with the conflict, not an injected failure
            RuntimeException thrown = null;
            try {
                tessera.save();
            } catch (RuntimeException e) {
                thrown = e;
            }
            if (!causedByConflict(thrown)) {
                throw mismatch("this session saved over the other session's commit of " + conflicting + " "
                        + describe(op) + (thrown == null ? " without a conflict" : ": " + thrown), thrown);
            }
            for (String id : conflicting) {
                if (!java.util.Arrays.equals(commit.partitions().get(id), tessera.stored(id))) {
                    throw mismatch("this session's conflicting save overwrote the other session's commit of " + id
                            + " " + describe(op), thrown);
                }
            }
            Totals.CONFLICTS.incrementAndGet();
            ended = true;
            return;
        }
        try {
            for (String id : commit.partitions().keySet()) {
                Partition partition = tessera.manager().partitionById(id);
                if (partition != null && partition.isLoaded()) {
                    tessera.manager().refresh(partition);
                }
            }
        } catch (RuntimeException e) {
            throw mismatch("Tessera threw refreshing after " + describe(op) + ": " + e, e);
        }
        checkInvariants(false, "after " + describe(op) + " and the refreshes");
        compare(false, "after " + describe(op) + " and the refreshes");
        checkInvariants(false, "after " + describe(op) + " and its comparison");
        checkCrash(false, "after " + describe(op)); // records the boundary; nothing to check until a save
    }

    /**
     * Why another session's change to sidecar {@code key} could be lost to this session; {@code null} if it cannot be.
     * Sidecar shards merge on write ({@code ShardedSidecar.save}): this session's save writes only the keys it changed
     * over the shard as the store holds it, so another session's entries stay. A content-only edit changes only a
     * partition this session has not saved since, so the two never change one key. What is left to check is that the
     * key is a sidecar shard; the persisted-state check after each save finds an entry that was lost all the same.
     */
    private static String lostToThisSession(String key, byte[] before, byte[] after) {
        if (key.contains("xref-index") || key.contains("partition-catalog") || key.contains("location-index")) {
            return null;
        }
        return "it is not a sidecar shard";
    }

    /**
     * Whether a {@code REORDER}'s positions are in the list as {@code arm} has it. The positions come from the
     * monolith, which has this session's unsaved changes; a list they lengthened is in a partition this session has
     * changed, so the commit would conflict, but the other session cannot even make the edit.
     */
    private static boolean positionsExist(Arm arm, Op edit, Map<String, List<String>> paths) {
        if (edit.type() != Op.Type.REORDER) {
            return true;
        }
        int size = arm.read(() -> {
            EObject owner = new Op.Lookup(arm, paths).get(edit.args().get(0));
            return ((List<?>) owner.eGet(owner.eClass().getEStructuralFeature(edit.args().get(1)), false)).size();
        });
        return Integer.parseInt(edit.args().get(2)) < size && Integer.parseInt(edit.args().get(3)) < size;
    }

    private static boolean causedByConflict(Throwable thrown) {
        for (Throwable t = thrown; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof com.humanfactor.emf.partitioning.concurrency.ConflictException) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tessera's in-memory state keeps the rules it keeps between operations ({@link PartitionInvariants}): after
     * every operation, and after the comparison that reads the model; after a save or a reopen, the saved rules too.
     */
    private void checkInvariants(boolean saved, String where) {
        List<String> violations;
        try {
            // An observer's reads: out of an armed fault's reach, which is aimed at Tessera's next operation.
            violations = tessera.unobserved(() -> saved ? PartitionInvariants.saved(tessera.manager(), 5)
                    : PartitionInvariants.atRest(tessera.manager(), 5));
        } catch (RuntimeException e) {
            throw mismatch("checking Tessera's invariants " + where + " threw: " + e, e);
        }
        if (!violations.isEmpty()) {
            throw mismatch("Tessera broke its invariants " + where + ": " + violations, null);
        }
    }

    /** Right after a save, Tessera holds nothing back: no partition is dirty, and no maintenance is pending. */
    private void checkNothingPending(String where) {
        List<String> dirty = tessera.manager().partitions().stream().filter(Partition::isDirty)
                .map(Partition::id).sorted().toList();
        if (!dirty.isEmpty()) {
            throw mismatch("partitions still dirty " + where + ": " + dirty, null);
        }
        if (tessera.manager().hasPendingMaintenance()) {
            throw mismatch("maintenance still pending " + where, null);
        }
    }

    /**
     * After a save, and reads since, nothing is held resident but what pins or holds keep (none, between
     * operations) and what the eviction manager guarantees: an eviction pass brings resident load down to the
     * model's root, which is protected, and, for the fair and weighted managers, at most one more partition per
     * group (a floor, or a quota's most recent partition). Partitions held for the undo history stay too.
     */
    private void checkEvictable(String where) {
        tessera.evictNow();
        List<Partition> loaded = tessera.manager().partitions().stream().filter(Partition::isLoaded).toList();
        List<String> resident = loaded.stream().map(Partition::id).sorted().toList();
        List<Partition> belowRoot = loaded.stream()
                .filter(p -> !p.id().equals(tessera.rootId()) && !tessera.eviction().isHeld(p)).toList(); // held: undo
        boolean within = cell.eviction() == Eviction.DEFAULT ? belowRoot.isEmpty()
                : belowRoot.stream().map(Arm.Tessera::groupOf).distinct().count() == belowRoot.size();
        if (!within) {
            throw mismatch("an eviction pass " + where + " left " + resident.size() + " partitions resident: "
                    + resident, null);
        }
    }

    /** What Tessera persisted is consistent: partitions, catalog and index ({@link PersistedState}). */
    private void checkPersisted(String where) {
        List<String> violations;
        try {
            violations = PersistedState.violations(tessera, 5);
        } catch (RuntimeException e) {
            throw mismatch("reading Tessera's persisted state " + where + " threw: " + e, e);
        }
        if (!violations.isEmpty()) {
            throw mismatch("Tessera's persisted state is inconsistent " + where + ": " + violations, null);
        }
    }

    /** End the sequence: save and reopen both arms cold, then compare, resolving every reference. */
    public void finish() {
        if (ended) { // a conflict ended the sequence: applyOther checked what can be
            Totals.SEQUENCES.incrementAndGet();
            Totals.UNLOADS.addAndGet(tessera.unloads());
            return;
        }
        tessera.disarmFault(); // the closing save must succeed: it is what the end compares
        try {
            monolith.reopen();
        } catch (RuntimeException e) {
            throw new IllegalStateException("harness error: the monolith failed to reopen", e);
        }
        try {
            tessera.save();
        } catch (RuntimeException e) {
            throw mismatch("Tessera threw on the closing save: " + e, e);
        }
        checkInvariants(true, "after the closing save");
        try {
            tessera.reopen();
        } catch (RuntimeException e) {
            throw mismatch("Tessera threw on the closing save and reopen: " + e, e);
        }
        compare(true, "at the end (saved and reopened cold)");
        checkPersisted("at the end (saved and reopened cold)");
        Totals.SEQUENCES.incrementAndGet();
        Totals.UNLOADS.addAndGet(tessera.unloads());
    }

    @Override
    public void close() {
        delete(work);
    }

    private void compare(boolean resolve, String where) {
        checkpoints++;
        Totals.CHECKPOINTS.incrementAndGet();
        List<String> expected = Dump.of(monolith.root(), resolve);
        List<String> actual;
        try {
            actual = resolve ? tessera.unbounded(() -> tessera.read(() -> Dump.of(tessera.root(), true)))
                    : tessera.read(() -> Dump.of(tessera.root(), false));
        } catch (RuntimeException e) {
            throw mismatch("Tessera threw while dumping " + where + ": " + e, e);
        }
        String difference = Dump.firstDifference(expected, actual);
        if (difference != null) {
            throw mismatch("the logical models differ " + where + " (monolith -, Tessera +):\n" + difference, null);
        }
        if (resolve) {
            List<String> violations = tessera.unbounded(() -> tessera.read(() -> Invariants.violations(tessera.root(), 5)));
            if (!violations.isEmpty()) {
                throw mismatch("Tessera breaks an invariant " + where + ": " + violations, null);
            }
        }
    }

    private AssertionError mismatch(String message, Throwable cause) {
        Totals.MISMATCHES.incrementAndGet();
        AssertionError error = new AssertionError(cell + ", operation " + ops.size() + ": " + message);
        if (cause != null) {
            error.initCause(cause);
        }
        return error;
    }

    private String describe(Op op) {
        return "operation " + ops.size() + " (" + op + ")";
    }

    /** Count the move kinds and repartitionings that actually apply, for the manipulation checks. */
    private void countKind(Op op, Map<String, List<String>> paths) {
        switch (op.type()) {
            case SPLIT -> Totals.SPLITS.incrementAndGet();
            case MERGE -> Totals.MERGES.incrementAndGet();
            case REFRESH -> Totals.REFRESHES.incrementAndGet();
            case MOVE_BOOK -> {
                List<String> path = paths.get(op.args().get(0));
                String from = path.size() >= 2 ? path.get(path.size() - 2) : Arm.idOf(monolith.root());
                Set<String> local = tessera.librariesInRootPartition();
                (local.contains(from) && local.contains(op.args().get(1)) ? Totals.MOVES_WITHIN : Totals.MOVES_ACROSS)
                        .incrementAndGet();
            }
            default -> {
            }
        }
    }

    /** Whether every object the operation names exists in the monolith, and none it creates does. */
    boolean applicable(Op op) {
        if (Op.UNDO_REDO.contains(op.type())) {
            // Tessera's history may have dropped its oldest commands past its partition limit, so the monolith's can
            // be longer; but whatever Tessera can undo or redo, the monolith must be able to as well.
            boolean undo = op.type() == Op.Type.UNDO;
            if (!(undo ? tessera.canUndo() : tessera.canRedo())) {
                return false;
            }
            if (!(undo ? monolith.canUndo() : monolith.canRedo())) {
                throw mismatch("Tessera offers " + op.type() + " where the monolith has nothing to " + op.type(), null);
            }
            return true;
        }
        for (String id : op.operands()) {
            if (monolith.byId(id) == null) {
                return false;
            }
        }
        for (String id : op.creates()) {
            if (monolith.byId(id) != null) {
                return false;
            }
        }
        if (op.type() == Op.Type.REFRESH && (editedSinceSave || otherCommitted)) {
            return false; // it would drop an edit, or bring in another session's, in one partition only
        }
        if (op.type() == Op.Type.REFRESH && storeInconsistent != null && cell.storage() == Storage.FILE) {
            // A failed write to a file is torn (FaultInjector), and nothing reloads a torn file: the save that
            // succeeds next rewrites it. On the object store a failed write writes nothing, and a refresh then
            // meets the save that stored some partitions and not others (finding 45).
            return false;
        }
        if (op.type() == Op.Type.MOVE_BOOK) {
            EObject book = monolith.byId(op.args().get(0));
            EObject target = monolith.byId(op.args().get(1));
            if (book.eClass() != monolith.mm.book || target.eClass() != monolith.mm.library
                    || book.eContainer() == target || isWithin(target, book)) {
                return false;
            }
        }
        if (op.type() == Op.Type.REMOVE_BRANCH && monolith.byId(op.args().get(0)).eContainer() == null) {
            return false; // never the model root
        }
        return op.type() != Op.Type.REORDER || reorderable(op);
    }

    private static boolean isWithin(EObject object, EObject ancestor) {
        for (EObject at = object; at != null; at = at.eContainer()) {
            if (at == ancestor) {
                return true;
            }
        }
        return false;
    }

    private boolean reorderable(Op op) {
        EObject owner = monolith.byId(op.args().get(0));
        int size = ((List<?>) owner.eGet(owner.eClass().getEStructuralFeature(op.args().get(1)))).size();
        return Integer.parseInt(op.args().get(2)) < size && Integer.parseInt(op.args().get(3)) < size;
    }

    /** Every ID the operation will look up, with its containment path from the root, read off the monolith. */
    private Map<String, List<String>> paths(Op op, List<Op.Clear> clears) {
        Map<String, List<String>> paths = new LinkedHashMap<>();
        for (String id : op.operands()) {
            paths.put(id, path(id));
        }
        for (Op.Clear clear : clears) {
            paths.putIfAbsent(clear.source(), path(clear.source()));
        }
        return paths;
    }

    private List<String> path(String id) {
        List<String> path = new ArrayList<>();
        for (EObject object = monolith.byId(id); object != null && object.eContainer() != null; object = object.eContainer()) {
            path.add(0, Arm.idOf(object));
        }
        return path;
    }

    /** Replay a recorded sequence on its cell, from start to finish; the error a divergence raises, or none. */
    public static void replay(Cell cell, List<Op> ops, Path parent) {
        try (EquivalenceRun run = start(cell, parent)) {
            for (Op op : ops) {
                run.apply(op);
            }
            run.finish();
        }
    }

    /** Whether replaying {@code ops} on {@code cell} diverges: the mismatch's message, or {@code null}. */
    public static String divergence(Cell cell, List<Op> ops, Path parent) {
        try {
            replay(cell, ops, parent);
            return null;
        } catch (AssertionError mismatch) {
            return mismatch.getMessage();
        }
    }

    /**
     * Shrink a failing sequence to a 1-minimal one by delta debugging (Zeller's ddmin): drop chunks of
     * operations, halving the chunk size, while the rest still diverges. Each candidate is replayed
     * exactly as recorded, so the IDs it names stay meaningful; an operation that names a removed object
     * is skipped. {@code ops} must diverge.
     */
    public static List<Op> minimize(Cell cell, List<Op> ops, Path parent) {
        List<Op> current = new ArrayList<>(ops);
        int parts = 2;
        while (current.size() >= 2) {
            int chunk = (int) Math.ceil(current.size() / (double) parts);
            boolean reduced = false;
            for (int start = 0; start < current.size(); start += chunk) {
                List<Op> candidate = new ArrayList<>(current.subList(0, start));
                candidate.addAll(current.subList(Math.min(current.size(), start + chunk), current.size()));
                if (divergence(cell, candidate, parent) != null) {
                    current = candidate;
                    parts = Math.max(parts - 1, 2);
                    reduced = true;
                    break;
                }
            }
            if (!reduced) {
                if (parts >= current.size()) {
                    break;
                }
                parts = Math.min(current.size(), parts * 2);
            }
        }
        return current;
    }

    /** {@code ops} on {@code cell} in the regression-case format: a {@code cell:} line, one operation per line. */
    public static String format(Cell cell, List<Op> ops) {
        StringBuilder text = new StringBuilder("cell: ").append(cell).append('\n');
        ops.forEach(op -> text.append(op.toString().strip()).append('\n'));
        return text.toString();
    }

    static void delete(Path directory) {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
