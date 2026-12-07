// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.Locale;

/**
 * How a store holds its sidecar shards (ADR 0017, step 2): the stored sidecar model ({@code tessera-sidecar.ecore})
 * as EMF's XMI, from 2.0 on; or {@code .properties}, as every Tessera before 2.0 wrote them. The format is the
 * store's, named by its marker ({@link SidecarStore}); the shards' records and their merge are the same in both
 * ({@link SidecarResource}).
 *
 * <p>A store that has no marker yet is written in XMI, and its {@code .properties} shards migrate as they are saved.
 * The internal switch {@code -Dtessera.sidecars=properties} writes such a store as before instead, for the tests and
 * measurements that compare the two. A Tessera before 2.0 reads only {@code .properties} shards: the migration is
 * one way.
 */
enum SidecarFormat {

    /** One {@code key=value} line a partition: the format before ADR 0017, read by every Tessera. */
    PROPERTIES("properties"),
    /** The stored sidecar model as EMF's XMI: readable, and comparable in EMF's tools. The default. */
    XMI("sxmi");

    /** The internal system property that chooses the format of a store without a marker. */
    static final String SWITCH = "tessera.sidecars";

    private final String extension;

    SidecarFormat(String extension) {
        this.extension = extension;
    }

    /**
     * The file extension of a shard in this format, without the dot. Not {@code .xmi}: tools, Tessera's benchmarks, and
     * a store laid out as Tessera 1.1.1 and earlier laid it out, with partitions as {@code <id>.xmi} beside the
     * sidecars, take an {@code .xmi} file for a partition.
     */
    String extension() {
        return extension;
    }

    /** The name the marker and the switch use: {@code properties} or {@code xmi}. */
    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The format {@link #SWITCH} names; {@code xmi} if it names none. */
    static SidecarFormat fromSwitch() {
        return parse(System.getProperty(SWITCH, "xmi"), SWITCH);
    }

    /**
     * The format {@code id} names.
     *
     * @throws IllegalStateException for one that names no format; {@code where} says where it was read
     */
    static SidecarFormat parse(String id, String where) {
        for (SidecarFormat format : values()) {
            if (format.id().equals(id)) {
                return format;
            }
        }
        throw new IllegalStateException(where + " is '" + id + "': expected properties or xmi");
    }
}
