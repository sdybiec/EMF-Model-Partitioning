// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.URIConverter;
import org.eclipse.emf.ecore.resource.URIHandler;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;
import com.humanfactor.emf.partitioning.store.PartitionStore;
import com.humanfactor.emf.partitioning.store.PartitionStoreUriHandler;

/**
 * Makes a save crash-consistent (docs/research/proposal-save-journal.md, option B): a stop at any point leaves the
 * store as before the save or, once a reader has applied its journal, as after it.
 *
 * <p>While a save runs, this handler sits among the resource set's URI handlers and takes every write and delete the
 * save makes, of partition files and sidecar shards alike, without changing what they name. Each write's bytes go at
 * once to a <em>staged</em> file of their own, so a failure to write them stops the save where it would stop today,
 * and a write on condition of a token is checked then, against the store as the save leaves it so far. Then, once
 * the save has made all its writes:
 * <ol>
 *   <li><b>Commit:</b> the journal is written, a list of every write and delete in order, ending in a line that
 *       counts them. A journal without that line was never committed.</li>
 *   <li><b>Apply:</b> each write and delete is made, in order, the writes from memory.</li>
 *   <li><b>Finish:</b> the journal is deleted, then the staged files.</li>
 * </ol>
 * A save that fails before its commit changes nothing stored; {@link #onFailed} undoes what the save had marked as
 * written. One that fails after its commit is finished by the next save, or by {@link #recover} on the next open.
 *
 * <p><b>Recovery.</b> {@link #recover} applies each committed journal it finds, from its staged files, and deletes
 * what an uncommitted one left. Applying is idempotent: a write whose target holds its bytes already is skipped, so a
 * journal stopped part way through its apply is applied again from the start. A write whose target holds neither the
 * token it expected nor its bytes was written by another session since: the journal stays, and recovery fails with a
 * {@link ConflictException}.
 */
final class SaveJournal implements URIHandler {

    /** The directory, under the manager's base URI, that holds journals and staged files. */
    static final String DIRECTORY = "journal";
    private static final String JOURNAL = ".journal";
    private static final String STAGED = ".staged";
    private static final String END = "END ";

    /** One write ({@code content} non-null) or delete; a conditional write expects {@code expected} (null: absent). */
    private record Op(URI target, byte[] content, boolean conditional, String expected, URI staged) {

        /** The op's journal line; its target relative to {@code root}, so a moved or copied store recovers in place. */
        String line(int index, URI root) {
            String where = relative(target, root);
            if (content == null) {
                return "D " + where;
            }
            return "W " + index + " " + (conditional ? "c" : "u") + " " + (expected == null ? "-" : expected) + " "
                    + where;
        }
    }

    private final URIConverter converter;
    private final URI directory;
    /**
     * {@code target} relative to {@code root} if it is in the store, else as it is. By scheme and path: a file URI
     * may or may not carry an empty authority ({@code file:/x} or {@code file:///x}) for the same file.
     */
    static String relative(URI target, URI root) {
        String path = target.path();
        if (path != null && Objects.equals(target.scheme(), root.scheme()) && path.startsWith(root.path())
                && !target.hasQuery() && !target.hasFragment()) {
            return path.substring(root.path().length());
        }
        return target.toString();
    }

    /** The store's base, as a directory: what the journal's targets are relative to. */
    private final URI root;
    private final java.util.function.Supplier<PartitionStore> store;

    /** Whether a save is recording its writes now. */
    private boolean recording;
    private String saveId;
    private final List<Op> ops = new ArrayList<>();
    /** What the save has written or deleted so far, by URI: its bytes, or {@code null} for deleted. */
    private final Map<URI, byte[]> overlay = new HashMap<>();
    /**
     * What this save has deleted. The bookkeeping dequeues a stale copy's delete only once the save is applied, so the
     * save's last pass over the queue meets the same delete again; by then the partition may be written anew at that
     * URI, and deleting it a second time would remove the new copy.
     */
    private final java.util.Set<URI> deleted = new java.util.HashSet<>();
    /** What to run once the save is applied, each with the index of the last op recorded before it: the op it follows. */
    private record AfterApply(int op, Runnable action) {
    }

