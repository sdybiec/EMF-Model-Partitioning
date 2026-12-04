// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.Set;

import org.eclipse.emf.common.util.URI;

/**
 * A stored copy of a deleted partition, queued for the next save to delete ({@link PartitionPersistence}). A merge or a
 * reconcile deletes a partition from the model at once, and its stored copy at the next save, once the save has written
 * the partitions that took in its content and the sidecars: until then the stored model is the last saved one, whole,
 * for other sessions and for a reopen after a crash (docs/research/experiment-plan.md, finding 39). A delete that fails
 * stays for the next save.
 *
 * <p>It holds the store token this session last saw the copy at ({@code checked}): another session that has written
 * it since has changed the partition this session deleted. Until a save has written everything else
 * ({@code committed}), the delete is an unsaved change, which a refresh or a release can undo: it keeps what the delete
 * took out of the sidecars, the partition's catalog entry (its model) and its index entry (its targets), and for a
 * merge, the partition that took in its content.
 */
final class QueuedDelete {
    /** The stored copy's normalized URI, which the queue is keyed by. */
    final URI uri;
    final String id;
    final String modelId;
    final String token;
    final boolean checked;
    final String mergedInto;
    final Set<String> targets;
    /** Its location-index entry: the objects its stored copy holds. */
    final Set<String> objects;
    private final boolean committed;

    QueuedDelete(URI uri, String id, String modelId, String token, boolean checked, String mergedInto,
            Set<String> targets, Set<String> objects, boolean committed) {
        this.uri = uri;
        this.id = id;
        this.modelId = modelId;
        this.token = token;
        this.checked = checked;
        this.mergedInto = mergedInto;
        this.targets = targets;
        this.objects = objects;
        this.committed = committed;
    }

    /** Whether a save has written everything that named the stored copy, so that nothing stored names it now. */
    boolean committed() {
        return committed;
    }

    /** This delete, committed: what {@link Bookkeeping#commitDelete} keeps in its place. */
    QueuedDelete committedCopy() {
        return committed ? this
                : new QueuedDelete(uri, id, modelId, token, checked, mergedInto, targets, objects, true);
    }
}
