// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * What keeps a {@link DefaultEvictionManager}'s partitions from eviction, and its open scopes: the pins, the counted
 * holds, the partitions a structural move holds, and how many operations and suspensions are open. The manager reads
 * and writes them only through this interface, always under its own lock. Its least-recently-used order is not here:
 * it changes on every access, and stays in the manager.
 *
 * <p>The manager keeps them in memory ({@link #inMemory()}) unless the partition manager it is installed in gives it
 * marks of its own ({@link DefaultEvictionManager#setMarks}): under ADR 0015's EMF bookkeeping, the partition
 * records and the bookkeeping model hold them. Internal to Tessera: an application has no reason to implement it.
 *
 * @since 2.1
 */
public interface EvictionMarks {

    /** Keep {@code partition} resident until {@link #unpin}; pinning twice is pinning once. */
    void pin(Partition partition);

    void unpin(Partition partition);

    boolean isPinned(Partition partition);

    /** Add one hold on {@code partition}. */
    void hold(Partition partition);

    /** Take one hold off {@code partition}; nothing if it has none. */
    void release(Partition partition);

    /** Whether {@code partition} has a hold. */
    boolean isHeld(Partition partition);

    /** Hold {@code partition} for the structural move under way. */
    void holdForOperation(Partition partition);

    /** Release every partition held for a structural move. */
    void releaseForOperation();

    boolean isHeldForOperation(Partition partition);

    /** Whether a structural move holds any partition. */
    boolean anyHeldForOperation();

    /** Drop every mark on {@code partition}: its pin, its holds, and its hold for a structural move. */
    void forget(Partition partition);

    /** How many operations are open. */
    int operations();

    void setOperations(int operations);

    /** How many suspensions are open. */
    int suspensions();

    void setSuspensions(int suspensions);

    /** The pinned partitions, in the order pinned: a copy. */
    List<Partition> pinned();

    /** Each held partition with its number of holds: a copy. */
    Map<Partition, Integer> holds();

    /** The partitions held for a structural move: a copy. */
    List<Partition> heldForOperation();

    /** Copy every mark of {@code from} into these marks, which have none yet. */
    default void copyFrom(EvictionMarks from) {
        from.pinned().forEach(this::pin);
        from.holds().forEach((partition, count) -> {
            for (int i = 0; i < count; i++) {
                hold(partition);
            }
        });
        from.heldForOperation().forEach(this::holdForOperation);
        setOperations(from.operations());
        setSuspensions(from.suspensions());
    }

    /** Marks kept in memory, as a {@link DefaultEvictionManager} keeps them by default. Not thread-safe. */
    static EvictionMarks inMemory() {
        return new InMemory();
    }

    /** {@link #inMemory()}: Java collections. */
    final class InMemory implements EvictionMarks {
        private final Set<Partition> pinned = new LinkedHashSet<>();
        private final Map<Partition, Integer> holds = new HashMap<>();
        private final Set<Partition> heldForOperation = new LinkedHashSet<>();
        private int operations;
        private int suspensions;

        private InMemory() {
        }

        @Override
        public void pin(Partition partition) {
            pinned.add(partition);
        }

        @Override
        public void unpin(Partition partition) {
            pinned.remove(partition);
        }

        @Override
        public boolean isPinned(Partition partition) {
            return pinned.contains(partition);
        }

        @Override
        public void hold(Partition partition) {
            holds.merge(partition, 1, Integer::sum);
        }

        @Override
        public void release(Partition partition) {
            holds.computeIfPresent(partition, (p, count) -> count == 1 ? null : count - 1);
        }

        @Override
        public boolean isHeld(Partition partition) {
            return holds.containsKey(partition);
        }

        @Override
        public void holdForOperation(Partition partition) {
            heldForOperation.add(partition);
        }

        @Override
        public void releaseForOperation() {
            heldForOperation.clear();
        }

        @Override
        public boolean isHeldForOperation(Partition partition) {
            return heldForOperation.contains(partition);
        }

        @Override
        public boolean anyHeldForOperation() {
            return !heldForOperation.isEmpty();
        }

        @Override
        public void forget(Partition partition) {
            pinned.remove(partition);
            heldForOperation.remove(partition);
            holds.remove(partition);
        }

        @Override
        public int operations() {
            return operations;
        }

        @Override
        public void setOperations(int operations) {
            this.operations = operations;
        }

        @Override
        public int suspensions() {
            return suspensions;
        }

        @Override
        public void setSuspensions(int suspensions) {
            this.suspensions = suspensions;
        }

        @Override
        public List<Partition> pinned() {
            return List.copyOf(pinned);
        }

        @Override
        public Map<Partition, Integer> holds() {
            return Map.copyOf(holds);
        }

        @Override
        public List<Partition> heldForOperation() {
            return List.copyOf(heldForOperation);
        }
    }
}
