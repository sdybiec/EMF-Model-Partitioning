// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The concurrent equivalence property ({@link ConcurrentRun}; docs/research/proposal-thread-contract.md, section 5).
 *
 * <p>{@link #threadsInOperationsKeepEveryModel} runs in every build: several threads share a manager, each step in
 * {@code manager.operation()}, which is exclusive (docs/adr/0013-one-thread-at-a-time.md). {@link #explore} runs
 * {@code concurrent.runs} runs (default 0) in mode {@code concurrent.mode} and prints what they find: runs
 * {@code AS_PROMISED}, outside operations, fail, as the contract expects. {@link #scheduled} runs them one thread at
 * a time under a {@link Scheduler}, and reduces each failing schedule to the fewest switches that still fail the same
 * way.
 */
class ConcurrentEquivalenceTest {

    @TempDir
    Path tmp;

    @Test
    void threadsInOperationsKeepEveryModel() throws Exception {
        List<String> failed = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            ConcurrentRun.Config config = new ConcurrentRun.Config(3, 66, 4, 30, 1 + i, ConcurrentRun.Mode.IN_OPERATIONS);
            ConcurrentRun.Result result = ConcurrentRun.run(config, Files.createDirectories(tmp.resolve("run-" + i)));
            if (!result.passed()) {
                failed.add(result.report());
            }
        }
        assertTrue(failed.isEmpty(), String.join("\n", failed));
    }

    @Test
    void explore() throws Exception {
        int runs = Integer.getInteger("concurrent.runs", 0);
        ConcurrentRun.Mode mode = ConcurrentRun.Mode.valueOf(System.getProperty("concurrent.mode", "AS_PROMISED"));
        int threads = Integer.getInteger("concurrent.threads", 3);
        int ops = Integer.getInteger("concurrent.ops", 30);
        int budget = Integer.getInteger("concurrent.budget", 4);
        long firstSeed = Long.getLong("concurrent.seed", 1);
        List<String> failed = new ArrayList<>();
        for (int i = 0; i < runs; i++) {
            ConcurrentRun.Config config = new ConcurrentRun.Config(threads, 66, budget, ops, firstSeed + i, mode);
            Path dir = Files.createDirectories(tmp.resolve("run-" + i));
            ConcurrentRun.Result result = ConcurrentRun.run(config, dir);
            if (!result.passed()) {
                failed.add(result.report());
                System.out.println("CONCURRENT FAIL " + result.report());
            }
        }
        System.out.println("concurrent: " + runs + " runs, " + failed.size() + " failed, mode " + mode);
    }

    /**
     * {@code concurrent.runs} runs (default 0) under a random {@link Scheduler} switching at a yield with chance
     * {@code concurrent.chance}. A failing run is replayed to check it fails the same way again, then its schedule
     * is reduced: each switch dropped in turn, kept out if the run still fails the same way. The reduced schedule is
     * replayed once more with every yield traced, and printed.
     */
    @Test
    void scheduled() throws Exception {
        int runs = Integer.getInteger("concurrent.runs", 0);
        ConcurrentRun.Mode mode = ConcurrentRun.Mode.valueOf(System.getProperty("concurrent.mode", "AS_PROMISED"));
        int threads = Integer.getInteger("concurrent.threads", 3);
        int ops = Integer.getInteger("concurrent.ops", 30);
        int budget = Integer.getInteger("concurrent.budget", 4);
        long firstSeed = Long.getLong("concurrent.seed", 1);
        double chance = Double.parseDouble(System.getProperty("concurrent.chance", "0.02"));
        boolean reduce = !Boolean.getBoolean("concurrent.noReduce");
        int failed = 0;
        int counter = 0;
        for (int i = 0; i < runs; i++) {
            ConcurrentRun.Config config = new ConcurrentRun.Config(threads, 66, budget, ops, firstSeed + i, mode);
            Scheduler scheduler = Scheduler.random(threads, config.seed(), chance);
            ConcurrentRun.Result result = ConcurrentRun.run(config, Files.createDirectories(tmp.resolve("r" + counter++)),
                    scheduler);
            System.out.println("SCHEDULED seed " + config.seed() + ": " + scheduler.yields() + " yields, "
                    + scheduler.switches().size() + " switches, " + scheduler.handovers().size() + " handovers: "
                    + (result.passed() ? "passed" : kind(result.failure())));
            if (result.passed()) {
                continue;
            }
            failed++;
            String kind = kind(result.failure());
            List<Scheduler.Switch> schedule = scheduler.switches();
            int same = 0;
            for (int k = 0; k < 3; k++) {
                Scheduler again = Scheduler.replay(threads, schedule, false);
                ConcurrentRun.Result replayed = ConcurrentRun.run(config,
                        Files.createDirectories(tmp.resolve("r" + counter++)), again);
                same += !replayed.passed() && kind(replayed.failure()).equals(kind) ? 1 : 0;
            }
            System.out.println("  replayed 3 times, " + same + " failed the same way");
            if (same == 0 || !reduce) {
                System.out.println("SCHEDULED FAIL " + result.report() + "  schedule: " + schedule);
                continue;
            }
            for (boolean dropped = true; dropped; ) { // until no single switch can go
                dropped = false;
                for (int s = schedule.size() - 1; s >= 0; s--) {
                    List<Scheduler.Switch> fewer = new ArrayList<>(schedule);
                    fewer.remove(s);
                    Scheduler trial = Scheduler.replay(threads, fewer, false);
                    ConcurrentRun.Result tried = ConcurrentRun.run(config,
                            Files.createDirectories(tmp.resolve("r" + counter++)), trial);
                    if (!tried.passed() && kind(tried.failure()).equals(kind) && trial.handovers().isEmpty()) {
                        schedule = fewer;
                        dropped = true;
                    }
                }
            }
            Scheduler traced = Scheduler.replay(threads, schedule, true);
            ConcurrentRun.Result last = ConcurrentRun.run(config, Files.createDirectories(tmp.resolve("r" + counter++)),
                    traced);
            StringBuilder out = new StringBuilder("SCHEDULED FAIL seed " + config.seed() + ", reduced to "
                    + schedule.size() + " switches" + (traced.handovers().isEmpty() ? "" : ", handovers "
                    + traced.handovers()) + "\n" + (last.passed() ? "  (the traced replay passed)\n" : "")
                    + last.report());
            schedule.forEach(sw -> out.append("  switch: ").append(sw).append('\n'));
            List<String> causes = attribute(traced.trace(), traced, failingThread(last.failure()));
            System.out.println("ATTRIBUTED seed " + config.seed() + " " + kind + " (" + schedule.size() + " switches): "
                    + causes.stream().flatMap(c -> java.util.Arrays.stream(c.substring(0, c.indexOf(':')).split(" ")))
                            .distinct().sorted().toList());
            causes.forEach(c -> out.append("  cause: ").append(c).append('\n'));
            out.append("  trace (").append(traced.trace().size()).append(" yields), around each switch:\n");
            List<String> trace = traced.trace();
            for (Scheduler.Switch sw : schedule) {
                String mark = sw.from() + "." + sw.at() + " ";
                for (int y = 0; y < trace.size(); y++) {
                    if (trace.get(y).startsWith(mark)) {
                        for (int z = Math.max(0, y - 8); z < Math.min(trace.size(), y + 40); z++) {
                            out.append(z == y ? "  >> " : "     ").append(trace.get(z)).append('\n');
                        }
                        out.append("     ...\n");
                    }
                }
            }
            if (Boolean.getBoolean("concurrent.fullTrace")) {
                trace.forEach(line -> out.append("     ").append(line).append('\n'));
            }
            System.out.println(out);
        }
        System.out.println("scheduled: " + runs + " runs, " + failed + " failed, mode " + mode + ", chance " + chance);
    }

    private static final Pattern THREW = Pattern.compile("^thread (\\d+) threw");

    /** The thread whose exception {@code failure} reports; -1 if it is a failure after the run. */
    static int failingThread(String failure) {
        Matcher m = THREW.matcher(failure == null ? "" : failure);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    /**
     * What other threads did to a thread's model while it was suspended, from a traced replay: one line for each time
     * {@code failing} (or, when the failure came after the run, {@code failing} -1, any thread) was suspended and
     * another thread touched its model. Each line is tagged with the faults of the proposal's section 3 it fits:
     * <ul>
     *   <li>F1: another thread's operation ended, and the pass that followed wrote, deleted or unloaded a partition
     *       of this thread's model (inside operations only);</li>
     *   <li>F2: another thread's save wrote or deleted a partition file of this thread's model;</li>
     *   <li>F3: another thread unloaded a partition of this thread's model;</li>
     *   <li>F4: this thread was suspended part way through loading a partition (its file opened, the resource not yet
     *       loaded), and another thread loaded or unloaded partitions in the shared resource set;</li>
     *   <li>L: another thread loaded a partition of this thread's model;</li>
     *   <li>S: this thread started an operation while another was inside a load: from opening a partition file to
     *       releasing the lock after registering it. A load suspends the manager's one change source, so this
     *       thread's edits went unrecorded.</li>
     * </ul>
     */
    static List<String> attribute(List<String> trace, Scheduler scheduler, int failing) {
        List<String> causes = new ArrayList<>();
        java.util.Map<Integer, String> last = new java.util.HashMap<>();
        java.util.Map<Integer, String> loading = new java.util.HashMap<>(); // the .xmi a thread has open for reading
        java.util.Set<Integer> threw = new java.util.HashSet<>();
        java.util.Map<Integer, java.util.Set<String>> seen = new java.util.HashMap<>(); // what touched it, this suspension
        java.util.Set<Integer> inLoad = new java.util.TreeSet<>(); // from opening an .xmi to the unlock after registering
        java.util.Set<Integer> registering = new java.util.HashSet<>();
        java.util.Set<String> silenced = new java.util.LinkedHashSet<>();
        java.util.Set<Integer> closing = new java.util.HashSet<>(); // between an operation's end and the next one
        for (String entry : trace) {
            int space = entry.indexOf(' ');
            String who = entry.substring(0, space);
            String what = entry.substring(space + 1);
            boolean note = who.endsWith("!");
            String thread = note ? who.substring(0, who.length() - 1) : who.substring(0, who.indexOf('.'));
            if (thread.equals("m")) {
                continue;
            }
            int t = Integer.parseInt(thread);
            if (note && what.equals("closing operation")) {
                closing.add(t);
                continue;
            }
            if (!note && what.startsWith("op ")) {
                closing.remove(t);
            }
            if (note && what.startsWith("threw")) {
                threw.add(t);
                continue;
            }
            // t acts: if it was suspended, report what touched it meanwhile
            java.util.Set<String> touched = seen.remove(t);
            if (touched != null && !touched.isEmpty()) {
                causes.add(String.join(" ", new java.util.TreeSet<>(touched.stream().map(x -> x.substring(0, 2).trim())
                        .toList())) + ": thread " + t + " suspended at '" + last.get(t) + "'"
                        + (loading.containsKey(t) ? " (loading " + loading.get(t) + ")" : "") + "; meanwhile " + touched);
            }
            if (!note) {
                last.put(t, what);
            }
            if (!note && what.startsWith("op ") && (failing < 0 || t == failing)) {
                java.util.Set<Integer> others = new java.util.TreeSet<>(inLoad);
                others.remove(t);
                if (!others.isEmpty()) {
                    silenced.add("S: thread " + t + " started '" + what + "' while threads " + others
                            + " were inside a load, so the change source was suspended");
                }
            }
            if (what.startsWith("open read ") && what.endsWith(".xmi")) {
                inLoad.add(t);
            } else if (note && what.startsWith("loaded ")) {
                registering.add(t);
            } else if (!note && what.equals("unlock") && registering.remove(t)) {
                inLoad.remove(t);
            }
            if (what.startsWith("open read ") && what.endsWith(".xmi")) {
                loading.put(t, what.substring("open read ".length()));
            } else if (note && what.startsWith("loaded ") && what.substring(7).equals(loading.get(t))) {
                loading.remove(t);
            }
            String file = what.replaceFirst("^(open write|delete|unloaded|loaded) ", "");
            if (file.equals(what) || !file.endsWith(".xmi")) {
                continue;
            }
            int owner = scheduler.ownerOf(file);
            String verb = what.substring(0, what.length() - file.length() - 1);
            for (int v : last.keySet()) {
                if (v == t || threw.contains(v) || failing >= 0 && v != failing) {
                    continue;
                }
                java.util.Set<String> into = seen.computeIfAbsent(v, k -> new java.util.LinkedHashSet<>());
                if (owner == v && closing.contains(t) && !verb.equals("loaded")) {
                    into.add("F1 " + verb.replace("open ", "") + " " + file + " by " + t + "'s pass");
                } else if (owner == v && (verb.equals("open write") || verb.equals("delete"))) {
                    into.add("F2 " + verb.replace("open ", "") + " " + file + " by " + t);
                } else if (owner == v && verb.equals("unloaded")) {
                    into.add("F3 unloaded " + file + " by " + t);
                } else if (owner == v && verb.equals("loaded")) {
                    into.add("L  loaded " + file + " by " + t);
                }
                if (loading.containsKey(v) && (verb.equals("loaded") || verb.equals("unloaded"))) {
                    into.add("F4 " + verb + " " + file + " by " + t);
                }
            }
        }
        if (!silenced.isEmpty()) {
            List<String> first = new ArrayList<>(silenced);
            causes.add(first.get(0) + (first.size() > 1 ? " (and " + (first.size() - 1) + " more operations)" : ""));
        }
        return causes;
    }

    private static final Pattern THROWABLE = Pattern.compile("([A-Za-z]+(?:Exception|Error))");

    /** What kind of failure {@code failure} is: the first exception it names, or what it says before the first colon. */
    static String kind(String failure) {
        String first = failure.lines().findFirst().orElse("");
        Matcher m = THROWABLE.matcher(first);
        if (m.find()) {
            return m.group(1);
        }
        int colon = first.indexOf(':');
        return (colon < 0 ? first : first.substring(0, colon)).replaceAll("[0-9]+", "#");
    }
}
