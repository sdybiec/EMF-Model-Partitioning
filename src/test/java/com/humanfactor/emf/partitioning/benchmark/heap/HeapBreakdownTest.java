// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.heap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.sun.management.HotSpotDiagnosticMXBean;

/**
 * The heap-dump analyser on dumps of small child JVMs whose objects are known: exact retained sizes
 * under the layout the analyser assumes, dominators of shared objects, and the term rules on an EMF
 * model with a loaded resource, an unloaded one, proxies and an application holder.
 */
class HeapBreakdownTest {

    @TempDir
    Path dir;

    /** What the application holds; the breakdown's term 4. */
    static final class App {
        final List<Object> held = new ArrayList<>();
    }

    /** One object field: 12-byte header + 4-byte reference = 16 bytes. */
    static final class Holder {
        final Object payload;

        Holder(Object payload) {
            this.payload = payload;
        }
    }

    static final List<Object> KEEP = new ArrayList<>();

    /** The child JVM: builds what the test names, dumps its live heap to args[1]. */
    public static void main(String[] args) throws Exception {
        // Built in methods that return before the dump: a local still in scope would be a GC root of
        // its own, and dominate what it points to.
        if (args[0].equals("sizes")) {
            buildSizes();
        } else {
            buildEmf();
        }
        ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class).dumpHeap(args[1], true);
    }

    private static void buildSizes() {
        byte[][] arrays = new byte[100][];
        for (int i = 0; i < arrays.length; i++) {
            arrays[i] = new byte[1000];
        }
        KEEP.add(new Holder(arrays));
        byte[] shared = new byte[500];
        KEEP.add(new Holder(shared));
        KEEP.add(new Holder(shared));
    }

    private static void buildEmf() {
        {
            LibraryMetamodel mm = LibraryMetamodel.dynamic();
            ResourceSet set = new ResourceSetImpl();
            set.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", new XMIResourceFactoryImpl());
            Resource loaded = new XMIResourceImpl(URI.createURI("mem:/loaded.xmi")) {
                {
                    setLoaded(true); // as a load leaves it
                }
            };
            set.getResources().add(loaded);
            EObject library = mm.create(mm.library);
            loaded.getContents().add(library);
            for (int i = 0; i < 50; i++) {
                EObject book = mm.create(mm.book);
                book.eSet(mm.bookTitle, "Title " + i);
                mm.many(library, mm.books).add(book);
            }
            for (int i = 0; i < 5; i++) { // a root's handles on child partitions
                EObject branch = mm.create(mm.library);
                ((InternalEObject) branch).eSetProxyURI(URI.createURI("mem:/branch" + i + ".xmi#b" + i));
                mm.many(library, mm.branches).add(branch);
            }
            Resource unloaded = set.createResource(URI.createURI("mem:/evicted.xmi"));
            App app = new App();
            for (int i = 0; i < 20; i++) { // objects the application took from a partition since evicted
                EObject book = mm.create(mm.book);
                book.eSet(mm.bookTitle, "Evicted " + i);
                app.held.add(book);
            }
            KEEP.add(set);
            KEEP.add(app);
            KEEP.add(unloaded);
        }
    }

    private Path dumpOf(String what) throws Exception {
        Path dump = dir.resolve(what + ".hprof");
        String classpath = Optional.ofNullable(System.getProperty("surefire.test.class.path"))
                .filter(s -> !s.isBlank()).orElse(System.getProperty("java.class.path"));
        ProcessBuilder builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx64m", "-XX:+UseSerialGC", "-cp", classpath, HeapBreakdownTest.class.getName(), what,
                dump.toString()).inheritIO();
        builder.environment().remove("JAVA_TOOL_OPTIONS");
        builder.environment().remove("_JAVA_OPTIONS");
        Process process = builder.start();
        assertTrue(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0, "the child dumped its heap");
        return dump;
    }

    private static List<Integer> instancesOf(HeapGraph graph, String className) {
        List<Integer> found = new ArrayList<>();
        for (int o = 0; o < graph.size(); o++) {
            if (graph.className(graph.classOf(o)).equals(className)) {
                found.add(o);
            }
        }
        return found;
    }

    @Test
    void retainedSizesAndDominatorsOfKnownObjects() throws Exception {
        HeapGraph graph = HeapGraph.read(dumpOf("sizes"), List.of());
        Dominators dominators = Dominators.of(graph);
        List<Integer> holders = instancesOf(graph, Holder.class.getName());
        assertEquals(3, holders.size());

        // The holder of 100 byte[1000]: itself 16, its byte[][] 16 + 4 * 100, each byte[1000] 16 + 1000.
        long expected = 16 + (16 + 4 * 100) + 100 * (16 + 1000);
        assertTrue(holders.stream().anyMatch(h -> dominators.retained(h) == expected),
                "one holder retains exactly " + expected + ": "
                        + holders.stream().map(dominators::retained).toList());

        // The byte[500] two holders share is dominated by neither, so each retains only itself.
        List<Integer> sharing = holders.stream().filter(h -> dominators.retained(h) == 16).toList();
        assertEquals(2, sharing.size(), "the two sharing holders retain only their own 16 bytes");
        int shared = graph.edge(graph.edgeStart(sharing.get(0))); // the class first, or the array
        for (int e = graph.edgeStart(sharing.get(0)); e < graph.edgeStart(sharing.get(0) + 1); e++) {
            if (graph.className(graph.classOf(graph.edge(e))).equals("byte[]")) {
                shared = graph.edge(e);
            }
        }
        assertEquals("byte[]", graph.className(graph.classOf(shared)));
        assertEquals(520, graph.shallowSize(shared), "16 + 500 aligned to 8");
        assertNotEquals(sharing.get(0), dominators.idom(shared));
        assertNotEquals(sharing.get(1), dominators.idom(shared));
    }

    @Test
    void termsOfAnEmfHeap() throws Exception {
        HeapBreakdown.Result result = new HeapBreakdown(App.class.getName()).analyse(dumpOf("emf"));

        // Term 4: the application holder, its list and the 20 books it alone holds, with their settings.
        assertTrue(result.bytes(4) > 20 * 40, "application-held: " + result.bytes(4));
        assertTrue(result.detailBytes().containsKey("application/application"));
        // Term 3: the loaded resource's 51 model objects and its 5 proxies.
        assertTrue(result.detailBytes().getOrDefault("resident/model", 0L) > 51 * 40, result.detailBytes().toString());
        assertTrue(result.detailBytes().getOrDefault("resident/stubs", 0L) > 0, result.detailBytes().toString());
        assertEquals(5, result.proxies());
        // Term 2: the unloaded resource handle, and the resource set.
        assertTrue(result.detailBytes().getOrDefault("metadata/unloaded-resource", 0L) > 0, result.detailBytes().toString());
        assertTrue(result.detailBytes().containsKey("metadata/resource-set"), result.detailBytes().toString());
        // Term 1: the rest, the runtime, is most of a small JVM.
        assertTrue(result.bytes(1) > result.bytes(2) + result.bytes(3) + result.bytes(4));
        assertEquals(result.totalBytes(), result.bytes(1) + result.bytes(2) + result.bytes(3) + result.bytes(4));
    }
}
