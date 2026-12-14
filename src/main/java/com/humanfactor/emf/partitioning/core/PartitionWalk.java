// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.NoSuchElementException;

import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.util.InternalEList;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;

/**
 * A walk over everything under an object, as {@link EObject#eAllContents()} walks it, that evicts behind itself
 * (docs/adr/0014-a-walk-that-evicts-behind-itself.md). Open one with {@link DefaultPartitionManager#walk}:
 * <pre>{@code
 * try (PartitionWalk walk = manager.walk(root)) {
 *     while (walk.hasNext()) {
 *         EObject object = walk.next();
 *         ...
 *     }
 * }
 * }</pre>
 *
 * <p><b>What it visits.</b> What {@code root.eAllContents()} visits, in the same order: depth first, every object
 * under {@code root}, resolving containment proxies, so each partition below it is loaded as the walk reaches it.
 * {@link #prune()} skips the contents of the object last returned.
 *
 * <p><b>What it keeps loaded.</b> The partitions the walk is inside: {@code root}'s, and each partition whose root
 * the walk has returned and not yet left, held ({@link DefaultEvictionManager#hold}) until the walk leaves it. Nothing
 * else. It resolves an object only when it returns it, never one ahead, so no partition is loaded before the walk
 * gets to it. When it leaves a partition's contents, or prunes them, it lets the partition go and asks for an
 * eviction pass: what it has finished with can be evicted at once. Under a resident budget B, a walk keeps at most
 * B partitions, and more only by the partitions it is inside, one per level of partition nesting.
 *
 * <p>{@code eAllContents()} gives the eviction manager none of this: it resolves one element ahead at every level
 * and says nothing of where it is, so the manager spares what a walk might still need, by heuristics (the
 * partition admitted before, and the last admitted at each nesting depth, with their ancestors). Those stay, for
 * walks that use EMF's iterators.
 *
 * <p><b>Objects it returns</b> are live while the walk is inside their partition, and while the caller holds them
 * ({@link DefaultPartitionManager#hold}). Once the walk has left a partition, it may be evicted, and an object kept
 * from it is a dead copy.
 *
 * <p><b>Closing</b> lets go of what the walk still holds. A walk that runs to its end closes itself; one abandoned
 * part way must be closed, best with try-with-resources, or what it holds stays resident.
 *
 * <p>One thread, as with any use of the manager (docs/adr/0013-one-thread-at-a-time.md). Under EMF Transaction, walk
 * inside a read or write transaction, as for {@code eAllContents()}.
 */
public final class PartitionWalk implements TreeIterator<EObject>, AutoCloseable {

    /**
     * One level of the walk: an object whose contents are being returned, feature by feature, in the order
     * {@code eContents()} has them. Not through {@code eContents()}, whose {@code get} resolves the next element
     * too: each containment list is read directly, and {@code get(i)} resolves element {@code i} only.
     */
    private static final class Level {
        final EObject owner;
        final List<EReference> features;
        /** The containment feature being read, and the next element's index in it. */
        int feature;
        int index;
        /** The hold on the partition this level's object is the root of, if the walk entered one here. */
        final DefaultEvictionManager.Hold hold;

        Level(EObject owner, DefaultEvictionManager.Hold hold) {
            this.owner = owner;
            this.features = owner.eClass().getEAllContainments();
            this.hold = hold;
        }

        /** Whether an element is left, found without resolving anything. */
        boolean hasNext() {
            for (; feature < features.size(); feature++, index = 0) {
                EReference reference = features.get(feature);
                if (!owner.eIsSet(reference)) {
                    continue;
                }
                if (reference.isMany() ? index < ((List<?>) owner.eGet(reference, false)).size()
                        : index == 0 && owner.eGet(reference, false) != null) {
                    return true;
                }
            }
            return false;
        }

        /**
         * The next element, resolved, and only it. Resolving one that is a proxy loads its partition, and is
         * unrecorded ({@link DefaultPartitionManager#unrecorded}): the list's notification that it resolved, which
         * names the partition's root, reaches every adapter, but no transaction keeps it until it closes.
         */
        EObject next(DefaultPartitionManager manager) {
            EReference reference = features.get(feature);
            int at = index++;
            Object unresolved = reference.isMany() ? ((InternalEList<?>) owner.eGet(reference, false)).basicGet(at)
                    : owner.eGet(reference, false);
            if (!(unresolved instanceof EObject element) || !element.eIsProxy()) {
                return (EObject) unresolved;
            }
            EObject[] resolved = new EObject[1];
            manager.unrecorded(() -> resolved[0] = reference.isMany()
                    ? (EObject) ((List<?>) owner.eGet(reference)).get(at) : (EObject) owner.eGet(reference));
            return resolved[0];
        }
    }

    private final DefaultPartitionManager manager;
    private final Deque<Level> levels = new ArrayDeque<>();

    /** The object last returned, whose contents the walk goes into next, unless pruned. */
    private EObject last;
    /** The hold taken when {@link #last} was returned, if it is the root of a partition the walk entered. */
    private DefaultEvictionManager.Hold lastHold;
    private boolean closed;

    PartitionWalk(DefaultPartitionManager manager, EObject root) {
        this.manager = manager;
        levels.push(new Level(root, manager.hold(root))); // the walk is inside root's partition throughout
    }

    @Override
    public boolean hasNext() {
        if (closed) {
            return false;
        }
        descend();
        while (!levels.isEmpty() && !levels.peek().hasNext()) {
            Level done = levels.pop();
            if (done.hold != null) {
                leave(done.hold);
            }
        }
        if (levels.isEmpty()) {
            close();
            return false;
        }
        return true;
    }

    @Override
    public EObject next() {
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        Level level = levels.peek();
        EObject object;
        try (DefaultEvictionManager.Hold own = manager.walkLoad()) {
            object = level.next(manager); // resolves it now, and loads its partition if it must
        }
        last = object;
        // Entering a partition: hold it now, before the caller can load anything that might evict it.
        boolean entered = object.eResource() != null && object.eResource() != level.owner.eResource();
        lastHold = entered ? manager.hold(object) : null;
        return object;
    }

    /** Skip the contents of the object last returned: the walk does not go into it. */
    @Override
    public void prune() {
        if (last == null) {
            throw new IllegalStateException("nothing returned yet, or already pruned");
        }
        last = null;
        if (lastHold != null) {
            DefaultEvictionManager.Hold hold = lastHold;
            lastHold = null;
            leave(hold);
        }
    }

    @Override
    public void remove() {
        throw new UnsupportedOperationException("a walk reads; remove objects through the model");
    }

    /** Let go of what the walk still holds, and ask for a pass. Closing twice does nothing. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        last = null;
        if (lastHold != null) {
            lastHold.close();
            lastHold = null;
        }
        while (!levels.isEmpty()) {
            Level level = levels.pop();
            if (level.hold != null) {
                level.hold.close();
            }
        }
        manager.evictBehind();
    }

    /** Go into the object last returned, unless it was pruned. */
    private void descend() {
        if (last != null) {
            levels.push(new Level(last, lastHold));
            last = null;
            lastHold = null;
        }
    }

    /** The walk leaves a partition: it lets it go, and asks for a pass, which may evict it at once. */
    private void leave(DefaultEvictionManager.Hold hold) {
        hold.close();
        manager.evictBehind();
    }

}
