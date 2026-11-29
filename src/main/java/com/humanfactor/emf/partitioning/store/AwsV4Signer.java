// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * AWS Signature Version 4 signer (spec §13.6 security) — dependency-free so
 * {@link HttpS3Api} can talk to any S3-compatible endpoint over the JDK HTTP client
 * without pulling the AWS SDK. Produces the {@code Authorization} header for a request.
 */
final class AwsV4Signer {

    private static final String ALGORITHM = "AWS4-HMAC-SHA256";

    private final String accessKey;
    private final String secretKey;
    private final String region;
    private final String service;

    AwsV4Signer(String accessKey, String secretKey, String region, String service) {
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.region = region;
        this.service = service;
    }

    /**
     * Build the {@code Authorization} header value.
     *
     * @param headers the signed headers, keyed by <em>lower-case</em> name in sorted order
     *                (must include {@code host}, {@code x-amz-content-sha256}, {@code x-amz-date})
     */
    String authorization(String method, String canonicalUri, String canonicalQuery,
                         java.util.SortedMap<String, String> headers, String payloadHashHex) {
        String amzDate = headers.get("x-amz-date");
        String date = amzDate.substring(0, 8);
        String signedHeaders = String.join(";", headers.keySet());

        StringBuilder canonicalHeaders = new StringBuilder();
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            canonicalHeaders.append(entry.getKey()).append(':').append(entry.getValue().trim()).append('\n');
        }

        String canonicalRequest = method + "\n" + canonicalUri + "\n" + canonicalQuery + "\n"
                + canonicalHeaders + "\n" + signedHeaders + "\n" + payloadHashHex;

        String scope = date + "/" + region + "/" + service + "/aws4_request";
        String stringToSign = ALGORITHM + "\n" + amzDate + "\n" + scope + "\n" + sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));

        byte[] kDate = hmac(("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8), date);
        byte[] kRegion = hmac(kDate, region);
        byte[] kService = hmac(kRegion, service);
        byte[] kSigning = hmac(kService, "aws4_request");
        String signature = HexFormat.of().formatHex(hmac(kSigning, stringToSign));

        return ALGORITHM + " Credential=" + accessKey + "/" + scope
                + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature;
    }

    /** SHA-256 hex of {@code content} (lower-case) — also the {@code x-amz-content-sha256} payload hash. */
    static String sha256Hex(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** RFC 3986 encoding of a URI path/segment; keeps {@code /} unless {@code encodeSlash}. */
    static String uriEncode(String input, boolean encodeSlash) {
        StringBuilder out = new StringBuilder();
        for (byte raw : input.getBytes(StandardCharsets.UTF_8)) {
            int b = raw & 0xFF;
            char c = (char) b;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '~' || c == '.') {
                out.append(c);
            } else if (c == '/') {
                out.append(encodeSlash ? "%2F" : "/");
            } else {
                out.append('%').append(String.format("%02X", b));
            }
        }
        return out.toString();
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("HmacSHA256 failed", e);
        }
    }
}
