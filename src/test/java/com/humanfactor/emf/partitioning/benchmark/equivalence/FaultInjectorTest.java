// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.store.InMemoryS3Api;
import com.humanfactor.emf.partitioning.store.S3Api;

/** The equivalence property's storage failures ({@link FaultInjector}) fail what they say, once. */
class FaultInjectorTest {

    @TempDir
    Path tmp;

    @Test
    void theArmedFileWriteIsTornAndTheOthersAreWhole() throws IOException {
        FaultInjector faults = new FaultInjector();
        FileURIHandlerImpl files = faults.fileHandler();
        faults.arm(2);

        write(files, "first.txt", "0123456789");
        IOException torn = assertThrows(IOException.class, () -> write(files, "second.txt", "0123456789"));
        write(files, "third.txt", "0123456789");

        assertTrue(FaultInjector.causedBy(new IllegalStateException(new UncheckedIOException(torn))),
                "found through any wrapping");
        assertEquals("0123456789", Files.readString(tmp.resolve("first.txt")));
        assertEquals("01234", Files.readString(tmp.resolve("second.txt")), "half of it reached the file");
        assertEquals("0123456789", Files.readString(tmp.resolve("third.txt")), "it fired once, then disarmed");
    }

    @Test
    void anArmedFileDeleteDeletesNothing() throws IOException {
        FaultInjector faults = new FaultInjector();
        FileURIHandlerImpl files = faults.fileHandler();
        write(files, "kept.txt", "x");
        faults.arm(1);

        assertThrows(FaultInjector.InjectedFault.class, () -> files.delete(uri("kept.txt"), Map.of()));
        assertTrue(Files.exists(tmp.resolve("kept.txt")));
    }

    @Test
    void anArmedPutWritesNothingAndADisarmedInjectorFailsNothing() {
        FaultInjector faults = new FaultInjector();
        InMemoryS3Api bucket = new InMemoryS3Api("tessera");
        S3Api s3 = faults.s3(bucket);
        faults.arm(1);

        UncheckedIOException failed = assertThrows(UncheckedIOException.class,
                () -> s3.put("a", new byte[] {1}, S3Api.Precondition.none()));
        assertTrue(FaultInjector.causedBy(failed));
        assertEquals(Optional.empty(), bucket.head("a"), "an S3 write is atomic: nothing was written");

        faults.arm(1);
        faults.disarm();
        s3.put("a", new byte[] {1}, S3Api.Precondition.none());
        assertArrayEquals(new byte[] {1}, bucket.get("a"));
        assertFalse(FaultInjector.causedBy(new IOException("a real one")));
    }

    private void write(FileURIHandlerImpl files, String name, String text) throws IOException {
        try (OutputStream out = files.createOutputStream(uri(name), Map.of())) {
            out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private URI uri(String name) {
        return URI.createFileURI(tmp.resolve(name).toString());
    }
}
