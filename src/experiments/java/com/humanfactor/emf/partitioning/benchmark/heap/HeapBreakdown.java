// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.heap;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Splits a live heap into the four terms of docs/research/experiment-plan.md, workstream 4, by first-match
 * rules over the dominator tree. Every reachable object belongs to exactly one term: the highest-priority
 * term any of its dominators (itself included) matches, where
 *
 * <ol>
 *   <li value="4"><b>Application-held</b>: the application's holder object ({@link #holderClass}); what it
 *       dominates is reachable only through it, such as objects of partitions evicted since it took
 *       them;</li>
 *   <li value="3"><b>Resident partition objects</b>: a model object (a {@code DynamicEObjectImpl}, or a
 *       generated class of the library metamodel), proxies included, or a <em>loaded</em> resource (its
 *       contents list and ID maps);</li>
 *   <li value="2"><b>Partitioning metadata</b>: an object of Tessera's or the hand-split's classes
 *       (registry, partitions, sidecar shards, eviction and maintenance state), an <em>unloaded</em>
 *       resource (the handle eviction leaves behind), or the resource set and what it alone holds. Under
 *       EMF Transaction, also the editing domain, its command stack and change recorder, and the change
 *       descriptions of its undo history, in Tessera and the hand-split alike: detail {@code transaction};</li>
 *   <li value="1"><b>Runtime</b>: everything else: classes, the metamodel, the EMF, JDK and harness
 *       runtime.</li>
 * </ol>
 *
 * Priority runs 4, 3, 2, 1: a model object held by a resident partition is term 3 even though Tessera's
 * manager dominates that partition, and a model object of an evicted partition the application still
 * holds is term 4.
 *
 * <p>Each term is also split by <em>detail</em>: the kind of the closest dominator that matched the
 * object's term. For term 3, {@code model}, {@code stubs} (a model object whose {@code EPROXY} flag is
 * set, such as a root's stub for a child partition; and a URI no single object dominates, which is a
 * partition's base URI shared by the proxy URIs of the stubs pointing into it), {@code evicted_subtree} (a proxy dominated by
 * another proxy: the inside of a proxified tree, which is what EMF's {@code unload()} leaves of an
 * evicted partition while something still holds its old root) or {@code loaded-resource}; for term 2, the simple
 * class name of the Tessera or hand-split object, {@code unloaded-resource} or {@code resource-set}; for
 * term 4, {@code application}; for term 1, {@code runtime}.
 */
public final class HeapBreakdown {

    /** The terms, by number. */
    public static final List<String> TERMS = List.of("", "runtime", "metadata", "resident", "application");

    static final String RESOURCE = "org.eclipse.emf.ecore.resource.impl.ResourceImpl";
    static final String RESOURCE_SET = "org.eclipse.emf.ecore.resource.impl.ResourceSetImpl";
    static final String URI = "org.eclipse.emf.common.util.URI";
    /** What EMF Transaction keeps, whoever subclasses it: the domain, its command stack, its change recorder. */
    static final List<String> TRANSACTION_TYPES = List.of(
            "org.eclipse.emf.transaction.impl.TransactionalEditingDomainImpl",
            "org.eclipse.emf.common.command.BasicCommandStack",
            "org.eclipse.emf.ecore.change.util.ChangeRecorder");
    static final List<String> TRANSACTION_PACKAGES = List.of("org.eclipse.emf.transaction.",
            "org.eclipse.emf.ecore.change.");
    /** The detail of term 2 that EMF Transaction's objects take. */
    static final String TRANSACTION = "transaction";
    static final List<String> INTERN_POOLS = List.of("org.eclipse.emf.common.util.URI$URIPool",
            "org.eclipse.emf.common.util.CommonUtil$StringPool");
    static final String DYNAMIC_OBJECT = "org.eclipse.emf.ecore.impl.DynamicEObjectImpl";
    static final String EOBJECT = "org.eclipse.emf.ecore.impl.EObjectImpl";
    static final String GENERATED_MODEL_PACKAGE = "com.humanfactor.emf.partitioning.examples.extlib.impl.";
    static final String PARTITIONING_PACKAGE = "com.humanfactor.emf.partitioning.";
    static final String BENCHMARK_PACKAGE = "com.humanfactor.emf.partitioning.benchmark.";
    static final String HAND_SPLIT_PACKAGE = "com.humanfactor.emf.partitioning.benchmark.handsplit.";
    public static final String PROXY = "stubs";
    public static final String EVICTED = "evicted_subtree";

    /** {@code EObjectImpl.EPROXY}. */
    static final int EPROXY = 4;

    static final HeapGraph.Capture IS_LOADED = new HeapGraph.Capture(RESOURCE, "isLoaded");
    static final HeapGraph.Capture FLAGS = new HeapGraph.Capture(EOBJECT, "eFlags");

