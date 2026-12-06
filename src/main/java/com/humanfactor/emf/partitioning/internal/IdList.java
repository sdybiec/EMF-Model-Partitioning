// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.internal;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A list of IDs as one value: the {@code IdList} data type of Tessera's stored sidecar model (ADR 0017), for a
 * partition's targets (the reverse-reference index) or its objects (the location index). Held as the one string it is
 * stored as, IDs separated by commas, so a record costs a string and this wrapper rather than a list of strings: a
 * sidecar holds one a partition, and a partition can name thousands. Split only when asked.
 *
 * <p>An ID in it is not empty and has no comma. The empty list is the empty string.
 *
 * <p>EMF converts it to and from a string through {@link #valueOf} and {@link #toString}, which its factory finds by
 * reflection.
 */
public final class IdList {

    /** The list with no IDs. */
    public static final IdList EMPTY = new IdList("");

    private final String csv;

    private IdList(String csv) {
        this.csv = csv;
    }

    /**
     * The IDs of {@code ids}, in their iteration order.
     *
     * @throws IllegalArgumentException for an empty ID, or one with a comma, which the stored form cannot hold
     */
    public static IdList of(Collection<String> ids) {
        if (ids.isEmpty()) {
            return EMPTY;
        }
        for (String id : ids) {
            if (!wellFormed(id)) {
                throw new IllegalArgumentException("not an ID an ID list can hold: '" + id + "'");
            }
        }
        return new IdList(String.join(",", ids));
    }

    /**
     * The list a stored value names: IDs separated by commas. Read as it is stored, and checked by the sidecar's
     * validator ({@link #wellFormed()}), not here, so a malformed shard is reported rather than thrown at.
     */
    public static IdList valueOf(String csv) {
        return csv == null || csv.isEmpty() ? EMPTY : new IdList(csv);
    }

    /** Whether {@code id} can be held: not {@code null}, not empty, and no comma. */
    public static boolean wellFormed(String id) {
        return id != null && !id.isEmpty() && id.indexOf(',') < 0;
    }

    /** Whether every ID is well formed: no empty one, as two commas in a row, or a leading or trailing one, make. */
    public boolean wellFormed() {
        return csv.isEmpty() || Arrays.stream(csv.split(",", -1)).allMatch(id -> !id.isEmpty());
    }

    public boolean isEmpty() {
        return csv.isEmpty();
    }

    /** The IDs, in order. */
    public List<String> ids() {
        return csv.isEmpty() ? List.of() : Arrays.asList(csv.split(","));
    }

    /** The IDs, in order, as a set of their own. */
    public Set<String> toSet() {
        return new LinkedHashSet<>(ids());
    }

    /** The stored form: the IDs, separated by commas. */
    @Override
    public String toString() {
        return csv;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof IdList list && list.csv.equals(csv);
    }

    @Override
    public int hashCode() {
        return csv.hashCode();
    }
}
