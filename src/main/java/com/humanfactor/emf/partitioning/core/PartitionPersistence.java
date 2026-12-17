// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;
import com.humanfactor.emf.partitioning.store.PartitionStoreUriHandler;

/**
 * How {@link DefaultPartitionManager} writes partitions and deletes them (spec §6.3, §7.3, §13.5): the save, a store's
 * conditional writes, and deletion with the index and catalog entries. Split out of the manager
 * (docs/research/design-review.md, item 6); it works on the manager's registry, sidecars and store.
 */
final class PartitionPersistence {

    private final DefaultPartitionManager m;
    /** Keeps this session from loading a stored copy queued for delete ({@link QueuedDelete}): made with the first. */
    private PendingDeleteGuard guard;

    PartitionPersistence(DefaultPartitionManager manager) {
        this.m = manager;
    }

    /** Persist only dirty partitions and bump their version stamps (§6.3, §10.2), then delete what was deleted. */
    void saveAll() {
        m.journal.recoverOnce();
        m.journal.begin(); // every write and delete from here is journaled: the save is crash-consistent
        boolean committed = false;
        try {
            checkPendingUnchanged(); // before anything is written or deleted
            // A partition made again since its delete (a split of the same object) is written next, and a store
            // writes a new partition only where it has no copy (§13.5): the stale copy must go first.
            deletePending(pending -> m.bookkeeping.containsId(pending.id));
            // Snapshot the entries: persisting a partition can lazily load another (registering it),
            // which would structurally modify the registry mid-iteration.
            for (DefaultPartition partition : m.bookkeeping.snapshot()) {
                Resource resource = partition.resource();
                if (!resource.isLoaded()) {
                    continue; // evicted: unloading a tracking resource marks it modified; never
                              // persist an unloaded partition or we would overwrite it with an empty file
                }
                if (!resource.isModified()) {
                    continue; // not dirty — nothing to persist (§6.3)
                }
                // Read the sidecar entries this partition's save updates before writing it: a read that fails then
                // stops the save with the partition still dirty, so the next save writes it and its entries. The
                // sidecars keep the shards they read, so the updates below read nothing.
                Set<String> targetsBefore = m.referenceIndex.targetsOf(partition.id());
                String modelBefore = m.catalog.modelIdOf(partition.id());
                Set<String> objectsBefore = new java.util.HashSet<>(m.locationIndex.objectsOf(partition.id()));
                try {
                    if (m.store != null) {
                        saveToStore(resource, partition); // conditional write: store ETag CAS (§13.5)
                    } else {
                        resource.save(Collections.emptyMap()); // tracking resets isModified to false
                        partition.setVersion(m.concurrency.verifyAndBump(partition, partition.version()));
                    }
                    m.journal.onFailed(() -> resource.setModified(true)); // not stored after all: still changed
                } catch (IOException | RuntimeException failed) {
                    // EMF marks a resource saved once it has serialized it, before its output stream is closed or
                    // its bytes reach the store: a write that fails after that would leave it looking saved, so the
                    // next save would skip it and eviction could unload it, losing its changes. Keep it dirty.
                    resource.setModified(true);
                    throw failed;
                }
                // Stored once the save commits, if it was new; and what it took in by a merge is stored with it: from
                // then on a refresh or a release reads it there, and must not bring the merged partition back beside
                // it, though the save's writes in place may yet fail.
                m.journal.onCommitted(() -> {
                    partition.moveTo(PartitionState.LOADED);
                    for (QueuedDelete pending : m.bookkeeping.queuedDeletes()) {
                        if (partition.id().equals(pending.mergedInto)) {
                            m.bookkeeping.commitDelete(pending.uri);
                        }
                    }
                });
                m.referenceIndex.setPartitionTargets(partition.id(), m.crossReferences.interPartitionTargets(resource));
                m.catalog.put(partition.id(), partition.modelId()); // so it can be re-attached on load
                m.locationIndex.setPartitionObjects(partition.id(), LocationIndex.objectIdsOf(resource)); // as written
                m.journal.onFailed(() -> { // not written after all: the entries describe the stored copy again
                    m.referenceIndex.setPartitionTargets(partition.id(), targetsBefore);
                    if (modelBefore == null) {
                        m.catalog.remove(partition.id());
                    } else {
                        m.catalog.put(partition.id(), modelBefore);
                    }
                    m.locationIndex.setPartitionObjects(partition.id(), objectsBefore);
                });
                m.statSaves.increment();
            }
            m.referenceIndex.save();
            m.catalog.save();
            m.locationIndex.save();
            m.journal.onCommitted(() -> {
                for (QueuedDelete pending : m.bookkeeping.queuedDeletes()) {
                    m.bookkeeping.commitDelete(pending.uri); // nothing stored names them now
                }
            });
            // Last: nothing stored names these copies any more.
            deletePending(pending -> true);
            committed = true;
            m.journal.commitAndApply(); // a failure to commit undoes what the save marked written; to apply, is retried
        } catch (IOException e) {
            throw new UncheckedIOException("failed to persist partitions", e);
        } finally {
            if (!committed) {
                m.journal.abort(); // nothing stored changed: undo what the save marked written
            }
        }
    }