    private final List<AfterApply> applied = new ArrayList<>();
    private final List<Runnable> committed = new ArrayList<>();
    private final List<Runnable> failed = new ArrayList<>();
    /** A committed journal of this session's whose apply did not finish: the next save finishes it first. */
    private boolean pending;
    /**
     * The versions this session's late applies stored, by URI: what a save wrote after it returned, when its apply
     * had failed. What the session captured of those partitions meanwhile, a queued delete's version, is older.
     */
    private final Map<URI, String> lateTokens = new HashMap<>();

    /**
     * Another manager's open finished this session's journal: its writes are all stored, and some may have been
     * written over since by another session. Apply nothing again, which could undo those; take on the versions of the
     * writes still there, and leave the others' partitions on their old versions, so this session's next save of one
     * conflicts (ADR 0008).
     */
    private void finishedElsewhere() {
        Set<Integer> superseded = new java.util.HashSet<>();
        for (int i = done; i < ops.size(); i++) {
            Op op = ops.get(i);
            if (op.conditional()) {
                if (Arrays.equals(bytesOrNull(op.target()), op.content())) {
                    lateTokens.put(op.target(), token(op.target()));
                } else {
                    superseded.add(i);
                }
            }
        }
        done = ops.size();
        pending = false;
        if (!recording) {
            converter.getURIHandlers().remove(this);
        }
        runApplied(superseded);
        leftover = null; // the other manager deleted the journal and its staged files
    }

    /** Run what waits for the save to be applied, but what follows a write another session has since replaced. */
    private void runApplied(Set<Integer> superseded) {
        List<AfterApply> all = new ArrayList<>(applied);
        applied.clear();
        for (AfterApply after : all) {
            if (!superseded.contains(after.op())) {
                after.action().run();
            }
        }
    }

    /** Whether {@code now}, the stored version of {@code uri}, is one this session wrote late, not another session. */
    boolean wroteLate(URI uri, String now) {
        return now != null && now.equals(lateTokens.get(uri));
    }

    /** How many of {@link #ops} this session has applied, so a retry resumes after them without reading anything. */
    private int done;
    /** Whether {@link #recover} has run for this manager. */
    private boolean recovered;
    /** The committed save's actions for a failure, run if it loses a conflict while it is applied. */
    private List<Runnable> failedAfterCommit = new ArrayList<>();

    SaveJournal(URIConverter converter, URI base, java.util.function.Supplier<PartitionStore> store) {
        this.converter = converter;
        this.directory = base.appendSegment(DIRECTORY);
        this.root = base.hasTrailingPathSeparator() ? base : base.appendSegment("");
        this.store = store;
    }

    /** Run before each journal is committed: marks the store as one only 2.5 and later open (ADR 0018). */
    private Runnable beforeCommit = () -> { };

    /** Run {@code action} before each journal is committed; a failure fails the commit, so nothing is stored. */
    void beforeCommit(Runnable action) {
        this.beforeCommit = Objects.requireNonNull(action, "action");
    }

    /** The handler that writes {@code uri} straight to the store, past this journal, while a save records. */
    URIHandler direct(URI uri) {
        return next(uri);
    }

    /** The journal of the save running on {@code converter}'s resource set, if one is recording. */
    static SaveJournal recordingOn(URIConverter converter) {
        for (URIHandler handler : converter.getURIHandlers()) {
            if (handler instanceof SaveJournal journal && journal.recording) {
                return journal;
            }
        }
        return null;
    }

    // ---- the save --------------------------------------------------------------------------------------------------

