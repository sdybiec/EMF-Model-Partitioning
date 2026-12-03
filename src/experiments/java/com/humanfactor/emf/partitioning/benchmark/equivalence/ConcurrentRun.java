// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.xmi.XMLResource;

import com.humanfactor.emf.partitioning.benchmark.UuidXmi;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.PartitionInvariants;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * The equivalence property on several threads (docs/research/proposal-thread-contract.md, section 5). N threads share
 * one partition manager, as a model server's request threads do (spec §10.5). Each owns a model of its own in it and
 * runs a generated sequence of the property's operations on that model: edits, saves, splits, merges and refreshes.
 * Each model has a monolith arm of its own on its thread, and since the models are disjoint, the expected result
 * for each is its thread's sequence applied alone.
 *
 * <p>After the threads finish: an exception on any thread is a failure; then the shared manager saves, each model
 * is compared with its monolith, Tessera's invariants are checked, and the store is opened cold by a new manager and
 * compared again.
 *
 * <p>{@link Mode#AS_PROMISED} runs the operations as the documents promise they may run today (spec §10.4, §10.5):
 * edits with no bracket, the manager's calls relying on its structural lock. {@link Mode#IN_OPERATIONS} runs each
 * operation inside {@code manager.operation()}, as the proposed contract asks.
 *
 * <p>This is stress testing: a pass says only that the schedules this run happened to take were safe.
 */
final class ConcurrentRun {

    /** How each thread runs its operations. */
    enum Mode {
        /** Edits with no bracket, the manager's calls on their own: what spec §10.4 and §10.5 promise is safe. */
        AS_PROMISED,
        /** Each operation inside {@code manager.operation()}, as the proposed contract asks. */
        IN_OPERATIONS,
        /**
         * Each operation inside {@code manager.operation()}, and one thread's operation at a time: what the proposed
         * contract would make {@code operation()} do, done here by the harness.
         */
        SERIALIZED
    }

    /** The lock {@link Mode#SERIALIZED} takes around each operation, standing in for an exclusive {@code operation()}. */
    private static final java.util.concurrent.locks.ReentrantLock ONE_AT_A_TIME = new java.util.concurrent.locks.ReentrantLock();

    /**
     * A run's shape: threads (one model each), the model's size, the resident budget, operations per thread, and
     * the seed every model and sequence derives from.
     */
    record Config(int threads, long objects, int budget, int opsPerThread, long seed, Mode mode) {
        @Override
        public String toString() {
            return threads + " threads, seed " + seed + ", " + objects + " objects, B = " + budget + ", "
                    + opsPerThread + " ops each, " + mode;
        }
    }

    /** What a run found: nothing, or a failure with every thread's sequence, as far as each got. */
    record Result(Config config, String failure, List<List<Op>> sequences) {
        boolean passed() {
            return failure == null;
        }

        /** The run as text: its config, the failure, and each thread's sequence. */
        String report() {
            StringBuilder out = new StringBuilder("# " + config + (failure == null ? ": passed" : ": " + failure) + "\n");
            for (int t = 0; t < sequences.size(); t++) {
                out.append("thread ").append(t).append(":\n");
                for (Op op : sequences.get(t)) {
                    out.append("  ").append(op).append('\n');
                }
            }
            return out.toString();
        }
    }

    /** The operations a thread draws: those that act on its own model only. */
    static final Set<Op.Type> TYPES = EnumSet.of(Op.Type.SET_ATTRIBUTE, Op.Type.ADD_BOOK, Op.Type.REMOVE_BOOK,
            Op.Type.ADD_LOAN, Op.Type.REMOVE_LOAN, Op.Type.ADD_BORROWER, Op.Type.MOVE_BOOK, Op.Type.SET_AUTHOR,
            Op.Type.SET_LOAN_ITEM, Op.Type.REORDER, Op.Type.ADD_BRANCH, Op.Type.REMOVE_BRANCH, Op.Type.SAVE,
            Op.Type.SPLIT, Op.Type.MERGE, Op.Type.REFRESH);

    /** {@link #TYPES} without the manager's calls: edits, and the loads navigating to them makes. */
    static final Set<Op.Type> EDITS_ONLY = EnumSet.copyOf(TYPES);

    static {
        EDITS_ONLY.removeAll(EnumSet.of(Op.Type.SAVE, Op.Type.SPLIT, Op.Type.MERGE, Op.Type.REFRESH));
    }

    private ConcurrentRun() {
    }

    /** Run {@code config} in {@code dir}, the threads as the JVM schedules them. */
    static Result run(Config config, Path dir) {
        return run(config, dir, null);
    }

    /**
     * Run {@code config} in {@code dir}; with a {@code scheduler}, one thread at a time as it decides (option 3 of
     * docs/research/proposal-thread-contract.md), else as the JVM schedules them.
     */
    static Result run(Config config, Path dir, Scheduler scheduler) {
        LibraryMetamodel mm = LibraryMetamodel.dynamic();
        URI base = Arm.base(dir.resolve("tessera"));
        List<Arm.Monolith> monoliths = new ArrayList<>();
        List<String> rootIds = new ArrayList<>();
        DefaultPartitionManager builder = newManager(mm, base);
        for (int t = 0; t < config.threads(); t++) {
            ExtendedLibraryGenerator.Config model = model(config, t);
            monoliths.add(new Arm.Monolith(mm, dir.resolve("monolith-" + t), model));
            XMLResource source = (XMLResource) builder.resourceSet()
                    .createResource(Arm.base(dir.resolve("source-" + t)).appendSegment("source.xmi"));
            builder.accessStrategy().write(() -> Arm.generate(model, mm, source));
            rootIds.add(builder.partition(source).id());
        }
        builder.save();

        DefaultPartitionManager manager = newManager(mm, base);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(config.budget());
        manager.installEviction(eviction);
        if (scheduler != null) {
            scheduler.install(manager);
            for (int t = 0; t < config.threads(); t++) {
                scheduler.own(rootIds.get(t).substring(0, rootIds.get(t).indexOf('-') + 1), t);
                scheduler.own("c" + t + "x", t); // what its operations create
            }
        }
        for (String rootId : rootIds) {
            manager.attachModel(rootId);
        }

        List<List<Op>> sequences = new ArrayList<>();
        List<String> failures = Collections.synchronizedList(new ArrayList<>());
        CyclicBarrier start = new CyclicBarrier(config.threads());
        List<Thread> threads = new ArrayList<>();
        for (int t = 0; t < config.threads(); t++) {
            List<Op> ops = Collections.synchronizedList(new ArrayList<>());
            sequences.add(ops);
            Shared arm = new Shared(mm, dir.resolve("shared-" + t), manager, eviction, base, rootIds.get(t), config.mode(),
                    scheduler);
            Arm.Monolith monolith = monoliths.get(t);
            Random random = new Random(config.seed() * 1_000_003L + t);
            int thread = t;
            threads.add(new Thread(() -> {
                try {
                    start.await();
                    if (scheduler != null) {
                        scheduler.begin(thread);
                    }
                    drive(config, thread, monolith, arm, random, ops);
                } catch (Throwable e) {
                    if (scheduler != null) {
                        scheduler.note("threw " + e.getClass().getSimpleName());
                    }
                    failures.add("thread " + thread + " threw on operation " + ops.size() + " ("
                            + (ops.isEmpty() ? "-" : ops.get(ops.size() - 1)) + "): " + describe(e));
                } finally {
                    if (scheduler != null) {
                        scheduler.finish(thread);
                    }
                }
            }, "concurrent-" + t));
        }
        threads.forEach(Thread::start);
        for (Thread thread : threads) {
            try {
                thread.join(120_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new Result(config, "interrupted", sequences);
            }
            if (thread.isAlive()) {
                if (scheduler != null) {
                    scheduler.stop();
                }
                return new Result(config, thread.getName() + " did not finish in 120 s (a deadlock?)", sequences);
            }
        }
        if (scheduler != null) {
            scheduler.stop();
            if (scheduler.deadlock() != null) {
                failures.add(0, "the scheduler found a deadlock: " + scheduler.deadlock());
            }
        }
        if (!failures.isEmpty()) {
            return new Result(config, String.join("; ", failures), sequences);
        }
        // One thread from here: the comparisons.
        try {
            manager.save();
            for (int t = 0; t < config.threads(); t++) {
                String diff = differs(monoliths.get(t), root(manager, base, rootIds.get(t)), eviction);
                if (diff != null) {
                    return new Result(config, "model " + t + " differs from its monolith after the run: " + diff, sequences);
                }
            }
            List<String> broken = PartitionInvariants.saved(manager, 5);
            if (!broken.isEmpty()) {
                return new Result(config, "Tessera breaks its invariants after the run: " + broken, sequences);
            }
            DefaultPartitionManager cold = newManager(mm, base);
            for (int t = 0; t < config.threads(); t++) {
                cold.attachModel(rootIds.get(t));
                String diff = differs(monoliths.get(t), root(cold, base, rootIds.get(t)), null);
                if (diff != null) {
                    return new Result(config, "model " + t + " differs from its monolith reopened cold: " + diff, sequences);
                }
            }
        } catch (RuntimeException | AssertionError e) {
            return new Result(config, "the checks after the run threw: " + describe(e), sequences);
        }
        return new Result(config, null, sequences);
    }

    /** Draw and apply the thread's operations, each to its monolith and then to Tessera. */
    private static void drive(Config config, int thread, Arm.Monolith monolith, Shared arm, Random random, List<Op> ops) {
        boolean editedSinceSave = false;
        int attempts = 0;
        while (ops.size() < config.opsPerThread() && attempts++ < config.opsPerThread() * 20) {
            Op op = Op.generate(monolith, random, Set.of(), "c" + thread + "x" + ops.size() + "a" + attempts,
                    Boolean.getBoolean("concurrent.editsOnly") ? EDITS_ONLY : TYPES);
            if (op == null || !applicable(monolith, op) || op.type() == Op.Type.REFRESH && editedSinceSave) {
                continue; // a refresh would drop this thread's unsaved edits, which the monolith keeps
            }
            ops.add(op);
            List<Op.Clear> clears = op.type() == Op.Type.REMOVE_BOOK || op.type() == Op.Type.REMOVE_LOAN
                    || op.type() == Op.Type.REMOVE_BRANCH ? Op.clearsFor(monolith, op.args().get(0)) : List.of();
            Map<String, List<String>> paths = paths(monolith, op, clears);
            op.apply(monolith, paths, clears);
            arm.run(op.type().name(), () -> op.apply(arm, paths, clears));
            if (Op.EDITS.contains(op.type())) {
                editedSinceSave = true;
            } else if (op.type() == Op.Type.SAVE) {
                editedSinceSave = false;
            }
        }
    }

    /** The checks {@code EquivalenceRun.applicable} makes that this thread's operations need. */
    private static boolean applicable(Arm.Monolith monolith, Op op) {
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
        if (op.type() == Op.Type.MOVE_BOOK) {
            EObject book = monolith.byId(op.args().get(0));
            EObject target = monolith.byId(op.args().get(1));
            if (book.eClass() != monolith.mm.book || target.eClass() != monolith.mm.library
                    || book.eContainer() == target) {
                return false;
            }
            for (EObject at = target; at != null; at = at.eContainer()) {
                if (at == book) {
                    return false;
                }
            }
        }
        if (op.type() == Op.Type.REMOVE_BRANCH && monolith.byId(op.args().get(0)).eContainer() == null) {
            return false;
        }
        if (op.type() == Op.Type.REORDER) {
            EObject owner = monolith.byId(op.args().get(0));
            int size = ((List<?>) owner.eGet(owner.eClass().getEStructuralFeature(op.args().get(1)))).size();
            return Integer.parseInt(op.args().get(2)) < size && Integer.parseInt(op.args().get(3)) < size;
        }
        return true;
    }

    private static Map<String, List<String>> paths(Arm.Monolith monolith, Op op, List<Op.Clear> clears) {
        Map<String, List<String>> paths = new LinkedHashMap<>();
        for (String id : op.operands()) {
            paths.put(id, path(monolith, id));
        }
        for (Op.Clear clear : clears) {
            paths.putIfAbsent(clear.source(), path(monolith, clear.source()));
        }
        return paths;
    }

    private static List<String> path(Arm.Monolith monolith, String id) {
        List<String> path = new ArrayList<>();
        for (EObject object = monolith.byId(id); object != null && object.eContainer() != null; object = object.eContainer()) {
            path.add(0, Arm.idOf(object));
        }
        return path;
    }

    /** The first difference between the monolith's model and Tessera's, read whole; {@code null} if none. */
    private static String differs(Arm.Monolith monolith, EObject tessera, DefaultEvictionManager eviction) {
        List<String> expected = Dump.of(monolith.root(), true);
        List<String> actual;
        if (eviction == null) {
            actual = Dump.of(tessera, true);
        } else {
            try (DefaultEvictionManager.Suspension whole = eviction.suspend()) {
                actual = Dump.of(tessera, true);
            }
        }
        return expected.equals(actual) ? null : Dump.firstDifference(expected, actual);
    }

    private static EObject root(DefaultPartitionManager manager, URI base, String rootId) {
        URI uri = new DefaultPartitionUriResolver(base).partitionResourceUri(rootId);
        return manager.resourceSet().getResource(uri, true).getContents().get(0);
    }

    /** Model {@code thread}'s: the tiny model of the exhaustive sequences, its own seed, so its IDs are its own. */
    static ExtendedLibraryGenerator.Config model(Config config, int thread) {
        return new EquivalenceRun.Cell(config.seed() * 100 + thread + 1, config.objects(), HubPolicy.SHARDED,
                config.budget()).model();
    }

    private static DefaultPartitionManager newManager(LibraryMetamodel mm, URI base) {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        mm.registerIn(m.resourceSet());
        UuidXmi.useLoadOptions(m.resourceSet());
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }

    private static String describe(Throwable e) {
        StringBuilder out = new StringBuilder(e.toString());
        for (Throwable cause = e.getCause(); cause != null && cause != cause.getCause(); cause = cause.getCause()) {
            out.append(" / caused by ").append(cause);
        }
        StackTraceElement[] trace = e.getStackTrace();
        for (int i = 0; i < Math.min(4, trace.length); i++) {
            out.append("\n      at ").append(trace[i]);
        }
        return out.toString();
    }

    /** One thread's view of its model in the shared manager: an application's request thread. */
    static final class Shared extends Arm {
        private final DefaultPartitionManager manager;
        private final DefaultEvictionManager eviction;
        private final URI base;
        private final String rootId;
        private final Mode mode;
        private final Scheduler scheduler;
        private final List<Partition> held = new ArrayList<>();
        private int step;

        Shared(LibraryMetamodel mm, Path dir, DefaultPartitionManager manager, DefaultEvictionManager eviction, URI base,
               String rootId, Mode mode, Scheduler scheduler) {
            super("tessera", mm, dir);
            this.manager = manager;
            this.eviction = eviction;
            this.base = base;
            this.rootId = rootId;
            this.mode = mode;
            this.scheduler = scheduler;
        }

        private void yieldAt(String label) {
            if (scheduler != null) {
                scheduler.yield(label);
            }
        }

        /** Run one operation: on its own, or inside an operation scope ({@link Mode#IN_OPERATIONS}). */
        void run(String label, Runnable step) {
            yieldAt("op " + this.step++ + " " + label);
            if (mode == Mode.SERIALIZED) {
                ONE_AT_A_TIME.lock();
                try (DefaultEvictionManager.Operation op = manager.operation()) {
                    step.run();
                } finally {
                    ONE_AT_A_TIME.unlock();
                }
            } else if (mode == Mode.IN_OPERATIONS) {
                try (DefaultEvictionManager.Operation op = manager.operation()) {
                    step.run();
                    if (scheduler != null) {
                        scheduler.note("closing operation"); // what follows, to its next operation, is its pass
                    }
                }
            } else {
                step.run();
            }
        }

        @Override
        EObject root() {
            yieldAt("root");
            return ConcurrentRun.root(manager, base, rootId);
        }

        @Override
        void hold(EObject object) {
            yieldAt("lookup");
            if (object == null || object.eIsProxy()) {
                return;
            }
            Partition partition = manager.partitionOf(object);
            if (partition != null) {
                eviction.pin(partition);
                held.add(partition);
            }
        }

        @Override
        void releaseHeld() {
            held.forEach(eviction::unpin);
            held.clear();
            eviction.onMemoryPressure();
        }

        @Override
        void save() {
            manager.save();
        }

        @Override
        void reopen() {
            throw new UnsupportedOperationException("a shared manager is not reopened by one thread");
        }

        @Override
        void evictNow() {
            throw new UnsupportedOperationException("the budget is the shared manager's");
        }

        @Override
        void split(EObject object) {
            manager.promoteToPartition(object);
        }

        @Override
        void merge(EObject object) {
            Partition partition = manager.partitionOf(object);
            if (partition != null && partition.root() == object && object.eContainer() != null) {
                manager.inlinePartition(partition);
            }
        }

        @Override
        void refresh(EObject object) {
            Partition partition = manager.partitionOf(object);
            if (partition != null && partition.isStored()) {
                manager.refresh(partition);
            }
        }

        @Override
        boolean samePartition(EObject a, EObject b) {
            return !a.eIsProxy() && !b.eIsProxy() && a.eResource() == b.eResource();
        }
    }
}
