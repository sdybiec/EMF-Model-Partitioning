// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Semaphore;
import java.util.concurrent.locks.ReentrantLock;

import org.eclipse.emf.common.notify.Adapter;
import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.Notifier;
import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;

/**
 * Runs the threads of a {@link ConcurrentRun} one at a time, switching only at yield points, so that a schedule can be
 * recorded, replayed and reduced (docs/research/proposal-thread-contract.md, option 3).
 *
 * <p>A thread yields where the harness can see it act:
 * <ul>
 *   <li>at the start of each operation, and at each step of a lookup (the arm's {@code root()} and {@code hold});</li>
 *   <li>before taking, and after releasing, the manager's structural lock, which the scheduler replaces with its own
 *       ({@link #install});</li>
 *   <li>when a partition file is opened, at each chunk read or written, at its close, and at a delete.</li>
 * </ul>
 *
 * <p>At each yield the running thread may hand over to another: at random with {@link #random}, or at the switches
 * a {@link #replay} lists. A switch is named by the yielding thread and its own count of yields, which does not shift
 * when another thread's path changes, so a schedule can be reduced by dropping switches.
 *
 * <p>A thread that finds the structural lock taken hands over to the next thread that can run, and runs again once
 * the lock is released: that is forced, not a choice. A thread that blocks elsewhere without yielding (on a monitor
 * another thread holds while it waits for its turn) is found by a watchdog, which hands over too. Such a handover
 * depends on timing, so a run that needed one is not exactly replayable: {@link #handovers} lists them.
 */
final class Scheduler {

    /** A switch: thread {@code from}, at its own yield number {@code at}, labelled {@code label}, ran {@code to}. */
    record Switch(int from, int at, int to, String label) {
        @Override
        public String toString() {
            return "thread " + from + " at its yield " + at + " (" + label + ") -> thread " + to;
        }
    }

    private final int threads;
    private final Random random;
    private final double switchChance;
    private final List<Switch> replay;
    private final Semaphore[] turn;
    private final boolean[] done;
    private final boolean[] parked;
    private final boolean[] preempted;
    private final Object[] blockedOn;
    private final int[] local;
    private final Thread[] owners;
    private final ThreadLocal<Integer> index = new ThreadLocal<>();
    private final List<Switch> switches = new ArrayList<>();
    private final List<String> handovers = new ArrayList<>();
    private final List<String> trace = new ArrayList<>();
    private final Map<String, Integer> prefixes = new java.util.LinkedHashMap<>();
    private final boolean tracing;
    private int yields;
    private int running;
    private volatile boolean stopped;
    private Thread watchdog;
    private String deadlock;