    /**
     * Persist one partition through the store with a compare-and-set on its ETag (spec §13.5,
     * §13.2), giving <b>cross-host</b> optimistic concurrency: the write succeeds only if the
     * object is unchanged since this manager loaded it. A concurrent write from another process
     * fails the CAS with a {@link ConflictException},
     * and the resource stays dirty so the caller can reload and retry.
     */
    private void saveToStore(Resource resource, DefaultPartition partition) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        resource.save(bytes, Collections.emptyMap()); // XMI serialize + reset isModified
        URI uri = resource.getURI();
        String token = partition.storeToken();
        // Through the resource set's handlers, where the save's journal takes it: on condition of the token, as the
        // store's own conditional write (PartitionStoreUriHandler), checked as the journal records it.
        try (var out = m.resourceSet.getURIConverter().createOutputStream(uri,
                java.util.Map.of(PartitionStoreUriHandler.OPTION_EXPECTED_TOKEN,
                        token == null ? PartitionStoreUriHandler.ABSENT : token))) {
            out.write(bytes.toByteArray()); // a conflict, or any failure, leaves it dirty: see saveAll
        }
        m.journal.onApplied(() -> partition.setStoreToken(m.store.versionToken(uri))); // the next expected token
        partition.setVersion(partition.version() + 1);      // observability; the store token is authoritative
    }

    /**
     * Delete {@code partition} from the model: its registry, index and catalog entries now, and its stored copy at the
     * next save, after the writes (a {@link QueuedDelete}). Until then this session sees no stored copy.
     * {@code mergedInto} is the partition that took in its content, for a merge, or {@code null}.
     */
    void deletePartition(DefaultPartition partition, String mergedInto) {
        String token = partition.storeToken();
        boolean stored = partition.isStored();
        Set<String> targets = m.referenceIndex.targetsOf(partition.id());
        Set<String> objects = m.locationIndex.objectsOf(partition.id());
        Resource resource = forget(partition);
        URI uri = normalized(resource.getURI());
        // A partition deleted, made again (a split of the same object) and deleted again before the save: the stored
        // copy is still the one the first delete saw, so its token and what it took out of the sidecars stand.
        if (stored || m.bookkeeping.isQueuedForDelete(uri)) {
            m.bookkeeping.queueDeleteIfAbsent(new QueuedDelete(uri, partition.id(), partition.modelId(), token, true,
                    mergedInto, targets, objects, false));
            guard().ensureFirst();
        } else if (m.resourceSet.getURIConverter().exists(uri, null)) {
            // Never saved whole, but a save that failed writing it left something there: a torn file, which the stored
            // model does not name. The next save deletes it; nothing undoes the delete, as nothing could load it.
            m.bookkeeping.queueDelete(new QueuedDelete(uri, partition.id(), partition.modelId(), null, false,
                    mergedInto, Set.of(), Set.of(), false));
            guard().ensureFirst();
        }
        // Otherwise it was never written: nothing to delete, or to bring back (finding 46).
        dropResource(resource);
    }

    /**
     * Delete {@code partition} and its stored copy now: {@link DefaultPartitionManager#deleteModel}, which takes the
     * whole model out of the store. A delete that fails is left for the next save, and reported.
     */
    void deletePartitionNow(DefaultPartition partition) {
        Resource resource = forget(partition);
        try {
            resource.delete(Collections.emptyMap());
        } catch (IOException | RuntimeException e) { // a store's URI handler reports an I/O failure unchecked
            // the model is deleted, and its sidecars saved, anyway
            m.bookkeeping.queueDelete(new QueuedDelete(normalized(resource.getURI()), partition.id(),
                    partition.modelId(), null, false, null, Set.of(), Set.of(), true));
            guard().ensureFirst();
            dropResource(resource);
            throw new UncheckedIOException("failed to delete partition " + partition.id()
                    + "'s stored copy; the next save deletes it", e instanceof IOException io ? io : new IOException(e));
        }
    }

    /**
     * {@link DefaultPartitionManager#refresh} reloaded the partition {@code into} and found {@code partition}'s root
     * in it: a split made since the stored copy was written, which the refresh drops with the partition's other
     * unsaved changes. The partition leaves the model, its objects proxies, for the caller to point at
     * {@code into}. A stored copy of it is one the stored model no longer names, {@code into}'s copy holding its
     * content: another session merged it, and deleted the copy or is about to. The next save deletes it if it is
     * there, without the check a delete of this session's own making gets.
     */
    void undoSplit(DefaultPartition partition, String into) {
        boolean stored = partition.isStored();
        Resource resource = partition.resource();
        partition.moveTo(PartitionState.DELETED); // first: the unload that follows is not an eviction
        if (resource.isLoaded()) {
            resource.unload(); // not detached, as forget would: what refers to its objects must resolve them again
        }
        unregister(partition);
        if (stored) {
            m.bookkeeping.queueDeleteIfAbsent(new QueuedDelete(normalized(resource.getURI()), partition.id(),
                    partition.modelId(), null, false, into, Set.of(), Set.of(), true));
            guard().ensureFirst();
        }
        dropResource(resource);
    }

    /**
     * The partition that holds what {@code id}'s held, if {@code id} is a partition this session merged and has
     * not made again: the one it was merged into, or, if that one was merged too, the last of the chain.
     * {@code null} otherwise.
     */
    String takerOf(String id) {
        String taker = null;
        String at = id;
        for (int hops = 0; hops <= m.bookkeeping.queuedDeleteCount() && !m.bookkeeping.containsId(at); hops++) {
            QueuedDelete pending = m.bookkeeping.queuedDelete(normalized(m.resolver.partitionResourceUri(at)));
            if (pending == null || pending.mergedInto == null) {
                break;
            }
            taker = pending.mergedInto;
            at = taker;
        }
        return taker;
    }

    /** The model lets go of {@code partition}: its state, content, registry, index and catalog entries. */
    private Resource forget(DefaultPartition partition) {
        partition.moveTo(PartitionState.DELETED); // first: the unload that follows is not an eviction
        // Detach a removed partition's content rather than let the unload proxy it: unloading would turn the
        // objects into proxies in place, and an undo of the removal (EMF Transaction) puts these very objects
        // back. Detached, they stay whole, and the save after the undo makes them a partition again.
        Resource resource = partition.resource();
        if (resource.isLoaded() && !resource.getContents().isEmpty()) {
            resource.getContents().clear();
        }
        unregister(partition);
        return resource;
    }

    /** Take a deleted partition out of the registry, the index, the catalog and the counts. */
    private void unregister(DefaultPartition partition) {
        m.bookkeeping.remove(partition);
        m.referenceIndex.removePartition(partition.id());
        m.catalog.remove(partition.id());
        m.locationIndex.removePartition(partition.id());
        m.statAccess.remove(partition.id());
        m.concurrency.forget(partition); // drop version stamp + lock (no leak)
        if (m.eviction != null) {
            m.eviction.forget(partition); // stop counting it against the budget
        }
        m.statDeleted.increment();
    }

    /** As {@code Resource.delete} leaves it, without deleting the stored copy. */
    private static void dropResource(Resource resource) {
        resource.unload();
        if (resource.getResourceSet() != null) {
            resource.getResourceSet().getResources().remove(resource);
        }
    }

    /**
     * With a store, a stored copy this session deleted must be the one it last saw (§13.5), as a write must: another
     * session that has written the partition since made a change this session's delete would lose. The save then
     * writes and deletes nothing, and the queue stays as it is. The application recovers by releasing the model and
     * attaching it again, then redoing its change on what the other session committed.
     */
    private void checkPendingUnchanged() {
        if (m.store == null) {
            return;
        }
        for (QueuedDelete pending : m.bookkeeping.queuedDeletes()) {
            String now = pending.checked ? m.store.versionToken(pending.uri) : null;
            if (pending.checked && !Objects.equals(now, pending.token) && !m.journal.wroteLate(pending.uri, now)) {
                throw new ConflictException("partition " + pending.id + ", which this session deleted, changed in the"
                        + " store since it read it: expected " + pending.token + " but was " + now
                        + "; release the model and attach it again");
            }
        }
    }

    /**
     * Delete the stored copies queued for delete that {@code which} selects, each one even past one that
     * fails, which stays for the next save. The first failure is rethrown.
     */
    private void deletePending(Predicate<QueuedDelete> which) throws IOException {
        IOException failed = null;
        for (QueuedDelete pending : m.bookkeeping.queuedDeletes()) {
            if (!which.test(pending)) {
                continue;
            }
            try {
                m.resourceSet.getURIConverter().delete(pending.uri, Collections.emptyMap()); // through the guard
                URI uri = pending.uri;
                m.journal.onApplied(() -> m.bookkeeping.dequeueDelete(uri)); // once it is gone from the store
            } catch (IOException | RuntimeException e) {
                IOException io = e instanceof IOException x ? x
                        : new IOException("failed to delete " + pending.uri, e);
                if (failed == null) {
                    failed = io;
                } else {
                    failed.addSuppressed(io);
                }
            }
        }
        if (failed != null) {
            throw failed;
        }
    }

    /**
     * {@link DefaultPartitionManager#deleteModel}: delete now the stored copies of the model's partitions that a merge
     * or a reconcile left for the save.
     */
    void deletePendingOf(String modelId) {
        try {
            deletePending(pending -> pending.modelId.equals(modelId));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to delete a deleted partition's stored copy of model " + modelId
                    + "; the next save deletes it", e);
        }
    }

    /**
     * {@link DefaultPartitionManager#releaseModel}: the model's unsaved changes are dropped, the deletes among them
     * (its merges) too. Their stored copies stay, and what they took out of the sidecars is put back, or the next save
     * would write the sidecars without the partitions the stored model still has. A delete a save has committed
     * stays queued: nothing stored names its copy. Returns the IDs of the deletes to undo, for a plan.
     */
    Set<String> undoableOf(String modelId) {
        Set<String> ids = new LinkedHashSet<>();
        for (QueuedDelete pending : m.bookkeeping.queuedDeletes()) {
            if (undoable(pending) && pending.modelId.equals(modelId)) {
                ids.add(pending.id);
            }
        }
        return ids;
    }

    /**
     * {@link DefaultPartitionManager#refresh}: {@code into}'s unsaved changes are dropped, the content merges moved into
     * it among them, and its stored copy names the merged partitions' files again. Returns the IDs of the merges to
     * undo, for a plan: those into {@code into}, and those into the partitions they bring back.
     */
    Set<String> undoableMergesInto(String into) {
        Set<String> parents = new HashSet<>(Set.of(into));
        Set<String> undone = new LinkedHashSet<>();
        for (boolean more = true; more; ) {
            more = false;
            for (QueuedDelete pending : m.bookkeeping.queuedDeletes()) {
                if (undoable(pending) && pending.mergedInto != null && parents.contains(pending.mergedInto)
                        && undone.add(pending.id)) {
                    parents.add(pending.id);
                    more = true;
                }
            }
        }
        return undone;
    }

    /**
     * Undo the queued deletes of the partitions {@code ids} names, as a plan's first step ({@link Repartitioner#apply}):
     * their stored copies stay, and their catalog and index entries come back. One whose partition was made again
     * since, or that a save has committed, is left.
     */
    void undoDeletes(Set<String> ids) {
        for (QueuedDelete pending : m.bookkeeping.queuedDeletes()) {
            if (!undoable(pending) || !ids.contains(pending.id)) {
                continue;
            }
            m.bookkeeping.dequeueDelete(pending.uri); // the guard no longer hides its stored copy
            m.catalog.put(pending.id, pending.modelId);
            m.referenceIndex.setPartitionTargets(pending.id, pending.targets);
            m.locationIndex.setPartitionObjects(pending.id, pending.objects);
        }
    }

    /** Whether a queued delete is an unsaved change that can be undone: uncommitted, of this session's making, and its partition not made again. */
    private boolean undoable(QueuedDelete pending) {
        return !pending.committed() && pending.checked && !m.bookkeeping.containsId(pending.id);
    }

    private URI normalized(URI uri) {
        return m.resourceSet.getURIConverter().normalize(uri);
    }

    private PendingDeleteGuard guard() {
        if (guard == null) {
            guard = new PendingDeleteGuard(m.resourceSet.getURIConverter(), m.bookkeeping.queuedDeleteUris());
        }
        return guard;
    }

    void deleteUnregisteredPartition(String id) {
        Resource resource = m.resourceSet.getResource(m.resolver.partitionResourceUri(id), false);
        if (resource == null) {
            resource = m.resourceSet.createResource(m.resolver.partitionResourceUri(id));
        }
        try {
            resource.delete(Collections.emptyMap());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to delete partition " + id, e);
        }
        m.referenceIndex.removePartition(id);
        m.catalog.remove(id);
        m.locationIndex.removePartition(id);
        m.statAccess.remove(id);
    }
}
