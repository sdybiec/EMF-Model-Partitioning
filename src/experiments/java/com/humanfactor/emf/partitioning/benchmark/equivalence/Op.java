// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.InternalEList;

import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;

/**
 * One operation of an equivalence sequence (docs/research/experiment-plan.md, workstream 5). An
 * operation names objects only by persistent ID; every arm looks each one up afresh by walking the
 * containment path of IDs from the root, and applies exactly the same EMF calls. Split and merge are
 * Tessera's repartitioning operations, which must not change the logical model; on the monolith they
 * are no-ops. Where an operation needs derived steps (removing an object
 * first clears every reference into it), they are computed from the monolith, the reference arm, at
 * apply time, so a shrunk sequence stays consistent.
 *
 * @param type what it does
 * @param args its operands: IDs, feature names and values
 */
record Op(Type type, List<String> args) {

    enum Type {
        SET_ATTRIBUTE, ADD_BOOK, REMOVE_BOOK, ADD_LOAN, REMOVE_LOAN, ADD_BORROWER, MOVE_BOOK, SET_AUTHOR,
        SET_LOAN_ITEM, REORDER, ADD_BRANCH, REMOVE_BRANCH, SAVE, EVICT_NOW, REOPEN, SPLIT, MERGE,
        /**
         * Reload from storage the partition that holds an object ({@code refresh}), as an application does to drop
         * a partition's unsaved changes: its argument is the object. Applied only while nothing has been edited
         * since the last save, so that it drops no edit and, like a split or a merge, must not change the logical
         * model; a split or a merge since that save is what it meets, or a save that failed, on the object store (a
         * failed write to a file is torn, and nothing reloads it). A no-op on the monolith.
         */
        REFRESH,
        /** Undo the last edit, as an application does: only on an EMF Transaction cell. */
        UNDO,
        /** Redo the last undone edit: only on an EMF Transaction cell. */
        REDO,
        /**
         * Fail Tessera's n-th storage write or delete from now, whichever operation makes it ({@link FaultInjector}):
         * its argument is n. Nothing in the logical model may be lost, and the next save that succeeds must leave
         * storage consistent again.
         */
        FAULT,
        /**
         * Fail Tessera's n-th storage read from now, of a partition file or a sidecar shard, whichever operation makes
         * it ({@link FaultInjector#armRead}): its argument is n. Tessera reports the failure, and an application tries
         * again: Tessera's records must agree with one another right after the failure, and the retry must succeed.
         */
        FAULT_READ,
        /**
         * Another session on the same object store makes an edit and commits it ({@code Arm.Tessera#otherSession}):
         * its arguments are the edit, as an operation. Only on object-store cells with plain access.
         */
        OTHER,
        /**
         * Keep a reference to a book, as an editor keeps its selection while the user browses elsewhere: its argument
         * is the book. Drawn only by a run with editor operations ({@link EquivalenceRun#withEditor}).
         */
        SELECT,
        /**
         * Set the kept book's title through EMF.Edit's command stack, as an editor adapted to Tessera does: it first
         * asks for the live object ({@code PartitionManager.current}), so a book whose partition was evicted, split,
         * merged or reloaded since it was selected is edited all the same (ADR 0019). Its argument is the title.
         */
        SET_SELECTED
    }

    /** The operations only a run with editor operations draws. */
    static final Set<Type> EDITOR = EnumSet.of(Type.SELECT, Type.SET_SELECTED);

    /** The operations only an EMF Transaction cell has. */
    static final Set<Type> UNDO_REDO = EnumSet.of(Type.UNDO, Type.REDO);

    /** The operations after which the arms are compared: every save, reopen, eviction, repartitioning, undo and redo. */
    static final Set<Type> CHECKPOINTS = EnumSet.of(Type.SAVE, Type.REOPEN, Type.EVICT_NOW, Type.SPLIT, Type.MERGE,
            Type.REFRESH, Type.UNDO, Type.REDO);

    /** The operations that edit the model, as an application does, rather than call the partition manager. */
    static final Set<Type> EDITS = EnumSet.complementOf(EnumSet.of(Type.SAVE, Type.EVICT_NOW, Type.REOPEN, Type.SPLIT,
            Type.MERGE, Type.REFRESH, Type.UNDO, Type.REDO, Type.FAULT, Type.FAULT_READ, Type.OTHER, Type.SELECT));