    private Scheduler(int threads, Random random, double switchChance, List<Switch> replay, boolean tracing) {
        this.threads = threads;
        this.random = random;
        this.switchChance = switchChance;
        this.replay = replay;
        this.tracing = tracing;
        this.turn = new Semaphore[threads];
        this.done = new boolean[threads];
        this.parked = new boolean[threads];
        this.preempted = new boolean[threads];
        this.blockedOn = new Object[threads];
        this.local = new int[threads];
        this.owners = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            turn[t] = new Semaphore(0);
        }
        turn[0].release(); // thread 0 runs first
    }

    /** Switch at each yield with {@code switchChance}, to a thread drawn from {@code seed}. */
    static Scheduler random(int threads, long seed, double switchChance) {
        return new Scheduler(threads, new Random(seed), switchChance, null, false);
    }

    /** Switch exactly at {@code schedule}'s switches; with {@code tracing}, keep every yield's label. */
    static Scheduler replay(int threads, List<Switch> schedule, boolean tracing) {
        return new Scheduler(threads, new Random(0), 0, List.copyOf(schedule), tracing);
    }

    // ---- what the run calls ---------------------------------------------------------------------------------------

    /** Thread {@code t} starts: it waits for its turn. */
    void begin(int t) {
        index.set(t);
        synchronized (this) {
            owners[t] = Thread.currentThread();
            parked[t] = true;
        }
        park(t);
    }

    /** Thread {@code t} is done: the next thread that can run, runs. */
    void finish(int t) {
        synchronized (this) {
            done[t] = true;
            blockedOn[t] = null;
            if (running == t) {
                handOn(t);
            }
        }
    }

    /** Replace {@code manager}'s structural lock, and put a yielding file handler first. */
    void install(DefaultPartitionManager manager) {
        try {
            Field field = DefaultPartitionManager.class.getDeclaredField("structuralLock");
            field.setAccessible(true);
            field.set(manager, new Lock());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot replace the structural lock", e);
        }
        manager.resourceSet().getURIConverter().getURIHandlers().add(0, new Files());
        if (tracing) {
            manager.resourceSet().eAdapters().add(new AdapterImpl() {
                @Override
                public void notifyChanged(Notification n) {
                    if (n.getFeatureID(ResourceSet.class) == ResourceSet.RESOURCE_SET__RESOURCES) {
                        watch(n.getNewValue());
                    }
                }
            });
            manager.resourceSet().getResources().forEach(this::watch);
        }
        watchdog = new Thread(this::watch, "scheduler-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    /** Partition files whose names start with {@code prefix} belong to thread {@code t}'s model. */
    synchronized void own(String prefix, int t) {
        prefixes.put(prefix, t);
    }

    /** The thread whose model the partition file {@code name} belongs to; -1 if none's. */
    synchronized int ownerOf(String name) {
        for (Map.Entry<String, Integer> e : prefixes.entrySet()) {
            if (name.startsWith(e.getKey())) {
                return e.getValue();
            }
        }
        return -1;
    }

    /** Add {@code text} to the trace, as the calling thread's (or {@code m}, the main thread's), without yielding. */
    synchronized void note(String text) {
        if (tracing) {
            Integer t = index.get();
            trace.add((t == null ? "m" : t.toString()) + "! " + text);
        }
    }

    private final Adapter loads = new AdapterImpl() {
        @Override
        public void notifyChanged(Notification n) {
            if (n.getNotifier() instanceof Resource r && n.getFeatureID(Resource.class) == Resource.RESOURCE__IS_LOADED
                    && n.getOldBooleanValue() != n.getNewBooleanValue()) {
                note((n.getNewBooleanValue() ? "loaded " : "unloaded ") + r.getURI().lastSegment());
            }
        }
    };

    private void watch(Object value) {
        if (value instanceof Notifier resource && !resource.eAdapters().contains(loads)) {
            resource.eAdapters().add(loads);
        } else if (value instanceof Iterable<?> many) {
            many.forEach(this::watch);
        }
    }

    /** Let every thread run freely, so the run can end: after a deadlock, or once the run is over. */
    void stop() {
        synchronized (this) {
            stopped = true;
            for (Semaphore s : turn) {
                s.release(1_000_000);
            }
        }
        if (watchdog != null) {
            watchdog.interrupt();
        }
    }

    synchronized List<Switch> switches() {
        return new ArrayList<>(switches);
    }

    synchronized List<String> handovers() {
        return new ArrayList<>(handovers);
    }

    synchronized List<String> trace() {
        return new ArrayList<>(trace);
    }

    synchronized int yields() {
        return yields;
    }

    /** Why the threads could not go on, if they could not; else {@code null}. */
    synchronized String deadlock() {
        return deadlock;
    }

    // ---- yield points ---------------------------------------------------------------------------------------------

    /** A yield point of the calling thread; a no-op on a thread this scheduler does not run. */
    void yield(String label) {
        Integer boxed = index.get();
        if (boxed == null || stopped) {
            return;
        }
        int t = boxed;
        synchronized (this) {
            int at = local[t]++;
            yields++;
            if (tracing) {
                trace.add(t + "." + at + " " + label);
            }
            if (preempted[t] || running != t) {
                preempted[t] = false; // the watchdog ran another while this one was blocked: wait to be run again
            } else {
                int next = choose(t, at);
                if (next == t) {
                    return;
                }
                switches.add(new Switch(t, at, next, label));
                run(next);
            }
            parked[t] = true;
        }
        park(t);
    }

    /** Thread {@code t} found {@code lock} taken: it hands over, and runs again once the lock is released. */
    private void blockOn(Object lock) {
        int t = index.get();
        synchronized (this) {
            preempted[t] = false;
            blockedOn[t] = lock;
            if (running == t) {
                handOn(t);
            }
            parked[t] = true;
        }
        park(t);
    }

    /** {@code lock} was released: the threads waiting for it may run again. */
    private synchronized void released(Object lock) {
        for (int o = 0; o < threads; o++) {
            if (blockedOn[o] == lock) {
                blockedOn[o] = null;
            }
        }
    }

    private boolean scheduled() {
        return index.get() != null && !stopped;
    }

    // ---- choosing -------------------------------------------------------------------------------------------------

    private boolean canRun(int o) {
        return !done[o] && blockedOn[o] == null && !preempted[o];
    }

    private int choose(int t, int at) {
        if (replay != null) {
            for (Switch s : replay) {
                if (s.from() == t && s.at() == at) {
                    return canRun(s.to()) ? s.to() : t;
                }
            }
            return t;
        }
        if (random.nextDouble() >= switchChance) {
            return t;
        }
        List<Integer> others = new ArrayList<>();
        for (int o = 0; o < threads; o++) {
            if (o != t && canRun(o)) {
                others.add(o);
            }
        }
        return others.isEmpty() ? t : others.get(random.nextInt(others.size()));
    }

    /** {@code t} cannot go on: the next thread after it that can run, runs. Callers hold the monitor. */
    private void handOn(int t) {
        for (int i = 1; i <= threads; i++) {
            int o = (t + i) % threads;
            if (canRun(o) && o != t) {
                run(o);
                return;
            }
        }
        boolean anyLeft = false;
        for (int o = 0; o < threads; o++) {
            anyLeft |= !done[o];
        }
        if (anyLeft) {
            deadlock = "no thread can run: blocked on " + java.util.Arrays.toString(blockedOn);
            stopped = true;
            for (Semaphore s : turn) {
                s.release(1_000_000);
            }
        }
    }

    /** Give the turn to {@code o}. Callers hold the monitor. */
    private void run(int o) {
        running = o;
        turn[o].release();
    }

    private void park(int t) {
        turn[t].acquireUninterruptibly();
        synchronized (this) {
            parked[t] = false;
        }
    }

    // ---- the watchdog ---------------------------------------------------------------------------------------------

    /** Hand over when the running thread has been blocked outside the scheduler for two looks in a row. */
    private void watch() {
        int seenYields = -1;
        int seenRunning = -1;
        try {
            while (!stopped) {
                Thread.sleep(25);
                synchronized (this) {
                    int r = running;
                    Thread owner = owners[r];
                    boolean blocked = owner != null && !done[r] && !parked[r] && isBlocked(owner.getState());
                    if (!blocked) {
                        seenYields = -1;
                        continue;
                    }
                    if (seenYields != yields || seenRunning != r) {
                        seenYields = yields;
                        seenRunning = r;
                        continue; // look again: it may be on its way to a yield
                    }
                    preempted[r] = true;
                    for (int i = 1; i < threads; i++) {
                        int o = (r + i) % threads;
                        if (canRun(o)) {
                            handovers.add("after " + yields + " yields: thread " + r + " blocked ("
                                    + owner.getState() + " in " + where(owner) + ") -> thread " + o);
                            run(o);
                            break;
                        }
                    }
                    seenYields = -1;
                }
            }
        } catch (InterruptedException e) {
            // stopped
        }
    }

    private static boolean isBlocked(Thread.State state) {
        return state == Thread.State.BLOCKED || state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING;
    }

    private static String where(Thread thread) {
        for (StackTraceElement frame : thread.getStackTrace()) {
            if (frame.getClassName().startsWith("com.humanfactor")) {
                return frame.getClassName().substring(frame.getClassName().lastIndexOf('.') + 1) + "."
                        + frame.getMethodName() + ":" + frame.getLineNumber();
            }
        }
        return "?";
    }

    // ---- the instruments ------------------------------------------------------------------------------------------

    /** The structural lock, made a yield point: a thread that finds it taken hands over instead of blocking. */
    private final class Lock extends ReentrantLock {
        private static final long serialVersionUID = 1L;

        @Override
        public void lock() {
            if (!scheduled()) {
                super.lock();
                return;
            }
            if (!isHeldByCurrentThread()) {
                Scheduler.this.yield("lock");
            }
            while (!tryLock()) {
                if (!scheduled()) {
                    super.lock();
                    return;
                }
                blockOn(this);
            }
        }

        @Override
        public void unlock() {
            super.unlock();
            if (scheduled() && !isHeldByCurrentThread()) {
                released(this);
                Scheduler.this.yield("unlock");
            }
        }
    }

    /** Local files, read and written as EMF does, with a yield at open, every 512 bytes, close and delete. */
    private final class Files extends FileURIHandlerImpl {
        private static final int CHUNK = 512;

        @Override
        public InputStream createInputStream(URI uri, Map<?, ?> options) throws IOException {
            String name = uri.lastSegment();
            Scheduler.this.yield("open read " + name);
            return new FilterInputStream(super.createInputStream(uri, options)) {
                private int sinceYield;

                @Override
                public int read() throws IOException {
                    count(1);
                    return super.read();
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    int n = super.read(b, off, Math.min(len, CHUNK));
                    count(Math.max(n, 0));
                    return n;
                }

                private void count(int n) {
                    sinceYield += n;
                    if (sinceYield >= CHUNK) {
                        sinceYield = 0;
                        Scheduler.this.yield("read " + name);
                    }
                }

                @Override
                public void close() throws IOException {
                    super.close();
                    Scheduler.this.yield("close read " + name);
                }
            };
        }

        @Override
        public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
            String name = uri.lastSegment();
            Scheduler.this.yield("open write " + name);
            OutputStream file = super.createOutputStream(uri, options);
            return new FilterOutputStream(file) {
                private int sinceYield;
                private long written;

                @Override
                public void write(int b) throws IOException {
                    file.write(b);
                    count(1);
                }

                @Override
                public void write(byte[] b, int off, int len) throws IOException {
                    for (int at = off; at < off + len; at += CHUNK) {
                        int n = Math.min(CHUNK, off + len - at);
                        file.write(b, at, n);
                        count(n);
                    }
                }

                private void count(int n) {
                    sinceYield += n;
                    written += n;
                    if (sinceYield >= CHUNK) {
                        sinceYield = 0;
                        Scheduler.this.yield("write " + name);
                    }
                }

                @Override
                public void close() throws IOException {
                    super.close();
                    note("wrote " + name + " (" + written + " bytes)");
                    Scheduler.this.yield("close write " + name);
                }
            };
        }

        @Override
        public void delete(URI uri, Map<?, ?> options) throws IOException {
            Scheduler.this.yield("delete " + uri.lastSegment());
            super.delete(uri, options);
        }
    }
}
