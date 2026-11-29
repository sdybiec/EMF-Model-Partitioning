// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/**
 * Validates the SigV4 signer against AWS's published "get-vanilla" test-suite vector, so we
 * know the dependency-free signer is correct without an AWS SDK or a live endpoint.
 */
class AwsV4SignerTest {

    @Test
    void reproducesTheAwsGetVanillaTestVector() {
        AwsV4Signer signer = new AwsV4Signer(
                "AKIDEXAMPLE", "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY", "us-east-1", "service");

        TreeMap<String, String> headers = new TreeMap<>();
        headers.put("host", "example.amazonaws.com");
        headers.put("x-amz-date", "20150830T123600Z");

        String payloadHash = AwsV4Signer.sha256Hex(new byte[0]);
        String auth = signer.authorization("GET", "/", "", headers, payloadHash);

        assertTrue(auth.contains("Signature=5fa00fa31553b73ebf1942676e86291e8372ff2a2260956d9b8aae1d763fbf31"),
                "SigV4 signature matches the AWS get-vanilla vector; got: " + auth);
        assertTrue(auth.contains("Credential=AKIDEXAMPLE/20150830/us-east-1/service/aws4_request"));
        assertTrue(auth.contains("SignedHeaders=host;x-amz-date"));
    }

    @Test
    void uriEncodePreservesSlashesAndEscapesReserved() {
        assertEquals("partitions/a%20b.xmi", AwsV4Signer.uriEncode("partitions/a b.xmi", false));
        assertEquals("partitions%2Fx", AwsV4Signer.uriEncode("partitions/x", true));
    }

    @Test
    void sha256HexIsLowerCase() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                AwsV4Signer.sha256Hex("".getBytes(StandardCharsets.UTF_8)));
    }
}
