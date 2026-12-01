// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.stream.Stream;

import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;

/**
 * One equivalence sequence (docs/research/experiment-plan.md, workstream 5): build the same model in every
 * arm, apply the same operations to all of them, and compare canonical dumps every
 * {@value #DUMP_EVERY} operations, and after saving and reopening every arm cold every
 * {@value #REOPEN_EVERY} and at the end (those dumps resolve every reference). It stops at the first
 * divergence. The operations are generated from the
 * monolith's state and recorded, so a sequence can be replayed, and a failing one shrunk.
 */
final class Sequence {

    static final int DUMP_EVERY = 10;
    static final int REOPEN_EVERY = 50;

    /**
     * What a sequence runs on.
     *
     * @param seed          the data seed and the operation seed
     * @param targetObjects the model size
     * @param budget        Tessera's and the hand-split's resident-partition budget, the root counting 1
     * @param staleHandles  keep {@code EObject} handles across operations instead of looking objects up afresh
     * @param handSplit     add the hand-split arm, restricting operations to what it supports
     */
    record Cell(long seed, long targetObjects, HubPolicy hub, int budget, boolean staleHandles, boolean handSplit,
                int ops) {

        String condition() {
            return staleHandles ? "stale-handle" : "fresh-lookup";
        }

        String arms() {
            return handSplit ? "monolith+tessera+hand-split" : "monolith+tessera";
        }

        Set<Op.Type> types() {
            return handSplit ? Op.HAND_SPLIT_TYPES : EnumSet.allOf(Op.Type.class);
        }

        ExtendedLibraryGenerator.Config model() {
            return ExtendedLibraryGenerator.Config.defaults(seed, 1).withHubPolicy(hub, 16).withObjects(targetObjects);
        }
    }

    /** The first place an arm differed from the monolith. */
    record Divergence(int op, String arm, String detail) {
    }

    /** What a sequence did. */
    record Result(Cell cell, long modelObjects, List<Op> ops, int applied, int skipped, int checkpoints,
                  Divergence divergence, long loads, long unloads, int crossPartitionMoves,
                  int crossPartitionAuthorChanges, Map<Op.Type, Integer> coverage, String digest) {
    }

    /** For the harness's own test: an arm skips the operations this rejects. {@code null} in real runs. */
    static BiPredicate<Arm, Op> faultForTesting;

    private Sequence() {
    }

    /** Generate and run {@code cell}'s sequence in {@code work}, which it empties afterwards. */
    static Result run(Cell cell, Path work) {
        return execute(cell, work, null);
    }

    /** Replay recorded {@code ops} on {@code cell}'s model. */
    static Result replay(Cell cell, Path work, List<Op> ops) {
        return execute(cell, work, ops);
    }

    private static Result execute(Cell cell, Path work, List<Op> replay) {
        try {
            Files.createDirectories(work);
            return runIn(cell, work, replay);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            delete(work);
        }
    }

