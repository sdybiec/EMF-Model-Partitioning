// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.Notifier;
import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;

/**
 * How far over its budget Tessera would go if eviction ran only between operations (docs/research/design-review.md,
 * the safe-point decision). Runs the equivalence property's random sequences twice per cell: as Tessera is, with
 * eviction passes inside operations, and with eviction suspended for each edit and run once it is done. Records,
 * per edit, the most partitions loaded at once, counted from outside Tessera by the partition resources' load and
 * unload notifications. Also checks that each sequence still passes the property's comparisons and invariants with
 * eviction between operations only.
 *
 * <p>Edits only: the checkpoints compare the arms by walking the whole model, which in one operation would hold the
 * whole model under either design. Arguments: the output CSV, then optionally sequences per cell (default 40),
 * operations per sequence (default 50) and model sizes in objects, comma-separated (default 2000). The design
 * review's table came from:
 * <pre>{@code
 * mvn -q -Pexperiments test-compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt -Dmdep.includeScope=test
 * java -cp target/test-classes:target/classes:$(cat target/cp.txt) \
 *     com.humanfactor.emf.partitioning.benchmark.equivalence.SafePointProbe target/safe-point-probe.csv 30 50 2000,10000
 * }</pre>
 */
public final class SafePointProbe {

    private SafePointProbe() {
    }

    /** Counts the partition resources loaded in a resource set, and the most loaded at once since a reset. */
    private static final class LoadedCount extends AdapterImpl {
        private int loaded;
        private int peak;

        LoadedCount(ResourceSet resourceSet) {
            resourceSet.eAdapters().add(this);
            for (Resource resource : resourceSet.getResources()) {
                watch(resource);
            }
        }

        private void watch(Resource resource) {
            if (isPartition(resource) && !resource.eAdapters().contains(this)) {
                resource.eAdapters().add(this);
                if (resource.isLoaded()) {
                    loaded++;
                    peak = Math.max(peak, loaded);
                }
            }
        }

        private static boolean isPartition(Resource resource) {
            return resource.getURI() != null && resource.getURI().segmentsList().contains("partitions");
        }

        @Override
        public void notifyChanged(Notification notification) {
            Object notifier = notification.getNotifier();
            if (notifier instanceof ResourceSet && notification.getEventType() == Notification.ADD
                    && notification.getNewValue() instanceof Resource added) {
                watch(added);
            } else if (notifier instanceof Resource resource && notification.getFeatureID(Resource.class)
                    == Resource.RESOURCE__IS_LOADED) {
                loaded += notification.getNewBooleanValue() ? 1 : -1;
                peak = Math.max(peak, loaded);
            }
        }

        void reset() {
            peak = loaded;
        }

        @Override
        public boolean isAdapterForType(Object type) {
            return type == LoadedCount.class;
        }

        @Override
        public void setTarget(Notifier newTarget) {
            // adapts many notifiers; no single target
        }
    }

    enum Mode { CURRENT, BETWEEN_OPERATIONS }

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args.length > 0 ? args[0] : "target/safe-point-probe.csv");
        int sequences = args.length > 1 ? Integer.parseInt(args[1]) : 40;
        int length = args.length > 2 ? Integer.parseInt(args[2]) : 50;
        List<Long> sizes = java.util.Arrays.stream((args.length > 3 ? args[3] : "2000").split(","))
                .map(Long::parseLong).toList();
        Path work = Files.createTempDirectory("safe-point-probe");
        Files.createDirectories(out.toAbsolutePath().getParent());
        Map<String, List<Integer>> overshoots = new TreeMap<>();
        Map<String, Integer> failures = new TreeMap<>();
        Map<String, Integer> partitions = new TreeMap<>();
        Map<String, Integer> worstByType = new TreeMap<>();
        try (PrintWriter csv = new PrintWriter(Files.newBufferedWriter(out))) {
            csv.println("mode,hub,objects,budget,sequence,operation,type,peak_loaded,overshoot");
            for (long objects : sizes) {
            for (HubPolicy hub : List.of(HubPolicy.SHARDED, HubPolicy.ROOT)) {
                for (int budget : List.of(4, 16, 64)) {
                    for (Mode mode : Mode.values()) {
                        String key = objects + " " + hub + " B=" + budget + " " + mode;
                        for (int s = 0; s < sequences; s++) {
                            long seed = 7_000 + s;
                            EquivalenceRun.Cell cell = new EquivalenceRun.Cell(seed, objects, hub, budget);
                            Random random = new Random(seed * 31 + budget);
                            try (EquivalenceRun run = EquivalenceRun.start(cell, work)) {
                                partitions.merge(objects + " " + hub, run.tessera().storedPartitionIds().size(),
                                        Math::max);
                                LoadedCount count = null;
                                ResourceSet counted = null;
                                for (int i = 0; i < length; i++) {
                                    Op op = run.generate(random);
                                    ResourceSet current = run.tessera().manager().resourceSet();
                                    if (current != counted) { // a reopen made a new manager
                                        count = new LoadedCount(current);
                                        counted = current;
                                    }
                                    count.reset();
                                    boolean edit = !Op.CHECKPOINTS.contains(op.type()) && op.type() != Op.Type.SAVE;
                                    DefaultEvictionManager eviction = run.tessera().eviction();
                                    if (edit && mode == Mode.BETWEEN_OPERATIONS) {
                                        try (DefaultEvictionManager.Suspension between = eviction.suspend()) {
                                            run.apply(op);
                                        }
                                    } else {
                                        run.apply(op);
                                    }
                                    if (edit) {
                                        int over = count.peak - budget;
                                        overshoots.computeIfAbsent(key, k -> new ArrayList<>()).add(over);
                                        worstByType.merge(mode + " " + op.type(), over, Math::max);
                                        csv.printf("%s,%s,%d,%d,%d,%d,%s,%d,%d%n", mode, hub, objects, budget, s, i,
                                                op.type(), count.peak, over);
                                    }
                                }
                                run.finish();
                            } catch (AssertionError | RuntimeException e) {
                                failures.merge(key, 1, Integer::sum);
                                System.err.println(key + " sequence " + s + ": " + e.getMessage());
                            }
                        }
                    }
                }
            }
            }
        }
        System.out.println("worst overshoot by edit: " + worstByType);
        System.out.println("partitions per model (most stored): " + partitions);
        System.out.println("mode hub budget: edits, overshoot over the budget (partitions): max, p99, p95, share over;"
                + " failing sequences");
        overshoots.forEach((key, values) -> {
            List<Integer> sorted = values.stream().sorted().toList();
            long over = sorted.stream().filter(v -> v > 0).count();
            System.out.printf("%-40s edits %5d  max %3d  p99 %3d  p95 %3d  over %5.1f%%  failures %d%n", key,
                    sorted.size(), sorted.get(sorted.size() - 1), sorted.get((int) (sorted.size() * 0.99)),
                    sorted.get((int) (sorted.size() * 0.95)), 100.0 * over / sorted.size(),
                    failures.getOrDefault(key, 0));
        });
        EquivalenceRun.delete(work);
    }
}