    /**
     * Bytes and objects per term and per term and detail; {@code unreachableBytes} is what the dump held that
     * no strong path reaches (softly or weakly reachable), in no term. {@code internPoolBytes} is what EMF's
     * global intern tables retain ({@code URI}'s pool and {@code CommonUtil}'s string pool), inside term 1:
     * their tables grow with the distinct URIs and strings interned, so with the stubs, but they are
     * global runtime state no model object owns.
     */
    public record Result(long[] termBytes, long[] termObjects, Map<String, Long> detailBytes, long totalBytes,
                         long objects, long proxies, long unreachableBytes, long internPoolBytes) {

        public long bytes(int term) {
            return termBytes[term];
        }
    }

    private final String holderClass;

    /** Rules with {@code holderClass} as the application's holder (term 4). */
    public HeapBreakdown(String holderClass) {
        this.holderClass = holderClass;
    }

    /**
     * Print a dump's breakdown, and with {@code --chain CLASS} the dominator chain (up to the GC roots) of
     * up to three instances of that class, each step with its class, shallow and retained size, term and
     * detail: why an object counts where it does.
     *
     * <pre>  HeapBreakdown DUMP HOLDER-CLASS [--chain CLASS]</pre>
     */
    public static void main(String[] args) throws IOException {
        HeapBreakdown breakdown = new HeapBreakdown(args[1]);
        HeapGraph graph = HeapGraph.read(Path.of(args[0]), List.of(IS_LOADED, FLAGS));
        Result result = breakdown.analyse(graph);
        for (int term = 1; term < TERMS.size(); term++) {
            System.out.printf("%-12s %,14d bytes %,10d objects%n", TERMS.get(term), result.bytes(term),
                    result.termObjects()[term]);
        }
        result.detailBytes().forEach((detail, bytes) -> System.out.printf("  %-40s %,14d%n", detail, bytes));
        System.out.printf("EMF intern pools (in runtime) %,d; unreachable %,d%n", result.internPoolBytes(),
                result.unreachableBytes());
        if (args.length > 3 && args[2].equals("--sizes")) { // id, shallow, retained of a class's instances
            boolean mat = args.length > 4 && args[4].equals("--as-mat");
            HeapGraph compared = mat ? HeapGraph.read(Path.of(args[0]), List.of(), true) : graph;
            Dominators dominators = Dominators.of(compared);
            for (int o = 0; o < compared.size(); o++) {
                if (compared.className(compared.classOf(o)).equals(args[3])) {
                    System.out.printf("0x%x,%d,%d%n", compared.id(o), compared.shallowSize(o), dominators.retained(o));
                }
            }
            System.out.printf("total,%d,%d%n", compared.totalShallow(), dominators.retained(compared.superRoot()));
            return;
        }
        if (args.length > 2 && args[2].equals("--held")) { // the chains of what the holder's collections hold
            Dominators dominators = Dominators.of(graph);
            for (int o = 0; o < graph.size(); o++) {
                if (graph.className(graph.classOf(o)).equals(args[1])) {
                    java.util.Deque<Integer> frontier = new java.util.ArrayDeque<>(List.of(o));
                    java.util.Set<Integer> visited = new java.util.HashSet<>();
                    int shown = 0;
                    while (!frontier.isEmpty() && shown < 3) {
                        int node = frontier.poll();
                        if (!visited.add(node) || node >= graph.size()) {
                            continue;
                        }
                        String name = graph.className(graph.classOf(node));
                        if (node != o && (name.equals(DYNAMIC_OBJECT) || name.startsWith(GENERATED_MODEL_PACKAGE))) {
                            shown++;
                            System.out.println("held object #" + node + ":");
                            for (int up = node; up != graph.superRoot(); up = dominators.idom(up)) {
                                System.out.printf("  %-70s shallow %,8d retained %,12d%n",
                                        graph.className(graph.classOf(up)), graph.shallowSize(up), dominators.retained(up));
                            }
                            continue;
                        }
                        if (!name.equals("java.lang.Class")) {
                            for (int e = graph.edgeStart(node); e < graph.edgeStart(node + 1); e++) {
                                frontier.add(graph.edge(e));
                            }
                        }
                    }
                }
            }
        }
        if (args.length > 3 && args[2].equals("--chain")) {
            Dominators dominators = Dominators.of(graph);
            int shown = 0;
            for (int o = 0; o < graph.size() && shown < 3; o++) {
                if (graph.className(graph.classOf(o)).equals(args[3])) {
                    shown++;
                    System.out.println("chain of #" + o + ":");
                    for (int node = o; node != graph.superRoot(); node = dominators.idom(node)) {
                        System.out.printf("  %-70s shallow %,8d retained %,12d%n",
                                graph.className(graph.classOf(node)), graph.shallowSize(node),
                                dominators.retained(node));
                    }
                }
            }
        }
    }

    /** Read {@code dump} and split it. */
    public Result analyse(Path dump) throws IOException {
        return analyse(HeapGraph.read(dump, List.of(IS_LOADED, FLAGS)));
    }

