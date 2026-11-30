// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A tiny in-process S3-compatible HTTP server for testing {@link HttpS3Api} over a real socket
 * (no external server, no AWS SDK). Implements path-style PUT/GET/HEAD/DELETE and a
 * single-page ListObjectsV2, with ETag and {@code If-Match}/{@code If-None-Match} conditional
 * writes. It does not verify SigV4 (the signer is validated separately against the AWS vector).
 */
public final class EmbeddedS3 implements AutoCloseable {

    private final HttpServer server;
    private final String bucket;
    private final ConcurrentMap<String, byte[]> objects = new ConcurrentHashMap<>();

    public EmbeddedS3(String bucket) {
        this.bucket = bucket;
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        server.createContext("/", this::handle);
        server.start();
    }

    public String endpoint() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private synchronized void handle(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath(); // /bucket/key...
            String query = exchange.getRequestURI().getQuery();
            String prefix = "/" + bucket;
            if (path.equals(prefix) || path.equals(prefix + "/")) {
                list(exchange, query); // ListObjectsV2
                return;
            }
            String key = path.substring(prefix.length() + 1); // after "/bucket/"
            switch (exchange.getRequestMethod()) {
                case "PUT" -> put(exchange, key);
                case "GET" -> get(exchange, key);
                case "HEAD" -> head(exchange, key);
                case "DELETE" -> delete(exchange, key);
                default -> respond(exchange, 405, new byte[0]);
            }
        } finally {
            exchange.close();
        }
    }

    private void put(HttpExchange exchange, String key) throws IOException {
        byte[] body = exchange.getRequestBody().readAllBytes();
        byte[] existing = objects.get(key);
        String ifNoneMatch = exchange.getRequestHeaders().getFirst("If-Match") == null
                ? exchange.getRequestHeaders().getFirst("If-None-Match") : null;
        String ifMatch = exchange.getRequestHeaders().getFirst("If-Match");
        if ("*".equals(ifNoneMatch) && existing != null) {
            respond(exchange, 412, new byte[0]); // create-only failed
            return;
        }
        if (ifMatch != null) {
            if (existing == null || !unquote(ifMatch).equals(etag(existing))) {
                respond(exchange, 412, new byte[0]); // compare-and-set failed
                return;
            }
        }
        objects.put(key, body);
        exchange.getResponseHeaders().add("ETag", "\"" + etag(body) + "\"");
        respond(exchange, 200, new byte[0]);
    }

    private void get(HttpExchange exchange, String key) throws IOException {
        byte[] content = objects.get(key);
        if (content == null) {
            respond(exchange, 404, new byte[0]);
            return;
        }
        exchange.getResponseHeaders().add("ETag", "\"" + etag(content) + "\"");
        respond(exchange, 200, content);
    }

    private void head(HttpExchange exchange, String key) throws IOException {
        byte[] content = objects.get(key);
        if (content == null) {
            respond(exchange, 404, new byte[0]);
            return;
        }
        exchange.getResponseHeaders().add("ETag", "\"" + etag(content) + "\"");
        exchange.sendResponseHeaders(200, -1); // HEAD: no body
    }

    private void delete(HttpExchange exchange, String key) throws IOException {
        objects.remove(key);
        respond(exchange, 204, new byte[0]);
    }

    private void list(HttpExchange exchange, String query) throws IOException {
        Map<String, String> params = parseQuery(query);
        String prefix = params.getOrDefault("prefix", "");
        List<String> keys = objects.keySet().stream().filter(k -> k.startsWith(prefix)).sorted().toList();
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?><ListBucketResult>");
        xml.append("<IsTruncated>false</IsTruncated>");
        for (String key : keys) {
            xml.append("<Contents><Key>").append(escape(key)).append("</Key></Contents>");
        }
        xml.append("</ListBucketResult>");
        respond(exchange, 200, xml.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void respond(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> map = new java.util.HashMap<>();
        if (query == null) {
            return map;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(pair.substring(0, eq),
                        java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        return map;
    }

    private static String unquote(String s) {
        return s.replaceAll("^\"|\"$", "");
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String etag(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(content));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
