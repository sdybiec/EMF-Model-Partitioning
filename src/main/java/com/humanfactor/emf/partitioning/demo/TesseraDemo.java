// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.demo;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * End-to-end Tessera demo. Run:
 * {@code mvn -q compile exec:java
 * -Dexec.mainClass=com.humanfactor.emf.partitioning.demo.TesseraDemo}
 */
public final class TesseraDemo {

    private static final int BRANCHES = 5;
    private static final int SHELVES_PER_BRANCH = 2;
    private static final int BOOKS_PER_SHELF = 3;

    private TesseraDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workdir = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("tessera-demo");
        run(workdir);
        System.out.println("\nWorking directory: " + workdir);
    }

    public static void run(Path workdir) {
        DemoModel model = new DemoModel();
        URI base = URI.createFileURI(workdir.toString());

        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(model.pkg.getNsURI(), model.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(model.branches).build());

        section("1. Partition a monolithic model");
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("library.monolith.xmi"));
        EObject library = buildLibrary(model, mono);
        int objects = 1 + BRANCHES * (1 + SHELVES_PER_BRANCH * (1 + BOOKS_PER_SHELF));
        System.out.printf("  Built a Library with %d objects (%d branches).%n", objects, BRANCHES);
        Partition root = mgr.partition(mono);
        System.out.printf("  Partitioned along 'branches' -> %d partition files:%n", countPartitionFiles(workdir));
        listPartitionFiles(workdir);

        section("2. Query cold - partitions load on access");
        unloadAllExcept(mgr, root);
        System.out.printf("  Resident partitions after cold start: %d (only the root).%n", resident(mgr));
        @SuppressWarnings("unchecked")
        List<EObject> branchList = (List<EObject>) library.eGet(model.branches);
        EObject branch0 = branchList.get(0);            // resolves -> loads Branch 0's partition
        System.out.printf("  Touched '%s' -> resident now: %d.%n", model.getName(branch0), resident(mgr));
        EObject firstBook = firstBook(model, branch0);
        List<EObject> related = cast(firstBook.eGet(model.relatedBooks));
        if (!related.isEmpty()) {
            EObject target = related.get(0);            // resolves a book in another partition
            System.out.printf("  Followed a cross-partition reference: '%s' -> '%s' (resident: %d).%n",
                    model.getName(firstBook), model.getName(target), resident(mgr));
        }

        section("3. Bound memory with LRU eviction");
        unloadAllExcept(mgr, root);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2);
        mgr.installEviction(eviction);                  // auto-bounds memory on every load
        // The in-use model root is auto-protected (it holds the branch proxies) — no manual pin.
        for (EObject branch : branchList) {
            model.getName(branch);                      // resolve -> load; the manager evicts past budget as we go
        }
        System.out.printf("  Visited all %d branches with budget 2 -> resident: %d (bounded, not %d).%n",
                BRANCHES, resident(mgr), BRANCHES + 1);
        mgr.installEviction(null);                      // detach; the next step runs unbounded

        section("4. Edit and re-partition incrementally");
        int before = countPartitionFiles(workdir);
        EObject newBranch = model.create(model.branch);
        model.setName(newBranch, "Branch-NEW");
        model.add(library, model.branches, newBranch);
        System.out.printf("  Added a branch; pending maintenance = %s.%n", mgr.hasPendingMaintenance());
        mgr.save();
        System.out.printf("  Saved -> partition files: %d -> %d (a new partition materialized).%n",
                before, countPartitionFiles(workdir));

        section("Done");
        System.out.println("  Partitioned, queried lazily, bounded memory, and maintained - end to end.");
    }

    // --- model building -----------------------------------------------------

    private static EObject buildLibrary(DemoModel model, Resource into) {
        EObject library = model.create(model.library);
        EObject firstBookOfFirstBranch = null;
        EObject firstBookOfLastBranch = null;
        for (int b = 0; b < BRANCHES; b++) {
            EObject branch = model.create(model.branch);
            model.setName(branch, "Branch-" + b);
            model.add(library, model.branches, branch);
            for (int s = 0; s < SHELVES_PER_BRANCH; s++) {
                EObject shelf = model.create(model.shelf);
                model.add(branch, model.shelves, shelf);
                for (int k = 0; k < BOOKS_PER_SHELF; k++) {
                    EObject book = model.create(model.book);
                    model.setName(book, "Book-" + b + "." + s + "." + k);
                    model.add(shelf, model.books, book);
                    if (b == 0 && s == 0 && k == 0) {
                        firstBookOfFirstBranch = book;
                    }
                    if (b == BRANCHES - 1 && s == 0 && k == 0) {
                        firstBookOfLastBranch = book;
                    }
                }
            }
        }
        if (firstBookOfFirstBranch != null && firstBookOfLastBranch != null) {
            model.add(firstBookOfFirstBranch, model.relatedBooks, firstBookOfLastBranch);
        }
        into.getContents().add(library);
        return library;
    }

    // --- helpers ------------------------------------------------------------

    private static EObject firstBook(DemoModel model, EObject branch) {
        EObject shelf = cast(branch.eGet(model.shelves)).get(0);
        return cast(shelf.eGet(model.books)).get(0);
    }

    private static void unloadAllExcept(DefaultPartitionManager mgr, Partition keep) {
        for (Partition p : mgr.partitions()) {
            if (!p.id().equals(keep.id())) {
                p.resource().unload();
            }
        }
    }

    private static long resident(DefaultPartitionManager mgr) {
        return mgr.partitions().stream().filter(Partition::isLoaded).count();
    }

    private static int countPartitionFiles(Path workdir) {
        File dir = new File(workdir.toFile(), "partitions");
        File[] files = dir.listFiles((d, n) -> n.endsWith(".xmi"));
        return files == null ? 0 : files.length;
    }

    private static void listPartitionFiles(Path workdir) {
        File dir = new File(workdir.toFile(), "partitions");
        File[] files = dir.listFiles((d, n) -> n.endsWith(".xmi"));
        if (files == null) {
            return;
        }
        for (File file : files) {
            System.out.printf("    - %s (%d bytes)%n", file.getName(), file.length());
        }
    }

    @SuppressWarnings("unchecked")
    private static List<EObject> cast(Object value) {
        return (List<EObject>) value;
    }

    private static void section(String title) {
        System.out.println("\n=== " + title + " ===");
    }
}