    /**
     * The edits another session makes ({@code OTHER}): ones that change a partition's content alone, so neither
     * session changes the catalog or the reverse-reference index, which Tessera has no way to refresh.
     */
    static final Set<Type> CONTENT_ONLY = EnumSet.of(Type.SET_ATTRIBUTE, Type.REORDER, Type.ADD_BORROWER);

    /** The most writes ahead a {@code FAULT} arms: a save writes a few partitions and sidecar shards. */
    static final int FAULT_REACH = 6;

    /** Relative weights of the operation types. */
    static final Map<Type, Integer> WEIGHTS = Map.ofEntries(
            Map.entry(Type.SET_ATTRIBUTE, 24), Map.entry(Type.ADD_BOOK, 6), Map.entry(Type.REMOVE_BOOK, 4),
            Map.entry(Type.ADD_LOAN, 6), Map.entry(Type.REMOVE_LOAN, 4), Map.entry(Type.ADD_BORROWER, 4),
            Map.entry(Type.MOVE_BOOK, 8), Map.entry(Type.SET_AUTHOR, 8), Map.entry(Type.SET_LOAN_ITEM, 6),
            Map.entry(Type.REORDER, 6), Map.entry(Type.ADD_BRANCH, 2), Map.entry(Type.REMOVE_BRANCH, 1),
            Map.entry(Type.SAVE, 6), Map.entry(Type.EVICT_NOW, 6), Map.entry(Type.REOPEN, 2),
            Map.entry(Type.SPLIT, 3), Map.entry(Type.MERGE, 3), Map.entry(Type.REFRESH, 3),
            Map.entry(Type.UNDO, 5), Map.entry(Type.REDO, 3),
            Map.entry(Type.FAULT, 3), Map.entry(Type.FAULT_READ, 3), Map.entry(Type.OTHER, 4),
            Map.entry(Type.SELECT, 4), Map.entry(Type.SET_SELECTED, 8));

    static final String REGION = "Writer region";

    @Override
    public String toString() {
        return type + " " + String.join(" ", args);
    }

    /** Parse what {@link #toString} wrote. */
    static Op parse(String line) {
        String[] parts = line.trim().split(" ");
        return new Op(Type.valueOf(parts[0]), List.of(parts).subList(1, parts.length));
    }

    // --- generation, from the monolith's state ----------------------------------------------------------

    /**
     * A random operation, valid against the monolith's current model, or {@code null} if the drawn type
     * has nothing to work on (the caller draws again). {@code local} names the libraries that share the
     * model root's partition in Tessera (the root, and any branch merged into it): half the moves pick
     * their target among them when the book is in one, so moves within a partition are exercised as well
     * as moves across partitions.
     */
    static Op generate(Arm.Monolith monolith, Random random, Set<String> local, String newId) {
        return generate(monolith, random, local, newId, false);
    }

    /** As {@link #generate(Arm.Monolith, Random, Set, String)}, drawing {@code UNDO} and {@code REDO} too if {@code undo}. */
    static Op generate(Arm.Monolith monolith, Random random, Set<String> local, String newId, boolean undo) {
        return generate(monolith, random, local, newId, undo, false);
    }

    /** As {@link #generate(Arm.Monolith, Random, Set, String, boolean)}, and {@code OTHER} too if {@code other}. */
    static Op generate(Arm.Monolith monolith, Random random, Set<String> local, String newId, boolean undo,
                       boolean other) {
        return generate(monolith, random, local, newId, undo, other, false);
    }

    /**
     * As {@link #generate(Arm.Monolith, Random, Set, String, boolean, boolean)}, and the editor's operations too if
     * {@code editor}. Without it, what is drawn is what it was before they were added: a type left out adds nothing
     * to the weights, so the same seed draws the same sequence.
     */
    static Op generate(Arm.Monolith monolith, Random random, Set<String> local, String newId, boolean undo,
                       boolean other, boolean editor) {
        Set<Type> allowed = EnumSet.allOf(Type.class);
        if (!editor) {
            allowed.removeAll(EDITOR);
        }
        if (!undo) {
            allowed.removeAll(UNDO_REDO);
        }
        if (!other) {
            allowed.remove(Type.OTHER);
        }
        return generate(monolith, random, local, newId, allowed);
    }