    private static Result runIn(Cell cell, Path work, List<Op> replay) {
        LibraryMetamodel mm = LibraryMetamodel.dynamic();
        ExtendedLibraryGenerator.Config model = cell.model();
        Arm.Monolith monolith = new Arm.Monolith(mm, work.resolve("monolith"), model);
        List<Arm> arms = new ArrayList<>();
        arms.add(monolith);
        Arm.Tessera tessera = new Arm.Tessera(mm, work.resolve("tessera"), model, cell.budget());
        arms.add(tessera);
        if (cell.handSplit()) {
            arms.add(new Arm.HandSplit(mm, work.resolve("hand-split"), model, cell.budget()));
        }

        Random random = new Random(cell.seed() * 0x9E3779B97F4A7C15L + 0xE9);
        String idPrefix = "n" + Long.toUnsignedString(cell.seed(), 36) + "-";
        List<Op> ops = new ArrayList<>();
        Map<Op.Type, Integer> coverage = new EnumMap<>(Op.Type.class);
        MessageDigest digest = sha256();
        int applied = 0;
        int skipped = 0;
        int checkpoints = 0;
        int moves = 0;
        int authors = 0;
        int total = replay == null ? cell.ops() : replay.size();
        Divergence divergence = null;

        for (int i = 0; i < total && divergence == null; i++) {
            Op op = replay == null ? generate(monolith, random, cell.types(), idPrefix + i) : replay.get(i);
            ops.add(op);
            if (!applicable(monolith, op)) {
                skipped++;
                continue;
            }
            List<Op.Clear> clears = op.type() == Op.Type.REMOVE_BOOK || op.type() == Op.Type.REMOVE_LOAN
                    || op.type() == Op.Type.REMOVE_BRANCH ? Op.clearsFor(monolith, op.args().get(0)) : List.of();
            Map<String, List<String>> paths = paths(monolith, op, clears);
            if (op.type() == Op.Type.MOVE_BOOK && !paths.get(op.args().get(0)).get(0).equals(op.args().get(1))) {
                moves++;
            }
            if (op.type() == Op.Type.SET_AUTHOR
                    && !paths.get(op.args().get(0)).get(0).equals(paths.get(op.args().get(1)).get(0))) {
                authors++;
            }
            for (Arm arm : arms) {
                if (faultForTesting != null && arm != monolith && faultForTesting.test(arm, op)) {
                    continue;
                }
                try {
                    op.apply(arm, paths, clears, cell.staleHandles() && arm != monolith);
                } catch (RuntimeException e) {
                    if (arm == monolith) {
                        throw new IllegalStateException("harness error: the reference arm failed op " + (i + 1) + ": " + op, e);
                    }
                    divergence = new Divergence(i + 1, arm.name, "exception: " + describe(e));
                    break;
                }
            }
            applied++;
            coverage.merge(op.type(), 1, Integer::sum);
            if (divergence == null && (i + 1) % DUMP_EVERY == 0) {
                checkpoints++;
                divergence = compare(arms, i + 1, digest, false);
            }
            if (divergence == null && (i + 1) % REOPEN_EVERY == 0) {
                divergence = reopenAll(arms, i + 1);
                if (divergence == null) {
                    checkpoints++;
                    divergence = compare(arms, i + 1, digest, true); // cold from disk: every href must resolve
                }
            }
        }
        if (divergence == null) { // every sequence ends saved, reopened cold, with every reference resolving
            divergence = reopenAll(arms, total);
            if (divergence == null) {
                checkpoints++;
                divergence = compare(arms, total, digest, true);
            }
        }
        long objects = monolith.root().eAllContents().hasNext() ? countObjects(monolith.root()) : 1;
        return new Result(cell, objects, ops, applied, skipped, checkpoints, divergence, tessera.loads(),
                tessera.unloads(), moves, authors, coverage, HexFormat.of().formatHex(digest.digest()));
    }

    private static Op generate(Arm.Monolith monolith, Random random, Set<Op.Type> types, String newId) {
        for (int attempt = 0; attempt < 50; attempt++) {
            Op op = Op.generate(monolith, random, types, newId);
            if (op != null) {
                return op;
            }
        }
        return new Op(Op.Type.SAVE, List.of());
    }

