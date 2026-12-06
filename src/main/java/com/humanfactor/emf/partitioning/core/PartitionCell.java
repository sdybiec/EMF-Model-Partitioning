// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import org.eclipse.emf.ecore.EObject;

/**
 * What a {@link DefaultPartition} holds that changes over its life (ADR 0015): its lifecycle state, the root object
 * last seen, the store's token and the version stamp. The partition is a facade over its cell. Its identity (its ID,
 * model ID and resource) never changes, and stays on the partition.
 *
 * <p>A partition starts with a {@link Fields} object of its own. Under {@link EmfBookkeeping}, the default,
 * registering the partition moves its values into its record in the bookkeeping model, and the record becomes its
 * cell: the values are then held there alone. Under {@link MapBookkeeping} it keeps its fields.
 *
 * <p>Each accessor is safe from any thread: the state is read on unload, which may run without the manager's lock.
 */
interface PartitionCell {

    /** The lifecycle state, or {@code null} if none was set (the partition then derives one from its resource). */
    PartitionState state();

    void setState(PartitionState state);

    EObject root();

    void setRoot(EObject root);

    String storeToken();

    void setStoreToken(String token);

    long version();

    void setVersion(long version);

    /** Copy every value of {@code from} into this cell. */
    default void copyFrom(PartitionCell from) {
        setState(from.state());
        setRoot(from.root());
        setStoreToken(from.storeToken());
        setVersion(from.version());
    }

    /** The cell a partition starts with, and keeps under {@link MapBookkeeping}: plain fields. */
    final class Fields implements PartitionCell {
        private volatile PartitionState state;
        private volatile EObject root;
        private volatile String storeToken;
        private volatile long version;

        @Override
        public PartitionState state() {
            return state;
        }

        @Override
        public void setState(PartitionState state) {
            this.state = state;
        }

        @Override
        public EObject root() {
            return root;
        }

        @Override
        public void setRoot(EObject root) {
            this.root = root;
        }

        @Override
        public String storeToken() {
            return storeToken;
        }

        @Override
        public void setStoreToken(String token) {
            this.storeToken = token;
        }

        @Override
        public long version() {
            return version;
        }

        @Override
        public void setVersion(long version) {
            this.version = version;
        }
    }
}
