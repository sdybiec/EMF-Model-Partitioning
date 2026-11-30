// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.examples.tutorial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.examples.extlib.Book;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage;
import com.humanfactor.emf.partitioning.examples.extlib.Library;
import com.humanfactor.emf.partitioning.examples.extlib.Writer;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * A runnable, narrated walkthrough of Tessera's core loop on a <em>generated</em> extended-library
 * model (see {@code docs/tutorial.md}). Each {@code stepN…} method is one chapter of the tutorial
 * and returns a small result the accompanying test asserts on, so the tutorial is executable and
 * cannot silently drift from the code.
 *
 * <pre>
 *   mvn -q compile dependency:build-classpath -Dmdep.outputFile=cp.txt
 *   java -cp "target/classes:$(cat cp.txt)" \
 *       com.humanfactor.emf.partitioning.examples.tutorial.LibraryTutorial
 * </pre>
 *
 * <p>Everything below uses ordinary EMF calls ({@code system.getBranches()},
 * {@code book.getAuthor()}) — the domain code never mentions a partition. Partitioning happens in
 * the {@link DefaultPartitionManager}, and lazy loading happens transparently when a getter
 * crosses a partition boundary.
 */
public final class LibraryTutorial {

    private final DefaultPartitionManager manager;
    private final URI base;

    // The "// snippet:" comments mark the code docs/tutorial.md shows (tools/mkdocs/snippets.py).

    public LibraryTutorial(Path workdir) {
        // snippet:start setup
        URI base = URI.createFileURI(workdir.toString());   // storage root for this model's files
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        // Register the generated metamodel so partitions deserialize into typed objects…
        manager.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
        // …and designate Library.branches as the partition boundary (each branch → its own file).
        manager.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(ExtlibPackage.eINSTANCE.getLibrary_Branches())
                .build());
        // snippet:end setup
        this.base = base;
        this.manager = manager;
    }

    public DefaultPartitionManager manager() {
        return manager;
    }

    // --- Step 1: partition a monolithic model ------------------------------------------------

    /** Build a plain EMF model, hand it to the manager, and watch it fragment into files. */
    public Partition step1Partition(int branches, int booksPerBranch) {
        // snippet:start partition
        Library system = SampleLibrary.build(branches, booksPerBranch);
        Resource monolith = manager.resourceSet().createResource(base.appendSegment("library.monolith.xmi"));
        monolith.getContents().add(system);

        Partition root = manager.partition(monolith);   // the root file + one partition file per branch
        // snippet:end partition
        int files = manager.partitions().size();
        say("1. Partition", "%d branches → %d partition files (root + one per branch).",
                system.getBranches().size(), files);
        return root;
    }

    // --- Step 2: query cold, loading partitions lazily -------------------------------------

    /** From a cold start (only the root resident) navigate typed getters; partitions load on touch. */
    public ColdQuery step2QueryCold(Partition root) {
        unloadAllExcept(root);
        long residentAtStart = resident();

        // snippet:start cold-query
        Library system = (Library) root.root();
        Library branch1 = system.getBranches().get(1);        // resolves → loads branch 1's partition
        long residentAfterTouch = resident();                 // snippet:hide

        List<Book> catalog = branch1.getBooks();
        Book crossRefBook = catalog.get(catalog.size() - 1);  // the "featured author" book
        Writer author = crossRefBook.getAuthor();             // cross-partition → loads branch 0
        // snippet:end cold-query
        long residentAfterCrossRef = resident();

        say("2. Query cold", "resident %d → touch '%s' → %d → follow author '%s' → %d.",
                residentAtStart, branch1.getName(), residentAfterTouch, author.getName(), residentAfterCrossRef);
        return new ColdQuery(residentAtStart, residentAfterTouch, residentAfterCrossRef,
                crossRefBook.getTitle(), author.getName());
    }

    // --- Step 3: bound memory with eviction ------------------------------------------------

    /** Install an LRU budget; visiting every branch keeps the resident set bounded, not unbounded. */
    public long step3BoundMemory(Partition root, int budget) {
        unloadAllExcept(root);
        // The model's root holds the branch proxies, so it is auto-protected while the model is in
        // use and stays resident with no manual pin (DefaultEvictionManager.setProtectRoots).
        // snippet:start bound-memory
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(budget);
        manager.installEviction(eviction);  // the in-use model root is auto-protected — no manual pin

        Library system = (Library) root.root();
        for (Library branch : system.getBranches()) {
            branch.getName();               // resolve → load; the manager evicts past the budget as it goes
        }
        // resident stays within the budget (root + a rotating branch), not the whole model
        // snippet:end bound-memory
        long resident = resident();
        say("3. Bound memory", "visited %d branches with budget %d → resident %d (bounded).",
                system.getBranches().size(), budget, resident);
        manager.installEviction(null); // detach so later steps are unaffected
        return resident;
    }

    // --- Step 4: edit and re-partition incrementally ---------------------------------------

    /** Add a branch through the normal EMF API; on save a new partition materializes. */
    public Maintenance step4EditAndSave(Partition root) {
        int filesBefore = manager.partitions().size();
        // snippet:start edit-and-save
        Library system = (Library) root.root();

        Library popup = SampleLibrary.build(1, 2).getBranches().get(0);   // a new branch
        popup.setName("Pop-up Branch");
        system.getBranches().add(popup);
        boolean pendingBeforeSave = manager.hasPendingMaintenance();     // true: the branch awaits a partition

        manager.save();   // writes the new branch's partition file; untouched partitions are not rewritten
        // snippet:end edit-and-save
        int filesAfter = manager.partitions().size();
        say("4. Edit + maintain", "added a branch (pending=%s) → partitions %d → %d.",
                pendingBeforeSave, filesBefore, filesAfter);
        return new Maintenance(filesBefore, filesAfter, pendingBeforeSave);
    }

    public record ColdQuery(long residentAtStart, long residentAfterTouch, long residentAfterCrossRef,
                            String crossRefBookTitle, String crossRefAuthorName) {
    }

    public record Maintenance(int partitionsBefore, int partitionsAfter, boolean pendingBeforeSave) {
    }

    // --- helpers ---------------------------------------------------------------------------

    private long resident() {
        return manager.partitions().stream().filter(Partition::isLoaded).count();
    }

    private void unloadAllExcept(Partition keep) {
        for (Partition p : manager.partitions()) {
            if (!p.id().equals(keep.id())) {
                p.resource().unload();
            }
        }
    }

    private static void say(String step, String fmt, Object... args) {
        System.out.printf("  [%s] %s%n", step, String.format(fmt, args));
    }

    public static void main(String[] args) throws IOException {
        Path workdir = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("library-tutorial");
        System.out.println("=== Tessera tutorial: partitioning a generated extended-library model ===");
        LibraryTutorial tutorial = new LibraryTutorial(workdir);
        Partition root = tutorial.step1Partition(6, 5);
        tutorial.step2QueryCold(root);
        tutorial.step3BoundMemory(root, 2);
        tutorial.step4EditAndSave(root);
        System.out.println("=== Done. Partition files under " + workdir + "/partitions ===");
    }
}