    /** A random operation of a type in {@code allowed}, or {@code null} (see {@link #generate(Arm.Monolith, Random, Set, String)}). */
    static Op generate(Arm.Monolith monolith, Random random, Set<String> local, String newId,
                               Set<Type> allowed) {
        Type type = draw(random, allowed);
        LibraryMetamodel mm = monolith.mm;
        EObject root = monolith.root();
        List<EObject> branches = new ArrayList<>();
        for (EObject library : mm.many(root, mm.branches)) {
            if (!String.valueOf(library.eGet(mm.libraryName)).startsWith(REGION)) {
                branches.add(library);
            }
        }
        if (branches.isEmpty() && type != Type.ADD_BRANCH && type != Type.SAVE && type != Type.EVICT_NOW
                && type != Type.REOPEN && type != Type.FAULT && type != Type.FAULT_READ && type != Type.OTHER
                && !UNDO_REDO.contains(type)) {
            return null;
        }
        EObject branch = branches.isEmpty() ? null : branches.get(random.nextInt(branches.size()));
        EObject other = branches.isEmpty() ? null : branches.get(random.nextInt(branches.size()));
        return switch (type) {
            case SET_ATTRIBUTE -> setAttribute(mm, branch, random);
            case ADD_BOOK -> op(type, id(branch), newId, "Book-" + newId);
            case REMOVE_BOOK -> orNull(pick(mm.many(branch, mm.books), random), book -> op(type, id(book)));
            case ADD_LOAN -> {
                EObject borrower = pick(mm.many(branch, mm.borrowers), random);
                EObject item = pick(mm.many(other, mm.books), random); // often in another branch
                yield borrower == null || item == null ? null : op(type, id(branch), newId, id(item), id(borrower));
            }
            case REMOVE_LOAN -> orNull(pick(mm.many(branch, mm.loans), random), loan -> op(type, id(loan)));
            case ADD_BORROWER -> op(type, id(branch), newId, "First-" + newId, "Last-" + newId);
            case MOVE_BOOK -> moveBook(mm, root, branch, other, local, random);
            case SET_AUTHOR -> {
                EObject book = pick(mm.many(branch, mm.books), random);
                List<EObject> writers = new ArrayList<>(mm.many(other, mm.writers)); // another branch's, or
                writers.addAll(sharedWriters(mm, root, branch));                     // a shared writer
                EObject writer = pick(writers, random);
                yield book == null || writer == null ? null : op(type, id(book), id(writer));
            }
            case SET_LOAN_ITEM -> {
                EObject loan = pick(mm.many(branch, mm.loans), random);
                EObject book = pick(mm.many(other, mm.books), random);
                yield loan == null || book == null ? null : op(type, id(loan), id(book));
            }
            case REORDER -> {
                EReference list = List.of(mm.books, mm.loans, mm.borrowers, mm.writers).get(random.nextInt(4));
                int size = mm.many(branch, list).size();
                yield size < 2 ? null : op(type, id(branch), list.getName(), Integer.toString(random.nextInt(size)),
                        Integer.toString(random.nextInt(size)));
            }
            case ADD_BRANCH -> op(type, newId, "Branch-" + newId);
            case REMOVE_BRANCH -> branches.size() < 3 ? null : op(type, id(branch));
            case SAVE, EVICT_NOW, REOPEN, UNDO, REDO -> op(type);
            case FAULT, FAULT_READ -> op(type, Integer.toString(1 + random.nextInt(FAULT_REACH)));
            case OTHER -> {
                Op edit = generate(monolith, random, local, newId, EnumSet.copyOf(CONTENT_ONLY));
                if (edit == null) {
                    yield null;
                }
                List<String> args = new ArrayList<>();
                args.add(edit.type.name());
                args.addAll(edit.args);
                yield new Op(type, args);
            }
            case SPLIT -> random.nextInt(3) == 0 ? op(type, id(branch)) // re-split a branch merged earlier
                    : orNull(pick(mm.many(branch, mm.books), random), book -> op(type, id(book)));
            case MERGE -> random.nextInt(3) == 0
                    ? orNull(pick(mm.many(branch, mm.books), random), book -> op(type, id(book))) // a split book
                    : op(type, id(branch));
            case REFRESH -> random.nextInt(3) == 0
                    ? orNull(pick(mm.many(branch, mm.books), random), book -> op(type, id(book))) // a split book's
                    : op(type, id(branch));
            case SELECT -> orNull(pick(mm.many(branch, mm.books), random), book -> op(type, id(book)));
            case SET_SELECTED -> monolith.selection() == null ? null : op(type, "Title-" + newId);
        };
    }

