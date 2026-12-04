// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.emf.ecore.EObject;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.runner.MemoryProbe;

/**
 * What dynamic EMF costs against generated classes, on one metamodel (ADR 0015, generating the bookkeeping model):
 * the heap per {@code Book} and the time to create one and set two features, and to read two through the reflective
 * {@code eGet}, for the generated {@code examples.extlib} classes and for dynamic EMF on the same {@code .ecore}.
 * Exploratory: one JVM, six rounds, the first a warm-up. The titles are one interned literal, so the heap is the
 * objects', not the strings'.
 */
public final class ObjectImplementationCost {
    static final int N = 200_000;
    private ObjectImplementationCost() {
    }

    public static void main(String[] args) {
        for (int round = 0; round < 6; round++) {
            for (String kind : new String[] {"dynamic", "generated"}) {
                LibraryMetamodel mm = kind.equals("dynamic") ? LibraryMetamodel.dynamic() : LibraryMetamodel.generated();
                long before = MemoryProbe.settledHeap().usedBytes();
                List<EObject> books = new ArrayList<>(N);
                long t0 = System.nanoTime();
                for (int i = 0; i < N; i++) {
                    EObject b = mm.create(mm.book);
                    b.eSet(mm.bookTitle, "T");     // interned literal: measures the object, not the strings
                    b.eSet(mm.bookPages, 7);
                    books.add(b);
                }
                long create = System.nanoTime() - t0;
                long after = MemoryProbe.settledHeap().usedBytes();
                long sink = 0;
                t0 = System.nanoTime();
                for (int r = 0; r < 10; r++) {
                    for (EObject b : books) {
                        sink += ((String) b.eGet(mm.bookTitle)).length() + (Integer) b.eGet(mm.bookPages);
                    }
                }
                long get = System.nanoTime() - t0;
                double perObject = (after - before - 16.0 * N / 4) / N; // less the ArrayList's slots (compressed refs)
                System.out.printf("round %d %-9s %6.1f B/book  create+2 eSet %5.1f ns  2 eGet %5.1f ns  %d%n",
                        round, kind, perObject, create / (double) N, get / (10.0 * N), sink % 2);
                java.lang.ref.Reference.reachabilityFence(books);
            }
        }
    }
}