    /** Start recording a save's writes. First finishes a journal of this session's that a failed apply left. */
    void begin() {
        finishPending(true);
        dropLeftover(true);
        ops.clear();
        done = 0;
        overlay.clear();
        deleted.clear();
        applied.clear();
        committed.clear();
        failed.clear();
        saveId = Long.toString(System.currentTimeMillis(), 36) + "-" + UUID.randomUUID().toString().substring(0, 8);
        var handlers = converter.getURIHandlers();
        handlers.remove(this);
        handlers.add(0, this);
        recording = true;
    }

    /**
     * Run {@code action} once the save commits: from then on it is stored, whatever its apply does. Without a save
     * recording, at once.
     */
    void onCommitted(Runnable action) {
        if (recording) {
            committed.add(action);
        } else {
            action.run();
        }
    }

    /** Run {@code action} once the save's writes are in the store. Without a save recording, at once. */
    void onApplied(Runnable action) {
        if (recording) {
            applied.add(new AfterApply(ops.size() - 1, action));
        } else {
            action.run();
        }
    }

    /** Run {@code action} if the save fails before its commit, so nothing it wrote is stored. */
    void onFailed(Runnable action) {
        if (recording) {
            failed.add(action);
        }
    }

    /**
     * The save made all its writes: commit and apply them. A failure to commit changes nothing stored, undoes what the
     * save marked as written, and is thrown. Once committed, the save has succeeded: a failure to apply leaves the
     * journal for the next save or open to finish, and is not thrown. Until then this session reads what the save
     * wrote from the journal, not the stored copies it has not replaced yet.
     */
    void commitAndApply() throws IOException {
        recording = false;
        converter.getURIHandlers().remove(this);
        if (ops.isEmpty()) {
            runAll(committed);
            runApplied(Set.of());
            return;
        }
        try {
            beforeCommit.run();
            writeJournal();
        } catch (IOException | RuntimeException e) {
            abandon();
            throw e;
        }
        runAll(committed);
        pending = true;
        failedAfterCommit = new ArrayList<>(failed);
        failed.clear();
        try {
            finishPending(false);
        } catch (ConflictException e) {
            throw e; // finishPending settled it: the journal is gone and what the save wrote is changed again
        } catch (RuntimeException e) {
            // Committed, so the next save or open finishes it. Until then the stored copies are not all replaced: the
            // session reads the save's writes from here, so nothing it unloads or refreshes reads an old copy back.
            converter.getURIHandlers().add(0, this);
        }
    }

    /** The save failed before its commit: nothing it wrote is stored. Undo what it marked as written. */
    void abort() {
        if (!recording) {
            return;
        }
        recording = false;
        converter.getURIHandlers().remove(this);
        abandon();
    }

    private void abandon() {
        runAll(failed);
        for (Op op : ops) {
            if (op.staged() != null) {
                deleteQuietly(op.staged());
            }
        }
        deleteQuietly(journalFile(saveId));
        ops.clear();
        done = 0;
        applied.clear();
        committed.clear();
        failed.clear();
    }