    /** A move across partitions, or, half the time when possible, within the root's partition. */
    private static Op moveBook(LibraryMetamodel mm, EObject root, EObject branch, EObject other, Set<String> local,
                               Random random) {
        if (random.nextBoolean() && local.size() >= 2) {
            List<EObject> libraries = new ArrayList<>();
            libraries.add(root);
            for (EObject library : mm.many(root, mm.branches)) {
                if (local.contains(id(library))) {
                    libraries.add(library);
                }
            }
            EObject from = pick(libraries, random);
            EObject to = pick(libraries, random);
            EObject book = pick(mm.many(from, mm.books), random);
            if (book != null && from != to) {
                return op(Type.MOVE_BOOK, id(book), id(to));
            }
        }
        return other == branch ? null
                : orNull(pick(mm.many(branch, mm.books), random), book -> op(Type.MOVE_BOOK, id(book), id(other)));
    }

    private static Op setAttribute(LibraryMetamodel mm, EObject branch, Random random) {
        if (random.nextBoolean()) {
            EObject book = pick(mm.many(branch, mm.books), random);
            if (book == null) {
                return null;
            }
            return switch (random.nextInt(4)) {
                case 0 -> op(Type.SET_ATTRIBUTE, id(book), "title", "Title-" + random.nextInt(1_000_000));
                case 1 -> op(Type.SET_ATTRIBUTE, id(book), "pages", Integer.toString(1 + random.nextInt(2_000)));
                case 2 -> op(Type.SET_ATTRIBUTE, id(book), "copies", Integer.toString(random.nextInt(9)));
                default -> op(Type.SET_ATTRIBUTE, id(book), "category",
                        EcoreUtil.convertToString(mm.bookCategory.getEAttributeType(), mm.category(random.nextInt(mm.categoryCount()))));
            };
        }
        EObject loan = pick(mm.many(branch, mm.loans), random);
        if (loan == null) {
            return null;
        }
        return switch (random.nextInt(3)) {
            case 0 -> op(Type.SET_ATTRIBUTE, id(loan), "checkoutDate", Long.toString(1_700_000_000_000L + random.nextInt(1_000_000)));
            case 1 -> op(Type.SET_ATTRIBUTE, id(loan), "dueDate", Long.toString(1_800_000_000_000L + random.nextInt(1_000_000)));
            default -> op(Type.SET_ATTRIBUTE, id(loan), "returned", Boolean.toString(random.nextBoolean()));
        };
    }

    /** The shared writers a branch's books may cite: the root's, or every writer region's. */
    static List<EObject> sharedWriters(LibraryMetamodel mm, EObject root, EObject branch) {
        List<EObject> writers = new ArrayList<>(mm.many(root, mm.writers));
        for (EObject library : mm.many(root, mm.branches)) {
            if (String.valueOf(library.eGet(mm.libraryName)).startsWith(REGION)) {
                writers.addAll(mm.many(library, mm.writers));
            }
        }
        return writers;
    }

    private static Type draw(Random random, Set<Type> allowed) {
        int total = 0;
        for (Type type : Type.values()) {
            total += allowed.contains(type) ? WEIGHTS.get(type) : 0;
        }
        int draw = random.nextInt(total);
        for (Type type : Type.values()) {
            if (allowed.contains(type)) {
                draw -= WEIGHTS.get(type);
                if (draw < 0) {
                    return type;
                }
            }
        }
        throw new IllegalStateException("unreachable");
    }

