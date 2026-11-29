// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

import org.eclipse.emf.common.util.URI;

/**
 * Object-store {@link ManifestCommit} with an atomic manifest flip (spec §13.5). Object
 * stores lack cross-object transactions, so a multi-partition commit is made all-or-nothing
 * by staging content-addressed objects, then publishing them with a <b>single conditional
 * PUT of one manifest object</b> (an {@code If-Match} CAS) naming each partition's committed
 * content hash. The manifest doubles as the enumeration index (§13.5-4).
 *
 * <p>A reader sees either the old manifest or the new one, never a partial state; a losing
 * writer's CAS fails and its staged objects are dropped.
 */
public final class S3ManifestCommit implements ManifestCommit {

    private final S3Api s3;
    private final String manifestKey;
    private final String objectsPrefix;
    private final Map<String, byte[]> staged = new LinkedHashMap<>();

    /**
     * @param s3     the object store (a single bucket)
     * @param prefix key prefix under which the manifest and objects live (e.g. {@code models/lib})
     */
    public S3ManifestCommit(S3Api s3, String prefix) {
        this.s3 = Objects.requireNonNull(s3, "s3");
        String base = Objects.requireNonNull(prefix, "prefix").replaceAll("/+$", "");
        this.manifestKey = base + "/manifest.properties";
        this.objectsPrefix = base + "/objects/";
    }

    @Override
    public void stage(URI resource, byte[] content) {
        staged.put(resource.lastSegment(), content.clone());
    }

    @Override
    public void commit() {
        String manifestEtag = s3.head(manifestKey).orElse(null);
        Map<String, String> manifest = readManifest();
        for (Map.Entry<String, byte[]> entry : staged.entrySet()) {
            byte[] content = entry.getValue();
            String hash = LocalFileSystemStore.sha256Hex(content);
            String objectKey = objectsPrefix + hash;
            if (s3.head(objectKey).isEmpty()) {
                s3.put(objectKey, content, S3Api.Precondition.none()); // content-addressed → idempotent
            }
            manifest.put(entry.getKey(), hash);
        }
        // Single atomic publish: CAS the manifest object. A concurrent commit makes this fail.
        s3.put(manifestKey, serialize(manifest), S3Api.Precondition.ofExpectedToken(manifestEtag));
        staged.clear();
    }

    @Override
    public void abort() {
        staged.clear(); // nothing published yet; staged content-addressed objects (if any) are orphan-GC'd
    }

    /** The partition names currently published by the manifest (enumeration, §13.5-4). */
    public Set<String> enumeratePartitions() {
        return readManifest().keySet();
    }

    /** Read the currently published content of a partition by name. */
    public byte[] read(String partitionName) {
        String hash = readManifest().get(partitionName);
        if (hash == null) {
            throw new IllegalArgumentException("no committed partition named " + partitionName);
        }
        return s3.get(objectsPrefix + hash);
    }

    private Map<String, String> readManifest() {
        Map<String, String> map = new LinkedHashMap<>();
        if (s3.head(manifestKey).isEmpty()) {
            return map;
        }
        Properties props = new Properties();
        try (var in = new ByteArrayInputStream(s3.get(manifestKey))) {
            props.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read manifest", e);
        }
        props.forEach((k, v) -> map.put((String) k, (String) v));
        return map;
    }

    private static byte[] serialize(Map<String, String> manifest) {
        Properties props = new Properties();
        manifest.forEach(props::setProperty);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            props.store(out, "Tessera partition manifest");
        } catch (IOException e) {
            throw new UncheckedIOException("failed to serialize manifest", e);
        }
        return out.toByteArray();
    }
}
