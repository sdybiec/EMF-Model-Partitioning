// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;

/**
 * {@link S3Api} over the JDK HTTP client for any S3-compatible endpoint (spec §13.4, §13.6) —
 * real AWS S3, MinIO, or a test server such as ladon-s3-server. Uses <b>path-style</b>
 * addressing ({@code {endpoint}/{bucket}/{key}}) and signs each request with
 * {@link AwsV4Signer}. Dependency-free: no AWS SDK.
 *
 * <p>Concurrency tokens are the object <b>ETag</b>; conditional PUT maps
 * {@link Precondition} to {@code If-Match} / {@code If-None-Match}, giving the §13.5
 * compare-and-set. Pass {@code null} credentials for an anonymous endpoint.
 */
public final class HttpS3Api implements S3Api {

    private static final DateTimeFormatter AMZ_DATE =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final Pattern KEY_TAG = Pattern.compile("<Key>(.*?)</Key>", Pattern.DOTALL);
    private static final Pattern NEXT_TOKEN = Pattern.compile("<NextContinuationToken>(.*?)</NextContinuationToken>", Pattern.DOTALL);
    private static final Pattern TRUNCATED = Pattern.compile("<IsTruncated>\\s*true\\s*</IsTruncated>");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String endpoint;
    private final String bucket;
    private final String region;
    private final AwsV4Signer signer; // null ⇒ anonymous

    public HttpS3Api(String endpoint, String bucket, String region, String accessKey, String secretKey) {
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint").replaceAll("/+$", "");
        this.bucket = Objects.requireNonNull(bucket, "bucket");
        this.region = region == null ? "us-east-1" : region;
        this.signer = accessKey == null ? null : new AwsV4Signer(accessKey, secretKey, this.region, "s3");
    }

    @Override
    public String bucket() {
        return bucket;
    }

    @Override
    public Optional<String> head(String key) {
        HttpResponse<byte[]> response = send("HEAD", "/" + bucket + "/" + AwsV4Signer.uriEncode(key, false),
                "", null, Map.of());
        if (response.statusCode() == 404) {
            return Optional.empty();
        }
        require2xx(response, "HEAD " + key);
        return etagOf(response);
    }

    @Override
    public byte[] get(String key) {
        HttpResponse<byte[]> response = send("GET", "/" + bucket + "/" + AwsV4Signer.uriEncode(key, false),
                "", null, Map.of());
        if (response.statusCode() == 404) {
            throw new NoSuchElementException("no such key: " + key);
        }
        require2xx(response, "GET " + key);
        return response.body();
    }

    @Override
    public String put(String key, byte[] content, Precondition precondition) {
        Map<String, String> conditional = switch (preconditionKind(precondition)) {
            case ABSENT -> Map.of("if-none-match", "*");
            case MATCH -> Map.of("if-match", precondition.requiredEtag());
            case NONE -> Map.of();
        };
        HttpResponse<byte[]> response = send("PUT", "/" + bucket + "/" + AwsV4Signer.uriEncode(key, false),
                "", content, conditional);
        if (response.statusCode() == 412 || response.statusCode() == 409) {
            throw new ConflictException("precondition failed for " + key);
        }
        require2xx(response, "PUT " + key);
        return etagOf(response).orElseGet(() -> InMemoryEtag.of(content));
    }

    @Override
    public void delete(String key) {
        HttpResponse<byte[]> response = send("DELETE", "/" + bucket + "/" + AwsV4Signer.uriEncode(key, false),
                "", null, Map.of());
        if (response.statusCode() == 404) {
            return; // already gone — a no-op
        }
        require2xx(response, "DELETE " + key);
    }

    @Override
    public List<String> list(String prefix) {
        List<String> keys = new ArrayList<>();
        String continuation = null;
        do {
            String query = "list-type=2&prefix=" + AwsV4Signer.uriEncode(prefix, true)
                    + (continuation == null ? "" : "&continuation-token=" + AwsV4Signer.uriEncode(continuation, true));
            HttpResponse<byte[]> response = send("GET", "/" + bucket, canonicalQuery(query), null, Map.of());
            require2xx(response, "LIST " + prefix);
            String body = new String(response.body(), java.nio.charset.StandardCharsets.UTF_8);
            for (Matcher m = KEY_TAG.matcher(body); m.find(); ) {
                keys.add(xmlUnescape(m.group(1)));
            }
            Matcher next = NEXT_TOKEN.matcher(body);
            continuation = TRUNCATED.matcher(body).find() && next.find() ? xmlUnescape(next.group(1)) : null;
        } while (continuation != null);
        return keys;
    }

    // --- request signing & transport ---------------------------------------

    private HttpResponse<byte[]> send(String method, String canonicalUri, String canonicalQuery,
                                      byte[] body, Map<String, String> extraHeaders) {
        byte[] payload = body == null ? new byte[0] : body;
        String payloadHash = AwsV4Signer.sha256Hex(payload);
        String amzDate = AMZ_DATE.format(Instant.now());

        URI url = URI.create(endpoint + canonicalUri + (canonicalQuery.isEmpty() ? "" : "?" + canonicalQuery));
        TreeMap<String, String> signed = new TreeMap<>();
        signed.put("host", url.getPort() == -1 ? url.getHost() : url.getHost() + ":" + url.getPort());
        signed.put("x-amz-content-sha256", payloadHash);
        signed.put("x-amz-date", amzDate);
        extraHeaders.forEach((k, v) -> signed.put(k.toLowerCase(java.util.Locale.ROOT), v));

        HttpRequest.Builder request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(30))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(body));
        // Host is set by the client; sign it but do not add it as a (restricted) header.
        signed.forEach((k, v) -> {
            if (!k.equals("host")) {
                request.header(k, v);
            }
        });
        if (signer != null) {
            request.header("Authorization", signer.authorization(method, canonicalUri, canonicalQuery, signed, payloadHash));
        }
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException("S3 request failed: " + method + " " + url, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted during " + method + " " + url, e);
        }
    }

    /** Sort query parameters as SigV4 requires (they are already {@code key=value} encoded). */
    private static String canonicalQuery(String query) {
        String[] params = query.split("&");
        java.util.Arrays.sort(params);
        return String.join("&", params);
    }

    private enum Kind { NONE, ABSENT, MATCH }

    private static Kind preconditionKind(Precondition p) {
        if (p.requiresAbsent()) {
            return Kind.ABSENT;
        }
        return p.requiredEtag() != null ? Kind.MATCH : Kind.NONE;
    }

    private static Optional<String> etagOf(HttpResponse<byte[]> response) {
        return response.headers().firstValue("ETag").map(e -> e.replaceAll("^\"|\"$", ""));
    }

    private static void require2xx(HttpResponse<byte[]> response, String what) {
        if (response.statusCode() / 100 != 2) {
            throw new IllegalStateException("S3 " + what + " failed: HTTP " + response.statusCode()
                    + " " + new String(response.body(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private static String xmlUnescape(String s) {
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'");
    }

    /** Fallback ETag when a server omits the header on PUT (content MD5, matching S3 single-part). */
    private static final class InMemoryEtag {
        static String of(byte[] content) {
            try {
                return java.util.HexFormat.of().formatHex(
                        java.security.MessageDigest.getInstance("MD5").digest(content));
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