    private static Op orNull(EObject object, java.util.function.Function<EObject, Op> make) {
        return object == null ? null : make.apply(object);
    }

    private static EObject pick(List<EObject> from, Random random) {
        return from.isEmpty() ? null : from.get(random.nextInt(from.size()));
    }

    private static String id(EObject object) {
        return Arm.idOf(object);
    }

    private static Op op(Type type, String... args) {
        return new Op(type, List.of(args));
    }

    // --- application ---------------------------------------------------------------------------------------

    /** The edit another session makes: what an {@code OTHER} carries. */
    Op inner() {
        if (type != Type.OTHER) {
            throw new IllegalStateException(type + " carries no edit");
        }
        return new Op(Type.valueOf(args.get(0)), args.subList(1, args.size()));
    }

    /** The IDs this operation names, all of which must exist for it to apply. */
    List<String> operands() {
        return switch (type) {
            case SET_ATTRIBUTE, REMOVE_BOOK, REMOVE_LOAN, REMOVE_BRANCH, SPLIT, MERGE, REFRESH -> List.of(args.get(0));
            case ADD_BOOK, ADD_BORROWER -> List.of(args.get(0));
            case ADD_LOAN -> List.of(args.get(0), args.get(2), args.get(3));
            case MOVE_BOOK, SET_AUTHOR, SET_LOAN_ITEM -> List.of(args.get(0), args.get(1));
            case REORDER -> List.of(args.get(0));
            case SELECT -> List.of(args.get(0));
            case ADD_BRANCH, SAVE, EVICT_NOW, REOPEN, UNDO, REDO, FAULT, FAULT_READ, SET_SELECTED -> List.of();
            case OTHER -> inner().operands();
        };
    }

    /** The IDs this operation creates, which must not exist yet. */
    List<String> creates() {
        return switch (type) {
            case ADD_BOOK, ADD_BORROWER, ADD_LOAN -> List.of(args.get(1));
            case ADD_BRANCH -> List.of(args.get(0), args.get(0) + "w", args.get(0) + "b");
            case OTHER -> inner().creates();
            default -> List.of();
        };
    }

    /** A reference to clear before a removal: {@code feature} of {@code source}, which points at {@code target}. */
    record Clear(String source, String feature, String target) {
    }

    /**
     * Before removing the subtree rooted at {@code removedId}, every reference that crosses its boundary
     * must go, in either direction, or the model would keep dangling references. Computed on the monolith.
     */
    static List<Clear> clearsFor(Arm.Monolith monolith, String removedId) {
        EObject removed = monolith.byId(removedId);
        // In containment order, never in hash order: the Tessera arm applies the clears in this order, which
        // decides what it loads and so what eviction unloads, and identity hashes differ from JVM to JVM.
        Set<EObject> subtree = new LinkedHashSet<>();
        subtree.add(removed);
        removed.eAllContents().forEachRemaining(subtree::add);
        List<Clear> clears = new ArrayList<>();
        for (EObject inside : subtree) { // outgoing references with an opposite outside the subtree
            for (EReference reference : inside.eClass().getEAllReferences()) {
                if (reference.isContainment() || reference.isContainer() || reference.getEOpposite() == null) {
                    continue;
                }
                for (EObject target : targets(inside, reference)) {
                    if (!subtree.contains(target)) {
                        clears.add(new Clear(Arm.idOf(inside), reference.getName(), Arm.idOf(target)));
                    }
                }
            }
        }
        Map<EObject, Collection<EStructuralFeature.Setting>> usages =
                EcoreUtil.UsageCrossReferencer.findAll(subtree, monolith.resource());
        for (EObject used : subtree) { // incoming references with no opposite, by target in containment order
            Collection<EStructuralFeature.Setting> settings = usages.getOrDefault(used, List.of());
            for (EStructuralFeature.Setting setting : settings) {
                EReference reference = (EReference) setting.getEStructuralFeature();
                if (subtree.contains(setting.getEObject()) || reference.isContainment() || reference.isContainer()
                        || reference.getEOpposite() != null) {
                    continue;
                }
                for (EObject target : targets(setting.getEObject(), reference)) {
                    if (subtree.contains(target)) {
                        clears.add(new Clear(Arm.idOf(setting.getEObject()), reference.getName(), Arm.idOf(target)));
                    }
                }
            }
        }
        return clears;
    }