    /** Apply this session's committed journal, from memory, then delete it and its staged files. */
    private void finishPending(boolean late) {
        if (!pending) {
            return;
        }
        if (late && !next(journalFile(saveId)).exists(journalFile(saveId), Map.of())) {
            finishedElsewhere();
            return;
        }
        try {
            ConflictException conflict = null;
            for (; done < ops.size(); done++) {
                Op op = ops.get(done);
                try {
                    apply(op, op.content(), false);
                    if (late && op.conditional()) {
                        lateTokens.put(op.target(), token(op.target()));
                    }
                } catch (ConflictException e) {
                    if (Arrays.equals(bytesOrNull(op.target()), op.content())) {
                        if (late) {
                            lateTokens.put(op.target(), token(op.target()));
                        }
                        continue; // another manager's open finished this journal first: the write is there
                    }
                    // Another session wrote this partition after the save checked it: the save loses (ADR 0008).
                    // Apply the rest and drop the journal, so no open replays a save that lost; what the save wrote
                    // stays changed here, against its old tokens, so its next save conflicts until it reloads.
                    conflict = conflict == null ? e : conflict;
                }
            }
            pending = false;
            if (!recording) {
                converter.getURIHandlers().remove(this); // the store holds what the session read from the journal
            }
            if (conflict != null) {
                runAll(failedAfterCommit); // the save lost: all of it is changed again
                deleteFinished();
                throw conflict;
            }
            runApplied(Set.of());
            deleteFinished();
        } catch (IOException | RuntimeException e) {
            if (e instanceof ConflictException) {
                throw (ConflictException) e;
            }
            // What this apply did make is stored, but its versions reach the session only when the journal is
            // finished: until then, what the session captures of those partitions, a queued delete's version, is
            // older than the store's. Note them, as for a late apply.
            for (int i = 0; i < done; i++) {
                Op made = ops.get(i);
                if (made.conditional()) {
                    try {
                        lateTokens.put(made.target(), token(made.target()));
                    } catch (RuntimeException ignored) {
                        // the store fails as the apply did: the next finish, late, notes it
                    }
                }
            }
            throw e instanceof IOException io
                    ? new UncheckedIOException("failed to apply the journal of a save; the next save or open applies it", io)
                    : (RuntimeException) e;
        }
    }

    // ---- recovery ---------------------------------------------------------------------------------------------------