    public Result analyse(HeapGraph graph) {
        Dominators dominators = Dominators.of(graph);
        RuleKinds kinds = new RuleKinds(graph);
        int nodes = graph.size() + 1;
        byte[] term = new byte[nodes];
        String[] detail = new String[nodes];
        int root = graph.superRoot();
        term[root] = 1;
        detail[root] = "runtime";
        long[] termBytes = new long[5];
        long[] termObjects = new long[5];
        Map<String, Long> detailBytes = new TreeMap<>();
        long total = 0;
        long objects = 0;
        long proxies = 0;
        long pools = 0;
        for (int node : dominators.order()) {
            if (node == root) {
                continue;
            }
            int parent = dominators.idom(node);
            int ruleTerm = kinds.term(node);
            if (ruleTerm >= term[parent] && ruleTerm > 1) {
                term[node] = (byte) ruleTerm;
                detail[node] = kinds.detail(node);
                if (kinds.isProxy(node) && (PROXY.equals(detail[parent]) || EVICTED.equals(detail[parent]))) {
                    detail[node] = EVICTED; // the inside of a proxified tree: an evicted partition's old objects
                }
            } else if (parent == root && kinds.isUri(node)) {
                // A URI no single object dominates: a partition's base URI, shared by the proxy URIs of
                // every stub that points into that partition (and by its resource, if one exists).
                term[node] = 3;
                detail[node] = PROXY;
            } else {
                term[node] = term[parent];
                detail[node] = detail[parent];
            }
            int size = graph.shallowSize(node);
            termBytes[term[node]] += size;
            termObjects[term[node]]++;
            detailBytes.merge(TERMS.get(term[node]) + "/" + detail[node], (long) size, Long::sum);
            total += size;
            objects++;
            if (kinds.isProxy(node)) {
                proxies++;
            }
            if (term[node] == 1 && INTERN_POOLS.contains(graph.className(graph.classOf(node)))) {
                pools += dominators.retained(node);
            }
        }
        // Objects the dump holds that no strong path reaches: only weakly or softly reachable, kept by the
        // dump's own collection. Not in any term (as in MAT), reported on their own.
        return new Result(termBytes, termObjects, detailBytes, total, objects, proxies, graph.totalShallow() - total,
                pools);
    }

    /** Which rule, if any, each class (and object) matches. */
    private final class RuleKinds {
        private final HeapGraph graph;
        // per class: 0 none, 1 model, 2 resource, 3 resource set, 4 partitioning, 5 holder, 6 URI, 7 EMF Transaction
        private final byte[] classKind;
        private final String[] simpleName;

        RuleKinds(HeapGraph graph) {
            this.graph = graph;
            classKind = new byte[graph.classCount()];
            simpleName = new String[graph.classCount()];
            for (int c = 0; c < graph.classCount(); c++) {
                String name = graph.className(c);
                simpleName[c] = name.substring(name.lastIndexOf('.') + 1);
                if (name.equals(holderClass)) {
                    classKind[c] = 5;
                } else if (graph.isSubclass(c, DYNAMIC_OBJECT) || name.startsWith(GENERATED_MODEL_PACKAGE)) {
                    classKind[c] = 1;
                } else if (graph.isSubclass(c, RESOURCE)) {
                    classKind[c] = 2;
                } else if (graph.isSubclass(c, RESOURCE_SET)) {
                    classKind[c] = 3;
                } else if (isTransaction(c, name)) {
                    classKind[c] = 7;
                } else if (name.startsWith(PARTITIONING_PACKAGE)
                        && (!name.startsWith(BENCHMARK_PACKAGE) || name.startsWith(HAND_SPLIT_PACKAGE))
                        && !name.startsWith("com.humanfactor.emf.partitioning.examples.")) {
                    classKind[c] = 4;
                } else if (graph.isSubclass(c, URI)) {
                    classKind[c] = 6;
                }
            }
        }

        private boolean isTransaction(int c, String name) {
            if (TRANSACTION_PACKAGES.stream().anyMatch(name::startsWith)) {
                return true;
            }
            for (String type : TRANSACTION_TYPES) {
                if (graph.isSubclass(c, type)) {
                    return true;
                }
            }
            return false;
        }

        int term(int node) {
            if (node >= graph.size()) {
                return 1;
            }
            return switch (classKind[graph.classOf(node)]) {
                case 5 -> 4;
                case 1 -> 3;
                case 2 -> graph.captured(IS_LOADED, node) == 1 ? 3 : 2;
                case 3, 4, 7 -> 2;
                default -> 1;
            };
        }

        String detail(int node) {
            int c = graph.classOf(node);
            return switch (classKind[c]) {
                case 5 -> "application";
                case 1 -> isProxy(node) ? PROXY : "model";
                case 2 -> graph.captured(IS_LOADED, node) == 1 ? "loaded-resource" : "unloaded-resource";
                case 3 -> "resource-set";
                case 7 -> TRANSACTION;
                case 4 -> simpleName[c].contains("$") ? simpleName[c].substring(0, simpleName[c].indexOf('$'))
                        : simpleName[c];
                default -> "runtime";
            };
        }

        boolean isUri(int node) {
            return node < graph.size() && classKind[graph.classOf(node)] == 6;
        }

        boolean isProxy(int node) {
            if (node >= graph.size() || classKind[graph.classOf(node)] != 1) {
                return false;
            }
            int flags = graph.captured(FLAGS, node);
            return flags != Integer.MIN_VALUE && (flags & EPROXY) != 0;
        }
    }
}