    @SuppressWarnings("unchecked")
    private static List<EObject> targets(EObject owner, EReference reference) {
        Object value = owner.eGet(reference, false);
        return reference.isMany() ? List.copyOf((List<EObject>) value) : value == null ? List.of() : List.of((EObject) value);
    }

    /**
     * Apply this operation to {@code arm}. {@code paths} gives every operand's containment path of IDs,
     * from the monolith before it applied the operation; {@code clears} the references a removal clears.
     */
    void apply(Arm arm, Map<String, List<String>> paths, List<Clear> clears) {
        LibraryMetamodel mm = arm.mm;
        Lookup at = new Lookup(arm, paths);
        try {
            switch (type) {
                case SET_ATTRIBUTE -> {
                    EObject object = at.get(args.get(0));
                    EAttribute attribute = (EAttribute) object.eClass().getEStructuralFeature(args.get(1));
                    object.eSet(attribute, EcoreUtil.createFromString(attribute.getEAttributeType(), args.get(2)));
                }
                case ADD_BOOK -> {
                    EObject branch = at.get(args.get(0));
                    EObject book = mm.create(mm.book);
                    mm.set(book, mm.bookTitle, args.get(2));
                    mm.add(branch, mm.books, book);
                    Arm.assignId(book, args.get(1));
                }
                case REMOVE_BOOK, REMOVE_LOAN, REMOVE_BRANCH -> {
                    for (Clear clear : clears) {
                        EObject source = at.get(clear.source());
                        EReference reference = (EReference) source.eClass().getEStructuralFeature(clear.feature());
                        if (reference.isMany()) {
                            List<?> list = (List<?>) source.eGet(reference);
                            int index = indexOf(source, reference, clear.target());
                            if (index >= 0) {
                                at.hold((EObject) list.get(index)); // resolve it, so its opposite end is updated too
                                list.remove(index);
                            }
                        } else {
                            at.hold((EObject) source.eGet(reference)); // resolve, so the opposite end is updated too
                            source.eSet(reference, null);
                        }
                        arm.releaseHeld(); // pin only what one step needs, so pins never fill the budget
                    }
                    EObject removed = at.get(args.get(0));
                    EObject container = removed.eContainer();
                    at.hold(container);
                    List<?> siblings = (List<?>) container.eGet(removed.eContainmentFeature());
                    siblings.remove(indexOf(container, removed.eContainmentFeature(), args.get(0)));
                }
                case ADD_LOAN -> {
                    EObject item = at.get(args.get(2));
                    EObject branch = at.get(args.get(0));
                    EObject borrower = at.get(args.get(3));
                    EObject loan = mm.create(mm.loan);
                    mm.set(loan, mm.loanCheckoutDate, 1_750_000_000_000L);
                    mm.set(loan, mm.loanDueDate, 1_760_000_000_000L);
                    mm.set(loan, mm.loanReturned, Boolean.FALSE);
                    mm.set(loan, mm.loanItem, item);
                    mm.set(loan, mm.loanBorrower, borrower);
                    mm.add(branch, mm.loans, loan);
                    Arm.assignId(loan, args.get(1));
                }
                case ADD_BORROWER -> {
                    EObject branch = at.get(args.get(0));
                    EObject borrower = mm.create(mm.borrower);
                    mm.set(borrower, mm.personFirstName, args.get(2));
                    mm.set(borrower, mm.personLastName, args.get(3));
                    mm.add(branch, mm.borrowers, borrower);
                    Arm.assignId(borrower, args.get(1));
                }
                case MOVE_BOOK -> {
                    EObject book = at.get(args.get(0));
                    at.hold(book.eContainer());
                    EObject target = at.get(args.get(1));
                    mm.add(target, mm.books, book); // EMF moves it out of its old container
                }
                case SET_AUTHOR -> {
                    EObject book = at.get(args.get(0));
                    at.hold((EObject) book.eGet(mm.bookAuthor)); // resolve the old author: its opposite list changes
                    EObject writer = at.get(args.get(1));
                    mm.set(book, mm.bookAuthor, writer);
                }
                case SET_LOAN_ITEM -> {
                    EObject book = at.get(args.get(1));
                    EObject loan = at.get(args.get(0));
                    mm.set(loan, mm.loanItem, book);
                }
                case REORDER -> {
                    EObject owner = at.get(args.get(0));
                    @SuppressWarnings("unchecked")
                    org.eclipse.emf.common.util.EList<EObject> list = (org.eclipse.emf.common.util.EList<EObject>)
                            owner.eGet(owner.eClass().getEStructuralFeature(args.get(1)));
                    list.move(Integer.parseInt(args.get(3)), Integer.parseInt(args.get(2)));
                }
                case ADD_BRANCH -> {
                    EObject root = arm.root();
                    EObject branch = mm.create(mm.library);
                    mm.set(branch, mm.libraryName, args.get(1));
                    mm.add(root, mm.branches, branch);
                    Arm.assignId(branch, args.get(0));
                    EObject writer = mm.create(mm.writer);
                    mm.set(writer, mm.writerName, "Writer-" + args.get(0));
                    mm.add(branch, mm.writers, writer);
                    Arm.assignId(writer, args.get(0) + "w");
                    EObject book = mm.create(mm.book);
                    mm.set(book, mm.bookTitle, "Book-" + args.get(0));
                    mm.set(book, mm.bookAuthor, writer);
                    mm.add(branch, mm.books, book);
                    Arm.assignId(book, args.get(0) + "b");
                }
                case UNDO -> arm.undo();
                case REDO -> arm.redo();
                case SAVE -> arm.save();
                case EVICT_NOW -> arm.evictNow();
                case REOPEN -> {
                    arm.reopen();
                    arm.select(null); // an editor that reopens the model starts with no selection
                }
                case SELECT -> arm.select(at.get(args.get(0)));
                case SET_SELECTED -> arm.setSelectedTitle(args.get(0));
                case SPLIT -> arm.split(at.get(args.get(0)));
                case MERGE -> arm.merge(at.get(args.get(0)));
                case REFRESH -> arm.refresh(at.get(args.get(0)));
                case FAULT -> arm.armFault(Integer.parseInt(args.get(0)));
                case FAULT_READ -> arm.armReadFault(Integer.parseInt(args.get(0)));
                case OTHER -> throw new IllegalStateException("the run applies OTHER, to each session");
            }
        } finally {
            arm.releaseHeld();
        }
    }

