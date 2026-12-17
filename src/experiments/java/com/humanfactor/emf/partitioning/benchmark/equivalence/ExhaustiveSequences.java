// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;

import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;

/**
 * Every short sequence, in place of a random sample of long ones: the equivalence property's operations, applied in
 * every order up to a depth, on a tiny model ({@link EquivalenceRun.Cell#TINY}), with the same checks after each
 * (docs/research/experiment-plan.md, workstream 5). The property's failing sequences shrink to two to six
 * operations, so a bug that needs few operations is one this finds whichever seed the property draws.
 *
 * <p><b>The operations.</b> At each step, a fixed list of <em>candidates</em> drawn from the model's state then
 * ({@link #candidates}): every operation type, on a few <em>focus</em> objects fixed at the start (two branches, a
 * book in each, a loan), so that successive operations meet on the same objects. An operation's other operands are
 * the first of their kind. It is a small alphabet, not every operand: the count grows as its size to the depth.
 *
 * <p><b>The enumeration.</b> Depth first over the choice of candidate at each step, a sequence at a time from a
 * fresh model, as the arms cannot be copied; for every length from 1 to the depth, so each sequence also ends
 * there, saved and reopened cold. A sequence that diverges is recorded once, and none that extends it is run.
 *
 * <p><b>Every failure point.</b> For each sequence up to a second depth that passes, each storage write and delete
 * Tessera made in it is failed in turn: the sequence is replayed with a {@code FAULT} before the operation that
 * made it. In place of the property's random choice of which write fails.
 *
 * <p><b>Every crash point between operations.</b> After every operation, the stored model is read cold and must be
 * the model as last saved ({@link EquivalenceRun#checkCrashes}). A crash <em>inside</em> a save is not checked here:
 * Tessera's save is not atomic across partitions, so it promises nothing there.
 * {@link EquivalenceRun#checkCrashesInsideSaves} checks it, and measures how often it would tear the model
 * (docs/research/proposal-save-journal.md).
 */
public final class ExhaustiveSequences {

    /** A sequence that diverged: the operations up to the one that did, and the mismatch. */
    public record Failure(EquivalenceRun.Cell cell, List<Op> ops, String message) {

        /** In the regression-case format, its first line the mismatch's. */
        public String regressionCase() {
            String first = message.lines().findFirst().orElse("");
            return "# " + first + "\n" + EquivalenceRun.format(cell, ops);
        }
    }

    /**
     * What an exploration ran: the sequences without a fault, the replays with one, the candidates at the first
     * step, and the sequences that diverged, at most the limit asked for.
     */
    public record Result(long sequences, long faultRuns, int alphabet, List<Failure> failures) {
    }

    /** The objects every candidate is about, by ID, fixed at the start of a sequence; {@code null} where none. */
    record Focus(String branch, String other, String book, String otherBook, String loan) {

        static Focus of(Arm.Monolith monolith) {
            LibraryMetamodel mm = monolith.mm;
            List<EObject> branches = branches(monolith);
            EObject branch = branches.isEmpty() ? null : branches.get(0);
            EObject other = branches.size() < 2 ? null : branches.get(1);
            return new Focus(Arm.idOf(branch), Arm.idOf(other), Arm.idOf(first(mm, branch, mm.books)),
                    Arm.idOf(first(mm, other, mm.books)), Arm.idOf(first(mm, branch, mm.loans)));
        }
    }

    private ExhaustiveSequences() {
    }

    /**
     * Run every sequence of 1 to {@code depth} operations on {@code cell}, and every failure point of those of up
     * to {@code faultDepth}. Stops once {@code maxFailures} sequences have diverged.
     */
    public static Result explore(EquivalenceRun.Cell cell, int depth, int faultDepth, Path work, int maxFailures) {
        return explore(cell, depth, faultDepth, work, maxFailures, 0, 1);
    }

    /**
     * As {@link #explore(EquivalenceRun.Cell, int, int, Path, int)}, but only the sequences of one <em>shard</em>
     * of {@code shards}: those whose first operation is candidate number {@code shard}, {@code shard + shards},
     * and so on. The shards of a cell are disjoint and together are all its sequences, so a deep run can be split
     * over several processes, each short enough to finish.
     */
    public static Result explore(EquivalenceRun.Cell cell, int depth, int faultDepth, Path work, int maxFailures,
                                 int shard, int shards) {
        return explore(cell, depth, faultDepth, 0, work, maxFailures, shard, shards);
    }

