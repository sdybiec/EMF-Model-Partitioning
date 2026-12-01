// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.heap;

/**
 * The dominator tree of a {@link HeapGraph} rooted at its super root, and every object's retained size:
 * the bytes that would be freed if it were. An object's immediate dominator is the closest object every
 * path from the GC roots to it passes through, so attributing an object to its dominators counts
 * nothing twice (docs/research/experiment-plan.md, workstream 4).
 *
 * <p>Cooper, Harvey and Kennedy's iterative algorithm ("A Simple, Fast Dominance Algorithm", 2001) over a
 * reverse postorder from an iterative depth-first search, with int arrays throughout, so a dump of
 * millions of objects fits in a modest heap. Objects the roots do not reach (none, in a {@code live}
 * dump) have no dominator and no retained size.
 */
public final class Dominators {

    private final HeapGraph graph;
    private final int[] idom;
    private final int[] order; // reachable nodes in reverse postorder, the super root first
    private final long[] retained;

    private Dominators(HeapGraph graph, int[] idom, int[] order, long[] retained) {
        this.graph = graph;
        this.idom = idom;
        this.order = order;
        this.retained = retained;
    }

    public static Dominators of(HeapGraph graph) {
        int nodes = graph.size() + 1;
        int root = graph.superRoot();

        // Iterative DFS: postorder numbers.
        int[] postNumber = new int[nodes];
        java.util.Arrays.fill(postNumber, -1);
        int[] postOrder = new int[nodes];
        int posted = 0;
        boolean[] seen = new boolean[nodes];
        int[] stack = new int[nodes];
        int[] cursor = new int[nodes];
        int depth = 0;
        stack[depth] = root;
        cursor[depth] = graph.edgeStart(root);
        seen[root] = true;
        depth++;
        while (depth > 0) {
            int node = stack[depth - 1];
            int end = graph.edgeStart(node + 1);
            int offset = cursor[depth - 1];
            while (offset < end && seen[graph.edge(offset)]) {
                offset++;
            }
            if (offset < end) {
                int next = graph.edge(offset);
                cursor[depth - 1] = offset + 1;
                seen[next] = true;
                stack[depth] = next;
                cursor[depth] = graph.edgeStart(next);
                depth++;
            } else {
                postNumber[node] = posted;
                postOrder[posted++] = node;
                depth--;
            }
        }
        int[] order = new int[posted];
        for (int i = 0; i < posted; i++) {
            order[i] = postOrder[posted - 1 - i];
        }

        // Predecessors of reachable nodes, as CSR.
        int[] predStart = new int[nodes + 1];
        for (int node = 0; node < nodes; node++) {
            if (postNumber[node] < 0) {
                continue;
            }
            for (int e = graph.edgeStart(node); e < graph.edgeStart(node + 1); e++) {
                predStart[graph.edge(e) + 1]++;
            }
        }
        for (int i = 1; i <= nodes; i++) {
            predStart[i] += predStart[i - 1];
        }
        int[] preds = new int[predStart[nodes]];
        int[] fill = java.util.Arrays.copyOf(predStart, nodes);
        for (int node = 0; node < nodes; node++) {
            if (postNumber[node] < 0) {
                continue;
            }
            for (int e = graph.edgeStart(node); e < graph.edgeStart(node + 1); e++) {
                preds[fill[graph.edge(e)]++] = node;
            }
        }

        int[] idom = new int[nodes];
        java.util.Arrays.fill(idom, -1);
        idom[root] = root;
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = 1; i < order.length; i++) {
                int node = order[i];
                int candidate = -1;
                for (int p = predStart[node]; p < predStart[node + 1]; p++) {
                    int pred = preds[p];
                    if (idom[pred] < 0) {
                        continue;
                    }
                    candidate = candidate < 0 ? pred : intersect(pred, candidate, idom, postNumber);
                }
                if (candidate >= 0 && idom[node] != candidate) {
                    idom[node] = candidate;
                    changed = true;
                }
            }
        }

        long[] retained = new long[nodes];
        for (int i = order.length - 1; i >= 0; i--) {
            int node = order[i];
            retained[node] += graph.shallowSize(node);
            if (node != root) {
                retained[idom[node]] += retained[node];
            }
        }
        return new Dominators(graph, idom, order, retained);
    }

    private static int intersect(int a, int b, int[] idom, int[] postNumber) {
        while (a != b) {
            while (postNumber[a] < postNumber[b]) {
                a = idom[a];
            }
            while (postNumber[b] < postNumber[a]) {
                b = idom[b];
            }
        }
        return a;
    }

    public HeapGraph graph() {
        return graph;
    }

    /** The immediate dominator of {@code node}, the super root's being itself; -1 if unreachable. */
    public int idom(int node) {
        return idom[node];
    }

    /** The reachable nodes, each after its immediate dominator (reverse postorder), the super root first. */
    public int[] order() {
        return order;
    }

    /** The bytes {@code node} keeps alive: its shallow size and everything it dominates. */
    public long retained(int node) {
        return retained[node];
    }
}
