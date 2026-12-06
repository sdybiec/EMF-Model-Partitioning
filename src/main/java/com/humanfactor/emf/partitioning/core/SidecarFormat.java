// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.Locale;

/**
 * How a store holds its sidecar shards (ADR 0017, step 2): {@code .properties}, as every Tessera before ADR 0017
 * wrote them; or the stored sidecar model ({@code tessera-sidecar.ecore}) as EMF's XMI, or as EMF's binary format.
 * The format is the store's, named by its marker ({@link SidecarStore}); the shards' records and their merge are the
 * same in every format ({@link SidecarResource}).
 *
 * <p>Chosen by {@code -Dtessera.sidecars=properties|xmi|binary}, {@code properties} if not set, for a store that has
 * no marker yet. An internal switch, kept until step 2's measurements decide the default format and how a store
 * crosses the version boundary: an earlier Tessera reads only {@code .properties} shards.
 */
enum SidecarFormat {

    /** One {@code key=value} line a partition: the format before ADR 0017, read by every Tessera. */
    PROPERTIES("properties"),
    /** The stored sidecar model as EMF's XMI: readable, and comparable in EMF's tools. */
    XMI("sxmi"),
    /** The stored sidecar model as EMF's binary format: compact, and not readable. */
    BINARY("sbin");

    /** The system property that chooses the format of a store without a marker. */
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

    /** The name the marker and the switch use: {@code properties}, {@code xmi} or {@code binary}. */
    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The format {@link #SWITCH} names; {@code properties} if it names none. */
    static SidecarFormat fromSwitch() {
        return parse(System.getProperty(SWITCH, "properties"), SWITCH);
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
        throw new IllegalStateException(where + " is '" + id + "': expected properties, xmi or binary");
    }
}
