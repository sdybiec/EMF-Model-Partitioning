// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ManifestCommitTest {

    @TempDir
    Path tmp;

    @Test
    void multiPartitionCommitIsAllOrNothing() {
        LocalManifestCommit mc = new LocalManifestCommit(tmp);

        mc.stage(uri("a.xmi"), bytes("AAA"));
        mc.stage(uri("b.xmi"), bytes("BBB"));

        assertTrue(mc.enumeratePartitions().isEmpty(),
                "nothing is visible before the manifest is flipped (§13.5)");

        mc.commit();

        assertEquals(Set.of("a.xmi", "b.xmi"), mc.enumeratePartitions(),
                "both partitions published atomically");
        assertArrayEquals(bytes("AAA"), mc.read("a.xmi"));
        assertArrayEquals(bytes("BBB"), mc.read("b.xmi"));
    }

    @Test
    void abortDiscardsStagedWithoutPublishing() {
        LocalManifestCommit mc = new LocalManifestCommit(tmp);
        mc.stage(uri("a.xmi"), bytes("AAA"));
        mc.commit();

        mc.stage(uri("c.xmi"), bytes("CCC"));
        mc.abort();

        assertFalse(mc.enumeratePartitions().contains("c.xmi"), "aborted stage not published");
        assertEquals(Set.of("a.xmi"), mc.enumeratePartitions(), "earlier commit intact");
    }

    @Test
    void commitUpdatesExistingPartitionInPlace() {
        LocalManifestCommit mc = new LocalManifestCommit(tmp);
        mc.stage(uri("a.xmi"), bytes("v1"));
        mc.commit();

        mc.stage(uri("a.xmi"), bytes("v2"));
        mc.commit();

        assertEquals(Set.of("a.xmi"), mc.enumeratePartitions());
        assertArrayEquals(bytes("v2"), mc.read("a.xmi"), "new version published atomically");
    }

    private URI uri(String name) {
        return URI.createFileURI(tmp.resolve(name).toString());
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