    /** Whether every object the operation names exists in the monolith, and none it creates does. */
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
            if (book.eContainer() == monolith.byId(op.args().get(1))
                    || monolith.byId(op.args().get(1)).eClass() != monolith.mm.library) {
                return false;
            }
        }
        return op.type() != Op.Type.REORDER || reorderable(monolith, op);
    }

    private static boolean reorderable(Arm.Monolith monolith, Op op) {
        EObject owner = monolith.byId(op.args().get(0));
        int size = ((List<?>) owner.eGet(owner.eClass().getEStructuralFeature(op.args().get(1)))).size();
        return Integer.parseInt(op.args().get(2)) < size && Integer.parseInt(op.args().get(3)) < size;
    }

    /** Every ID the operation will look up, with its containment path from the root, read off the monolith. */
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

    private static Divergence compare(List<Arm> arms, int op, MessageDigest digest, boolean resolve) {
        List<String> expected = Dump.of(arms.get(0).root(), resolve); // the monolith has no budget
        for (String line : expected) {
            digest.update(line.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) '\n');
        }
        for (Arm arm : arms.subList(1, arms.size())) {
            String difference;
            try {
                List<String> actual = resolve ? arm.unbounded(() -> Dump.of(arm.root(), true)) : Dump.of(arm.root(), false);
                difference = Dump.firstDifference(expected, actual);
            } catch (RuntimeException e) {
                difference = "exception while dumping: " + describe(e);
            }
            if (difference != null) {
                return new Divergence(op, arm.name, difference);
            }
        }
        return null;
    }

    /** Save and reopen every arm; an arm that throws has diverged (the monolith throwing is a harness error). */
    private static Divergence reopenAll(List<Arm> arms, int op) {
        for (Arm arm : arms) {
            try {
                arm.reopen();
            } catch (RuntimeException e) {
                if (arm == arms.get(0)) {
                    throw new IllegalStateException("harness error: the reference arm failed to reopen", e);
                }
                return new Divergence(op, arm.name, "exception on save and reopen: " + describe(e));
            }
        }
        return null;
    }

    /** An exception and the top of its stack, and its root cause's: enough to file it. */
    static String describe(Throwable e) {
        StringBuilder text = new StringBuilder(e.toString());
        Throwable cause = e;
        for (int depth = 0; cause != null && depth < 3; depth++, cause = cause.getCause()) {
            if (cause != e) {
                text.append("\n  caused by ").append(cause);
            }
            StackTraceElement[] stack = cause.getStackTrace();
            for (int i = 0; i < Math.min(stack.length, 8); i++) {
                text.append("\n    at ").append(stack[i]);
            }
        }
        return text.toString();
    }

    private static long countObjects(EObject root) {
        long n = 1;
        for (var it = root.eAllContents(); it.hasNext(); it.next()) {
            n++;
        }
        return n;
    }

    // --- shrinking ---------------------------------------------------------------------------------------

    /**
     * The smallest sub-sequence of {@code ops} that still diverges, by delta debugging (ddmin): try halves,
     * then quarters, and so on, keeping any part, or complement, that still fails. Operations whose objects
     * no longer exist are skipped on replay, so every sub-sequence is runnable.
     */
    static List<Op> shrink(Cell cell, Path work, List<Op> ops) {
        List<Op> failing = new ArrayList<>(ops);
        int parts = 2;
        while (failing.size() >= 2) {
            int chunk = (int) Math.ceil(failing.size() / (double) parts);
            boolean reduced = false;
            for (int start = 0; start < failing.size() && !reduced; start += chunk) {
                List<Op> part = failing.subList(start, Math.min(failing.size(), start + chunk));
                List<Op> complement = new ArrayList<>(failing.subList(0, start));
                complement.addAll(failing.subList(Math.min(failing.size(), start + chunk), failing.size()));
                if (diverges(cell, work, part)) {
                    failing = new ArrayList<>(part);
                    parts = 2;
                    reduced = true;
                } else if (parts > 2 && diverges(cell, work, complement)) {
                    failing = complement;
                    parts = Math.max(parts - 1, 2);
                    reduced = true;
                }
            }
            if (!reduced) {
                if (parts >= failing.size()) {
                    break;
                }
                parts = Math.min(parts * 2, failing.size());
            }
        }
        return failing;
    }

    private static boolean diverges(Cell cell, Path work, List<Op> ops) {
        try {
            return replay(cell, work, ops).divergence() != null;
        } catch (IllegalStateException harnessError) {
            return false; // a sub-sequence the reference arm cannot run is not a reproduction
        }
    }

    // --- plumbing ----------------------------------------------------------------------------------------

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static void delete(Path directory) {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(directory)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