    /**
     * As {@link #explore(EquivalenceRun.Cell, int, int, Path, int, int, int)}, and every read Tessera makes in each
     * operation of the sequences of up to {@code readFaultDepth} operations is failed in turn too: the sequence is
     * replayed with a {@code FAULT_READ} before that operation. 0 fails no read.
     */
    public static Result explore(EquivalenceRun.Cell cell, int depth, int faultDepth, int readFaultDepth, Path work,
                                 int maxFailures, int shard, int shards) {
        if (shards < 1 || shard < 0 || shard >= shards) {
            throw new IllegalArgumentException("shard " + shard + " of " + shards);
        }
        List<Failure> failures = new ArrayList<>();
        Set<String> failed = new LinkedHashSet<>(); // the diverging prefixes found, each once
        long sequences = 0;
        long faultRuns = 0;
        int alphabet = 0;
        for (int length = 1; length <= depth && failures.size() < maxFailures; length++) {
            int[] choice = new int[length];
            choice[0] = shard;
            while (failures.size() < maxFailures) {
                int[] counts = new int[length];
                long[] storageOps = new long[length];
                long[] storageReads = new long[length];
                List<Op> ops = new ArrayList<>();
                String message = null;
                boolean pruned = false;
                boolean none = false;
                try (EquivalenceRun run = EquivalenceRun.start(cell, work)) {
                    run.checkCrashes();
                    Focus focus = Focus.of(run.monolith());
                    for (int step = 0; step < length; step++) {
                        List<Op> candidates = candidates(run, focus);
                        counts[step] = candidates.size();
                        if (step == 0) {
                            alphabet = candidates.size();
                            if (choice[0] >= alphabet) {
                                none = true; // fewer first operations than shards: this one has no sequence
                                break;
                            }
                        }
                        Op op = candidates.get(choice[step]);
                        ops.add(op);
                        if (failed.contains(ops.toString())) {
                            pruned = true; // it diverged at its end when it was run at this length: found already
                            break;
                        }
                        long before = run.tessera().storageOps();
                        run.apply(op);
                        storageOps[step] = run.tessera().storageOps() - before;
                        storageReads[step] = run.lastOperationReads();
                    }
                    if (!pruned) {
                        run.finish();
                    }
                } catch (AssertionError mismatch) {
                    message = mismatch.getMessage();
                }
                if (none) {
                    break;
                }
                int last = ops.size() - 1; // the step that diverged, or, if none did, the last
                if (last < 0) {
                    failures.add(new Failure(cell, List.of(), message)); // the model as built already diverges
                    break;
                }
                if (pruned) {
                    // nothing to record: every sequence beyond this step is skipped below
                } else if (message == null) {
                    sequences++;
                    if (length <= faultDepth) {
                        for (int step = 0; step < length && failures.size() < maxFailures; step++) {
                            for (int nth = 1; nth <= storageOps[step] && failures.size() < maxFailures; nth++) {
                                List<Op> faulted = new ArrayList<>(ops.subList(0, step));
                                faulted.add(new Op(Op.Type.FAULT, List.of(Integer.toString(nth))));
                                faulted.addAll(ops.subList(step, length));
                                faultRuns++;
                                String divergence = divergence(cell, faulted, work);
                                if (divergence != null && failed.add(faulted.toString())) {
                                    failures.add(new Failure(cell, faulted, divergence));
                                }
                            }
                        }
                    }
                    if (length <= readFaultDepth) {
                        for (int step = 0; step < length && failures.size() < maxFailures; step++) {
                            for (int nth = 1; nth <= storageReads[step] && failures.size() < maxFailures; nth++) {
                                List<Op> faulted = new ArrayList<>(ops.subList(0, step));
                                faulted.add(new Op(Op.Type.FAULT_READ, List.of(Integer.toString(nth))));
                                faulted.addAll(ops.subList(step, length));
                                faultRuns++;
                                String divergence = divergence(cell, faulted, work);
                                if (divergence != null && failed.add(faulted.toString())) {
                                    failures.add(new Failure(cell, faulted, divergence));
                                }
                            }
                        }
                    }
                } else if (failed.add(ops.toString())) {
                    failures.add(new Failure(cell, List.copyOf(ops), message));
                }
                // The next sequence: the next candidate at the last step run, carrying into the steps before it. A
                // step that diverged takes every sequence beyond it with it.
                int step = last;
                java.util.Arrays.fill(choice, step + 1, length, 0);
                choice[step] += step == 0 ? shards : 1; // the first step, within the shard
                while (step >= 0 && choice[step] >= counts[step]) {
                    choice[step] = 0;
                    step--;
                    if (step >= 0) {
                        choice[step] += step == 0 ? shards : 1;
                    }
                }
                if (step < 0) {
                    break; // every sequence of this length is done
                }
            }
        }
        return new Result(sequences, faultRuns, alphabet, List.copyOf(failures));
    }

    /** As {@link EquivalenceRun#divergence}, with the crash checks on. */
    private static String divergence(EquivalenceRun.Cell cell, List<Op> ops, Path work) {
        try (EquivalenceRun run = EquivalenceRun.start(cell, work)) {
            run.checkCrashes();
            for (Op op : ops) {
                run.apply(op);
            }
            run.finish();
            return null;
        } catch (AssertionError mismatch) {
            return mismatch.getMessage();
        }
    }

