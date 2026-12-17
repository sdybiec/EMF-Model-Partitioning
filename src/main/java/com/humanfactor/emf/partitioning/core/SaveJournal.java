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

        String line(int index) {
            if (content == null) {
                return "D " + target;
            }
            return "W " + index + " " + (conditional ? "c" : "u") + " " + (expected == null ? "-" : expected) + " "
                    + target;
        }
    }

    private final URIConverter converter;
    private final URI directory;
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
    private final List<Runnable> applied = new ArrayList<>();
    private final List<Runnable> failed = new ArrayList<>();
    /** A committed journal of this session's whose apply did not finish: the next save finishes it first. */
    private boolean pending;
    /** Whether {@link #recover} has run for this manager. */
    private boolean recovered;
    /** The committed save's actions for a failure, run if its apply fails. */
    private List<Runnable> failedAfterCommit = new ArrayList<>();

    SaveJournal(URIConverter converter, URI base, java.util.function.Supplier<PartitionStore> store) {
        this.converter = converter;
        this.directory = base.appendSegment(DIRECTORY);
        this.store = store;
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
        finishPending();
        ops.clear();
        overlay.clear();
        deleted.clear();
        applied.clear();
        failed.clear();
        saveId = Long.toString(System.currentTimeMillis(), 36) + "-" + UUID.randomUUID().toString().substring(0, 8);
        var handlers = converter.getURIHandlers();
        handlers.remove(this);
        handlers.add(0, this);
        recording = true;
    }

    /** Run {@code action} once the save's writes are in the store. Without a save recording, at once. */
    void onApplied(Runnable action) {
        if (recording) {
            applied.add(action);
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
     * The save made all its writes: commit and apply them. A failure to commit changes nothing stored, and undoes
     * what the save marked as written; a failure to apply leaves the journal committed, for the next save or open.
     */
    void commitAndApply() throws IOException {
        recording = false;
        converter.getURIHandlers().remove(this);
        if (ops.isEmpty()) {
            runAll(applied);
            return;
        }
        try {
            writeJournal();
        } catch (IOException | RuntimeException e) {
            abandon();
            throw e;
        }
        pending = true;
        failedAfterCommit = new ArrayList<>(failed);
        failed.clear();
        try {
            finishPending();
        } catch (ConflictException e) {
            throw e; // finishPending settled it: the journal is gone and what the save wrote is changed again
        } catch (RuntimeException e) {
            // Committed, so the next save or open finishes it. Until then the stored copies are the old ones: what the
            // save wrote stays changed in this session, so nothing unloads it and reads the old copy back.
            runAll(failedAfterCommit);
            throw e;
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
        applied.clear();
        failed.clear();
    }

    /** Apply this session's committed journal, from memory, then delete it and its staged files. */
    private void finishPending() {
        if (!pending) {
            return;
        }
        try {
            ConflictException conflict = null;
            for (Op op : ops) {
                try {
                    apply(op, op.content());
                } catch (ConflictException e) {
                    // Another session wrote this partition after the save checked it: the save loses (ADR 0008).
                    // Apply the rest and drop the journal, so no open replays a save that lost; what the save wrote
                    // stays changed here, against its old tokens, so its next save conflicts until it reloads.
                    conflict = conflict == null ? e : conflict;
                }
            }
            pending = false;
            if (conflict != null) {
                runAll(failedAfterCommit);
                deleteQuietly(journalFile(saveId));
                for (Op op : ops) {
                    if (op.staged() != null) {
                        deleteQuietly(op.staged());
                    }
                }
                throw conflict;
            }
            runAll(applied);
            deleteQuietly(journalFile(saveId)); // first: a journal left behind with its staged files is applied again
            for (Op op : ops) {
                if (op.staged() != null) {
                    deleteQuietly(op.staged());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("failed to apply the journal of a save; the next save or open applies it", e);
        }
    }

    // ---- recovery ---------------------------------------------------------------------------------------------------

    /**
     * Apply every committed journal in the store, oldest first, and delete what an uncommitted one left. A store with
     * no journal directory, or one this manager cannot list, has nothing to recover.
     */
    void recover() {
        recovered = true;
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
            List<String> lines = read(journal);
            if (lines != null && committed(lines)) {
                try {
                    for (Op op : parse(lines, save.getKey())) {
                        try {
                            apply(op, op.content() == null ? null : bytes(op.staged()));
                        } catch (ConflictException e) {
                            // Another session wrote this partition after the save committed: the save lost it. Its
                            // writer, if it is still running, finds out on its next save.
                        }
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException("failed to apply journal " + journal.lastSegment(), e);
                }
            }
            deleteQuietly(journal);
            for (URI file : save.getValue()) {
                deleteQuietly(file);
            }
        }
    }

    /** {@link #recover}, the first time this is called for the manager. */
    void recoverOnce() {
        if (!recovered) {
            recover();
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
                parsed.add(new Op(URI.createURI(line.substring(2)), null, false, null, null));
            } else {
                int index = Integer.parseInt(part[1]);
                parsed.add(new Op(URI.createURI(part[4]), new byte[0], part[2].equals("c"),
                        part[3].equals("-") ? null : part[3], stagedFile(id, index)));
            }
        }
        return parsed;
    }

    // ---- applying one op ----------------------------------------------------------------------------------------------

    /** Make {@code op} in the store: idempotently, so a journal can be applied again from the start. */
    private void apply(Op op, byte[] content) throws IOException {
        if (op.content() == null) {
            URIHandler next = next(op.target());
            if (next.exists(op.target(), Map.of())) {
                next.delete(op.target(), Map.of());
            }
            return;
        }
        byte[] there = bytesOrNull(op.target());
        if (there != null && Arrays.equals(there, content)) {
            return; // applied already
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
        return recording;
    }

    @Override
    public OutputStream createOutputStream(URI uri, Map<?, ?> options) {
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
        URI staged = stagedFile(saveId, ops.size());
        try (OutputStream out = next(staged).createOutputStream(staged, Map.of())) {
            out.write(content);
        }
        ops.add(new Op(uri, content, conditional, expected, staged));
        overlay.put(uri, content);
    }

    @Override
    public void delete(URI uri, Map<?, ?> options) {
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
        return next(uri).exists(uri, options);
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
        return next(uri).createInputStream(uri, options);
    }

    @Override
    public Map<String, ?> contentDescription(URI uri, Map<?, ?> options) throws IOException {
        return next(uri).contentDescription(uri, options);
    }

    @Override
    public Map<String, ?> getAttributes(URI uri, Map<?, ?> options) {
        return next(uri).getAttributes(uri, options);
    }

    @Override
    public void setAttributes(URI uri, Map<String, ?> attributes, Map<?, ?> options) throws IOException {
        next(uri).setAttributes(uri, attributes, options);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------

    private void writeJournal() throws IOException {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < ops.size(); i++) {
            text.append(ops.get(i).line(i)).append('\n');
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

    private URI stagedFile(String id, int index) {
        return directory.appendSegment(id + "." + index + STAGED);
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

    private List<String> read(URI uri) {
        byte[] content = bytesOrNull(uri);
        return content == null ? null : new String(content, StandardCharsets.UTF_8).lines().toList();
    }

    private byte[] bytes(URI uri) throws IOException {
        byte[] content = bytesOrNull(uri);
        if (content == null) {
            throw new FileNotFoundException("staged file missing: " + uri);
        }
        return content;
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

    private void deleteQuietly(URI uri) {
        try {
            URIHandler next = next(uri);
            if (next.exists(uri, Map.of())) {
                next.delete(uri, Map.of());
            }
        } catch (IOException | RuntimeException e) {
            // left for the next recovery
        }
    }

    private static void runAll(List<Runnable> actions) {
        List<Runnable> copy = new ArrayList<>(actions);
        actions.clear();
        copy.forEach(Runnable::run);
    }

    /** The handler that would handle {@code uri} without this journal, and without the pending-delete guard. */
    private URIHandler next(URI uri) {
        for (URIHandler handler : converter.getURIHandlers()) {
            if (handler != this && !(handler instanceof PendingDeleteGuard) && handler.canHandle(uri)) {
                return handler;
            }
        }
        throw new IllegalStateException("no URI handler for " + uri);
    }
}
