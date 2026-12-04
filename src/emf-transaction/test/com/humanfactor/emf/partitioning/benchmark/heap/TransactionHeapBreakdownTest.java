// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.heap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import org.eclipse.emf.transaction.RecordingCommand;
import org.eclipse.emf.transaction.RollbackException;
import org.eclipse.emf.transaction.Transaction;
import org.eclipse.emf.transaction.TransactionalCommandStack;
import org.eclipse.emf.transaction.TransactionalEditingDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.sun.management.HotSpotDiagnosticMXBean;

/**
 * The heap analyser's EMF Transaction rule: an editing domain over a model, with a command in its undo history,
 * dumped from a child JVM. The domain, its command stack, its change recorder and the recorded changes are
 * metadata ({@code transaction}); the model's objects stay resident.
 */
class TransactionHeapBreakdownTest {

    static final List<Object> KEEP = new ArrayList<>();

    @TempDir
    Path dir;

    /** The child JVM: builds the model in an editing domain, edits it once, and dumps its live heap to args[0]. */
    public static void main(String[] args) throws Exception {
        build();
        ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class).dumpHeap(args[0], true);
    }

    private static void build() {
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
        TransactionalEditingDomain domain = TransactionalEditingDomain.Factory.INSTANCE.createEditingDomain(set);
        try { // without validation on commit, as the scenarios' edits: EMF Validation is not on the class path
            ((TransactionalCommandStack) domain.getCommandStack()).execute(new RecordingCommand(domain, "rename") {
                @Override
                protected void doExecute() {
                    for (EObject book : mm.many(library, mm.books)) {
                        book.eSet(mm.bookTitle, book.eGet(mm.bookTitle) + " (revised)");
                    }
                }
            }, Map.of(Transaction.OPTION_NO_VALIDATION, Boolean.TRUE));
        } catch (InterruptedException | RollbackException e) {
            throw new IllegalStateException(e);
        }
        KEEP.add(domain);
        KEEP.add(set);
    }

    @Test
    void emfTransactionsObjectsAreMetadata() throws Exception {
        Path dump = dir.resolve("transaction.hprof");
        String classpath = Optional.ofNullable(System.getProperty("surefire.test.class.path"))
                .filter(s -> !s.isBlank()).orElse(System.getProperty("java.class.path"));
        ProcessBuilder builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx64m", "-XX:+UseSerialGC", "-cp", classpath, TransactionHeapBreakdownTest.class.getName(),
                dump.toString()).inheritIO();
        builder.environment().remove("JAVA_TOOL_OPTIONS");
        builder.environment().remove("_JAVA_OPTIONS");
        Process process = builder.start();
        assertTrue(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0, "the child dumped its heap");

        HeapBreakdown.Result result = new HeapBreakdown("none").analyse(dump);
        long transaction = result.detailBytes().getOrDefault("metadata/" + HeapBreakdown.TRANSACTION, 0L);
        assertTrue(transaction > 0, "the domain, its stack, recorder and undo history: " + result.detailBytes());
        assertTrue(result.detailBytes().getOrDefault("resident/model", 0L) > 51 * 40,
                "the model stays resident: " + result.detailBytes());
        assertEquals(result.totalBytes(), result.bytes(1) + result.bytes(2) + result.bytes(3) + result.bytes(4));
    }
}