    /**
     * The operations to try next, in a fixed order, each valid against the model now: every type, on the focus
     * objects, wherever they are by now. Split or merge, whichever applies to the object. New objects get IDs
     * derived from the step, so a sequence names the same IDs however it was reached.
     */
    static List<Op> candidates(EquivalenceRun run, Focus focus) {
        Arm.Monolith monolith = run.monolith();
        LibraryMetamodel mm = monolith.mm;
        int step = run.ops().size();
        String fresh = "x" + Long.toUnsignedString(run.cell().seed(), 36) + "-" + step;
        EObject branch = byId(monolith, focus.branch());
        EObject other = byId(monolith, focus.other());
        EObject book = byId(monolith, focus.book());
        EObject otherBook = byId(monolith, focus.otherBook());
        EObject loan = byId(monolith, focus.loan());

        List<Op> ops = new ArrayList<>();
        add(ops, Op.Type.SET_ATTRIBUTE, focus.book(), "title", "Title-" + step);
        add(ops, Op.Type.SET_ATTRIBUTE, focus.otherBook(), "title", "Title-" + step);
        add(ops, Op.Type.ADD_BOOK, focus.branch(), fresh + "k", "Book-" + fresh);
        add(ops, Op.Type.REMOVE_BOOK, focus.book());
        add(ops, Op.Type.ADD_LOAN, focus.branch(), fresh + "l", focus.otherBook(),
                Arm.idOf(first(mm, branch, mm.borrowers)));
        add(ops, Op.Type.REMOVE_LOAN, focus.loan());
        add(ops, Op.Type.ADD_BORROWER, focus.branch(), fresh + "r", "First-" + fresh, "Last-" + fresh);
        // Each focus book to the other focus branch, and back once it is there.
        add(ops, Op.Type.MOVE_BOOK, focus.book(), book != null && book.eContainer() == branch ? focus.other() : focus.branch());
        add(ops, Op.Type.MOVE_BOOK, focus.otherBook(),
                otherBook != null && otherBook.eContainer() == other ? focus.branch() : focus.other());
        add(ops, Op.Type.SET_AUTHOR, focus.book(), Arm.idOf(first(mm, other, mm.writers))); // another branch's
        if (branch != null) {
            List<EObject> shared = Op.sharedWriters(mm, monolith.root(), branch);
            add(ops, Op.Type.SET_AUTHOR, focus.book(), shared.isEmpty() ? null : Arm.idOf(shared.get(0)));
        }
        add(ops, Op.Type.SET_LOAN_ITEM, focus.loan(),
                loan != null && loan.eGet(mm.loanItem) == otherBook ? focus.book() : focus.otherBook());
        if (branch != null && mm.many(branch, mm.books).size() >= 2) {
            add(ops, Op.Type.REORDER, focus.branch(), mm.books.getName(), "0",
                    Integer.toString(mm.many(branch, mm.books).size() - 1));
        }
        add(ops, Op.Type.ADD_BRANCH, fresh + "b", "Branch-" + fresh);
        if (branches(monolith).size() >= 3) { // as the property: never down to fewer than two branches
            add(ops, Op.Type.REMOVE_BRANCH, focus.branch());
            add(ops, Op.Type.REMOVE_BRANCH, focus.other());
        }
        add(ops, Op.Type.SAVE);
        add(ops, Op.Type.EVICT_NOW);
        add(ops, Op.Type.REOPEN);
        for (String id : new String[] {focus.book(), focus.branch(), focus.other()}) {
            boolean partition = id != null && run.tessera().rootsPartition(id);
            add(ops, partition ? Op.Type.MERGE : Op.Type.SPLIT, id);
        }
        for (String id : new String[] {focus.book(), focus.branch(), focus.other()}) {
            add(ops, Op.Type.REFRESH, id); // of the partition that holds it: only while nothing is unsaved but a recut
        }
        if (run.cell().access() == EquivalenceRun.Access.EMF_TRANSACTION) {
            add(ops, Op.Type.UNDO);
            add(ops, Op.Type.REDO);
        }
        if (run.otherSessions()) { // the edits another session makes change a partition's content only
            add(ops, Op.Type.OTHER, Op.Type.SET_ATTRIBUTE.name(), focus.book(), "title", "Other-" + step);
            add(ops, Op.Type.OTHER, Op.Type.ADD_BORROWER.name(), focus.branch(), fresh + "o", "First-" + fresh + "o",
                    "Last-" + fresh + "o");
        }
        ops.removeIf(op -> !run.applicable(op));
        return ops;
    }

    /** Add the operation, unless an operand is missing: an object the model no longer has, or never had. */
    private static void add(List<Op> ops, Op.Type type, String... args) {
        for (String arg : args) {
            if (arg == null) {
                return;
            }
        }
        ops.add(new Op(type, List.of(args)));
    }

    /** The model's branches, the writer regions aside, in order. */
    private static List<EObject> branches(Arm.Monolith monolith) {
        LibraryMetamodel mm = monolith.mm;
        List<EObject> branches = new ArrayList<>();
        for (EObject library : mm.many(monolith.root(), mm.branches)) {
            if (!String.valueOf(library.eGet(mm.libraryName)).startsWith(Op.REGION)) {
                branches.add(library);
            }
        }
        return branches;
    }

    private static EObject byId(Arm.Monolith monolith, String id) {
        return id == null ? null : monolith.byId(id);
    }

    private static EObject first(LibraryMetamodel mm, EObject owner, EReference list) {
        return owner == null || mm.many(owner, list).isEmpty() ? null : mm.many(owner, list).get(0);
    }
}