    /**
     * Apply every committed journal in the store, oldest first, and delete what an uncommitted one left. A store with
     * no journal directory, or one this manager cannot list, has nothing to recover.
     */
    void recover() {
        List<URI> files = list();
        if (files.isEmpty()) {
            return;
        }
        Map<String, List<URI>> bySave = new TreeMap<>();
        for (URI file : files) {
            String name = file.lastSegment();
            int dot = name.indexOf('.');
            if (dot > 0) {
                bySave.computeIfAbsent(name.substring(0, dot), k -> new ArrayList<>()).add(file);
            }
        }
        for (var save : bySave.entrySet()) {
            URI journal = journalFile(save.getKey());
            try {
                // A journal that cannot be read is not taken for an uncommitted one: deleting it could lose a
                // committed save. The open fails, and recovers on its next try.
                List<String> lines = read(journal);
                if (lines != null && committed(lines)) {
                    for (Op op : parse(lines, save.getKey())) {
                        try {
                            byte[] content = op.content() == null ? null : bytesOrThrow(op.staged());
                            if (op.content() != null && content == null) {
                                if (!exists(journal)) {
                                    break; // another manager finished this journal meanwhile, and deleted its files
                                }
                                throw new FileNotFoundException("staged file missing: " + op.staged());
                            }
                            apply(op, content, true);
                        } catch (ConflictException e) {
                            // Another session wrote this partition after the save committed: the save lost it. Its
                            // writer, if it is still running, finds out on its next save.
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                if (e instanceof ConflictException conflict) {
                    throw conflict;
                }
                throw new UncheckedIOException("failed to recover journal " + journal.lastSegment(),
                        e instanceof IOException io ? io : new IOException(e));
            }
            if (deleteQuietly(journal)) {
                for (URI file : save.getValue()) {
                    deleteQuietly(file);
                }
            }
        }
    }

    /** {@link #recover}, the first time this is called for the manager. */
    void recoverOnce() {
        if (!recovered) {
            recover();
            recovered = true; // only once it succeeded: a failed recovery is tried again
        }
    }

    private static boolean committed(List<String> lines) {
        if (lines.isEmpty() || !lines.get(lines.size() - 1).startsWith(END)) {
            return false;
        }
        try {
            return Integer.parseInt(lines.get(lines.size() - 1).substring(END.length()).trim()) == lines.size() - 1;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private List<Op> parse(List<String> lines, String id) {
        List<Op> parsed = new ArrayList<>();
        for (String line : lines.subList(0, lines.size() - 1)) {
            String[] part = line.split(" ", 5);
            if (part[0].equals("D")) {
                parsed.add(new Op(URI.createURI(line.substring(2)).resolve(root), null, false, null, null));
            } else {
                int index = Integer.parseInt(part[1]);
                parsed.add(new Op(URI.createURI(part[4]).resolve(root), new byte[0], part[2].equals("c"),
                        part[3].equals("-") ? null : part[3], stagedFile(id, index, URI.createURI(part[4]))));
            }
        }
        return parsed;
    }

    // ---- applying one op ----------------------------------------------------------------------------------------------

    /**
     * Make {@code op} in the store. With {@code check}, idempotently, so a journal another manager may have applied in
     * part can be applied again from the start: a write whose target already holds its bytes is skipped. The writer
     * knows what it applied, and reads nothing.
     */
    private void apply(Op op, byte[] content, boolean check) throws IOException {
        if (op.content() == null) {
            URIHandler next = next(op.target());
            if (next.exists(op.target(), Map.of())) {
                next.delete(op.target(), Map.of());
            }
            return;
        }
        if (check) {
            byte[] there = bytesOrThrow(op.target());
            if (there != null && Arrays.equals(there, content)) {
                return; // applied already
            }
        }
        Map<String, Object> options = op.conditional()
                ? Map.of(PartitionStoreUriHandler.OPTION_EXPECTED_TOKEN,
                        op.expected() == null ? PartitionStoreUriHandler.ABSENT : op.expected())
                : Map.of();
        try (OutputStream out = next(op.target()).createOutputStream(op.target(), options)) {
            out.write(content);
        }
    }

    // ---- the handler: a save's writes and deletes ---------------------------------------------------------------------

    @Override
    public boolean canHandle(URI uri) {
        return recording || pending && overlay.containsKey(uri) && stillPending(uri);
    }

    /**
     * Whether the store still waits for this session's pending write or delete of {@code uri}: so far as the store can
     * tell, nothing has replaced it there since. A conditional write waits while the store holds the version it
     * expects; anything else, while the journal is still there. Once another manager's open has finished the journal,
     * or another session has written the partition, the session reads the store.
     */
    private boolean stillPending(URI uri) {
        for (int i = ops.size() - 1; i >= done; i--) {
            Op op = ops.get(i);
            if (op.target().equals(uri)) {
                if (op.conditional()) {
                    return Objects.equals(token(uri), op.expected());
                }
                break;
            }
        }
        URIHandler next = next(journalFile(saveId));
        return next.exists(journalFile(saveId), Map.of());
    }

    @Override
    public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
        if (!recording) { // pending: a write outside a save supersedes the committed one
            overlay.remove(uri);
            return HandlerChain.pass(this, uri, next(uri), h -> h.createOutputStream(uri, options));
        }
        boolean conditional = options != null && options.containsKey(PartitionStoreUriHandler.OPTION_EXPECTED_TOKEN);
        Object expectedOption = conditional ? options.get(PartitionStoreUriHandler.OPTION_EXPECTED_TOKEN) : null;
        String expected = expectedOption == PartitionStoreUriHandler.ABSENT ? null : (String) expectedOption;
        return new ByteArrayOutputStream() {
            private boolean closed;

            @Override
            public void close() throws IOException {
                if (closed) {
                    return;
                }
                closed = true;
                record(uri, toByteArray(), conditional, expected);
            }
        };
    }

    /** Record one write: check its condition against the store as the save leaves it so far, then stage its bytes. */
    private void record(URI uri, byte[] content, boolean conditional, String expected) throws IOException {
        if (conditional) {
            String now;
            if (overlay.containsKey(uri)) {
                if (overlay.get(uri) != null) {
                    throw new IllegalStateException(uri + " was written twice in one save");
                }
                now = null; // deleted earlier in this save
            } else {
                now = token(uri);
            }
            if (!Objects.equals(now, expected)) {
                throw new ConflictException(uri.lastSegment() + " changed in the store since it was read: expected "
                        + expected + " but was " + now);
            }
        }
        URI staged = stagedFile(saveId, ops.size(), uri);
        try (OutputStream out = next(staged).createOutputStream(staged, Map.of())) {
            out.write(content);
        }
        ops.add(new Op(uri, content, conditional, expected, staged));
        overlay.put(uri, content);
    }

    @Override
    public void delete(URI uri, Map<?, ?> options) throws IOException {
        if (!recording) { // pending: a delete outside a save supersedes the committed write
            overlay.remove(uri);
            HandlerChain.pass(this, uri, next(uri), h -> {
                h.delete(uri, options);
                return null;
            });
            return;
        }
        if (!deleted.add(uri)) {
            return; // deleted earlier in this save: once is the delete the bookkeeping queued
        }
        ops.add(new Op(uri, null, false, null, null));
        overlay.put(uri, null);
    }

    @Override
    public boolean exists(URI uri, Map<?, ?> options) {
        if (overlay.containsKey(uri)) {
            return overlay.get(uri) != null;
        }
        return HandlerChain.pass(this, uri, reader(uri), h -> h.exists(uri, options));
    }

    @Override
    public InputStream createInputStream(URI uri, Map<?, ?> options) throws IOException {
        if (overlay.containsKey(uri)) {
            byte[] content = overlay.get(uri);
            if (content == null) {
                throw new FileNotFoundException(uri + " is deleted by the save running");
            }
            return new ByteArrayInputStream(content);
        }
        return HandlerChain.pass(this, uri, reader(uri), h -> h.createInputStream(uri, options));
    }

    @Override
    public Map<String, ?> contentDescription(URI uri, Map<?, ?> options) throws IOException {
        return HandlerChain.pass(this, uri, reader(uri), h -> h.contentDescription(uri, options));
    }

    @Override
    public Map<String, ?> getAttributes(URI uri, Map<?, ?> options) {
        return HandlerChain.pass(this, uri, reader(uri), h -> h.getAttributes(uri, options));
    }

    @Override
    public void setAttributes(URI uri, Map<String, ?> attributes, Map<?, ?> options) throws IOException {
        HandlerChain.pass(this, uri, next(uri), h -> {
            h.setAttributes(uri, attributes, options);
            return null;
        });
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------

    private void writeJournal() throws IOException {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < ops.size(); i++) {
            text.append(ops.get(i).line(i, root)).append('\n');
        }
        text.append(END).append(ops.size()).append('\n');
        URI journal = journalFile(saveId);
        try (OutputStream out = next(journal).createOutputStream(journal, Map.of())) {
            out.write(text.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private URI journalFile(String id) {
        return directory.appendSegment(id + JOURNAL);
    }

    /** Where op {@code index} of save {@code id} stages its bytes: named after its target, for whoever looks. */
    private URI stagedFile(String id, int index, URI target) {
        return directory.appendSegment(id + "." + index + "." + target.lastSegment() + STAGED);
    }

    /** The store's token for {@code uri}, or {@code null} if it holds nothing there; on plain files, always null. */
    private String token(URI uri) {
        PartitionStore installed = store.get();
        return installed == null ? null : installed.versionToken(uri);
    }

    private List<URI> list() {
        PartitionStore installed = store.get();
        if (installed != null) {
            try {
                return installed.list(directory);
            } catch (UnsupportedOperationException e) {
                return List.of();
            }
        }
        if (!directory.isFile()) {
            return List.of();
        }
        File[] files = new File(directory.toFileString()).listFiles(File::isFile);
        List<URI> uris = new ArrayList<>();
        if (files != null) {
            for (File file : files) {
                uris.add(URI.createFileURI(file.getPath()));
            }
        }
        return uris;
    }

    private List<String> read(URI uri) throws IOException {
        byte[] content = bytesOrThrow(uri);
        return content == null ? null : new String(content, StandardCharsets.UTF_8).lines().toList();
    }

    private boolean exists(URI uri) {
        return next(uri).exists(uri, Map.of());
    }

    /** The bytes stored at {@code uri}, or {@code null} if nothing is; a failed read throws. */
    private byte[] bytesOrThrow(URI uri) throws IOException {
        URIHandler next = next(uri);
        if (!next.exists(uri, Map.of())) {
            return null;
        }
        try (InputStream in = next.createInputStream(uri, Map.of())) {
            return in.readAllBytes();
        }
    }

    private byte[] bytesOrNull(URI uri) {
        URIHandler next = next(uri);
        if (!next.exists(uri, Map.of())) {
            return null;
        }
        try (InputStream in = next.createInputStream(uri, Map.of())) {
            return in.readAllBytes();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Delete {@code uri} if it is there; whether it is gone. A failure leaves it for the next recovery. */
    private boolean deleteQuietly(URI uri) {
        try {
            URIHandler next = next(uri);
            if (next.exists(uri, Map.of())) {
                next.delete(uri, Map.of());
            }
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Delete a finished save's journal, then its staged files. The staged files stay if the journal does: a committed
     * journal whose staged files are gone could not be applied again.
     */
    private void deleteFinished() {
        List<URI> files = new ArrayList<>();
        files.add(journalFile(saveId));
        for (Op op : ops) {
            if (op.staged() != null) {
                files.add(op.staged());
            }
        }
        leftover = files;
        dropLeftover(false); // the save is done either way: the next save tries again first
    }

    /**
     * The files of a save that finished, whose journal could not be deleted: an open would apply that journal again,
     * over whatever is saved after it. {@code null} when none.
     */
    private List<URI> leftover;

    /**
     * Delete a finished save's journal, then its staged files. Before another save: if the journal cannot be deleted,
     * that save fails before it changes anything, so no open replays the finished one over it.
     */
    private void dropLeftover(boolean beforeSave) {
        if (leftover == null) {
            return;
        }
        try {
            URIHandler next = next(leftover.get(0));
            if (next.exists(leftover.get(0), Map.of())) {
                next.delete(leftover.get(0), Map.of());
            }
        } catch (IOException | RuntimeException e) {
            if (!beforeSave) {
                return;
            }
            // The cause is kept: a caller tells a storage failure from a bug by it.
            throw new UncheckedIOException(new IOException("cannot delete the finished journal "
                    + leftover.get(0).lastSegment() + "; nothing is saved until it is deleted", e));
        }
        for (URI staged : leftover.subList(1, leftover.size())) {
            deleteQuietly(staged);
        }
        leftover = null;
    }

    private static void runAll(List<Runnable> actions) {
        List<Runnable> copy = new ArrayList<>(actions);
        actions.clear();
        copy.forEach(Runnable::run);
    }

    /**
     * The handler that reads {@code uri} for the session while the save records: the pending-delete guard included, so
     * the save does not see a deleted partition's stored copy any more than the session does.
     */
    private URIHandler reader(URI uri) {
        for (URIHandler handler : converter.getURIHandlers()) {
            if (handler != this && handler.canHandle(uri)) {
                return handler;
            }
        }
        throw new IllegalStateException("no URI handler for " + uri);
    }

    /** The handler that stores {@code uri}: past the pending-delete guard, which hides copies the save may delete. */
    private URIHandler next(URI uri) {
        for (URIHandler handler : converter.getURIHandlers()) {
            if (handler != this && !(handler instanceof PendingDeleteGuard) && handler.canHandle(uri)) {
                return handler;
            }
        }
        throw new IllegalStateException("no URI handler for " + uri);
    }
}