    /** Where the element with {@code id} sits in {@code owner}'s list {@code reference}, without resolving; -1 if absent. */
    static int indexOf(EObject owner, EStructuralFeature reference, String id) {
        List<?> raw = ((InternalEList<?>) owner.eGet(reference, false)).basicList();
        for (int i = 0; i < raw.size(); i++) {
            if (id.equals(Arm.idOf((EObject) raw.get(i)))) {
                return i;
            }
        }
        return -1;
    }

    /** Fresh lookup by containment path from the root. */
    static final class Lookup {
        private final Arm arm;
        private final Map<String, List<String>> paths;

        Lookup(Arm arm, Map<String, List<String>> paths) {
            this.arm = arm;
            this.paths = paths;
        }

        EObject get(String id) {
            List<String> path = paths.get(id);
            if (path == null) {
                throw new IllegalStateException("no path for " + id);
            }
            EObject found = arm.root();
            for (String step : path) {
                found = child(found, step);
            }
            hold(found);
            return found;
        }

        void hold(EObject object) {
            arm.hold(object);
        }

        /** The contained child with {@code id}, found without resolving its siblings, then resolved. */
        private EObject child(EObject parent, String id) {
            for (EReference containment : parent.eClass().getEAllContainments()) {
                if (!containment.isMany()) {
                    continue;
                }
                int index = indexOf(parent, containment, id);
                if (index >= 0) {
                    EObject child = (EObject) ((List<?>) parent.eGet(containment)).get(index);
                    hold(child);
                    return child;
                }
            }
            throw new IllegalStateException(arm.name + ": " + id + " is not a child of " + Arm.idOf(parent));
        }
    }
}
