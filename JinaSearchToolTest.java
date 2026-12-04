package com.patentpulse;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JinaSearchToolTest {
    @Test
    void loadsJinaKeyFromRootDotEnvAndLetsProcessEnvironmentOverrideIt(@TempDir Path tempDir) throws IOException {
        Path dotenv = tempDir.resolve(".env");
        Files.writeString(dotenv, "# local key\nJINA_API_KEY='file-key'\n");

        JinaConfig fileConfig = JinaConfig.load(Map.of(), dotenv);
        JinaConfig overridden = JinaConfig.load(Map.of("JINA_API_KEY", "environment-key"), dotenv);

        assertEquals("file-key", fileConfig.apiKey());
        assertEquals("environment-key", overridden.apiKey());
        assertFalse(fileConfig.toString().contains("file-key"));
        assertFalse(overridden.toString().contains("environment-key"));
    }

    @Test
    void reportsMissingKeyWithoutMakingARequest() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        try (MockJina server = new MockJina((exchange, ignored) -> {
            requests.incrementAndGet();
            send(exchange, 200, "{\"data\":[]}");
        })) {
            JinaSearchTool tool = server.tool(new JinaConfig("", ""));
            ToolResult result = tool.search("accident detection");
            JinaStatus status = tool.checkAvailability();

            assertTrue(result.error().contains("JINA_API_KEY is missing"));
            assertFalse(status.configured());
            assertFalse(status.available());
            assertTrue(status.message().contains("root .env"));
            assertEquals(0, requests.get());
        }
    }

    @Test
    void sendsAuthenticatedSearchAndPreservesReturnedSourceMetadata() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> accept = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        try (MockJina server = new MockJina((exchange, ignored) -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            accept.set(exchange.getRequestHeaders().getFirst("Accept"));
            query.set(URLDecoder.decode(exchange.getRequestURI().getRawQuery().substring(2),
                    StandardCharsets.UTF_8));
            send(exchange, 200, """
                    {"code":200,"status":20000,"data":[
                      {"title":"Smartphone accident detection",
                       "url":"https://research.example.test/record?id=42",
                       "content":"A returned research excerpt.",
                       "publishedTime":"2024"}]}
                    """);
        })) {
            ToolResult result = server.tool(new JinaConfig("test-key", "")).search("smartphone accident");

            assertEquals("Bearer test-key", authorization.get());
            assertEquals("application/json", accept.get());
            assertEquals("smartphone accident", query.get());
            assertEquals(1, result.evidence().size());
            assertEquals("Jina Search", result.evidence().get(0).source());
            assertEquals("https://research.example.test/record?id=42", result.evidence().get(0).url());
            assertEquals("A returned research excerpt.", result.evidence().get(0).description());
            assertEquals("2024", result.evidence().get(0).year());
        }
    }

    @Test
    void givesActionableMessagesForRejectedKeysAndRateLimits() throws Exception {
        try (MockJina unauthorized = new MockJina((exchange, ignored) ->
                send(exchange, 401, "{\"detail\":\"do not propagate response body\"}"));
             MockJina limited = new MockJina((exchange, ignored) -> send(exchange, 429, "{}"))) {
            ToolResult authFailure = unauthorized.tool(new JinaConfig("test-key", ""))
                    .search("test query");
            ToolResult rateFailure = limited.tool(new JinaConfig("test-key", ""))
                    .search("test query");

            assertTrue(authFailure.error().contains("Verify the key"));
            assertFalse(authFailure.error().contains("test-key"));
            assertFalse(authFailure.error().contains("do not propagate"));
            assertTrue(rateFailure.error().contains("rate limit"));
        }
    }

    @Test
    void rejectsMalformedSearchResponsesAndReportsConnectivity() throws Exception {
        try (MockJina malformed = new MockJina((exchange, ignored) -> send(exchange, 200, "not-json"));
             MockJina healthy = new MockJina((exchange, ignored) ->
                     send(exchange, 200, "{\"code\":200,\"status\":20000,\"data\":[]}"))) {
            ToolResult bad = malformed.tool(new JinaConfig("test-key", "")).search("test");
            JinaStatus status = healthy.tool(new JinaConfig("test-key", "")).checkAvailability();

            assertTrue(bad.error().contains("malformed response"));
            assertTrue(status.configured());
            assertTrue(status.available());
            assertEquals("Jina Search API is reachable.", status.message());
        }
    }

    @Test
    void reportsUnavailableJinaConnectionWithoutReturningLowLevelDetails() {
        URI unavailableEndpoint = URI.create("http://127.0.0.1:1/search");
        JinaSearchTool tool = new JinaSearchTool(HttpClient.newHttpClient(),
                new JinaConfig("test-key", ""), unavailableEndpoint);

        ToolResult result = tool.search("accident detection");

        assertTrue(result.error().contains("Cannot connect to Jina Search"));
        assertFalse(result.error().contains("test-key"));
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, response.length);
        try (var output = exchange.getResponseBody()) {
            output.write(response);
        }
    }

    @FunctionalInterface
    private interface RequestHandler {
        void handle(HttpExchange exchange, AtomicInteger requestCount) throws IOException;
    }

    private static final class MockJina implements AutoCloseable {
        private final HttpServer server;
        private final AtomicInteger requestCount = new AtomicInteger();

        private MockJina(RequestHandler handler) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/search", exchange -> {
                requestCount.incrementAndGet();
                handler.handle(exchange, requestCount);
            });
            server.start();
        }

        private JinaSearchTool tool(JinaConfig config) {
            URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/search");
            return new JinaSearchTool(HttpClient.newHttpClient(), config, endpoint);
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
