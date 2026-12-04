package com.patentpulse;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroqClientTest {
    private static final String TEST_KEY = "test-groq-secret";

    @Test
    void loadsGroqApiPropertyFromEnvironmentPlaceholderWithoutLeakingIt(@TempDir Path tempDir)
            throws IOException {
        Path dotenv = tempDir.resolve(".env");
        Files.writeString(dotenv, "groq.api.key=${GROQ_API_KEY}\nGROQ_MODEL=" + GroqConfig.DEFAULT_MODEL + "\n");

        GroqConfig config = GroqConfig.load(Map.of("GROQ_API_KEY", TEST_KEY), dotenv);

        assertTrue(config.configured());
        assertEquals(GroqConfig.DEFAULT_MODEL, config.model());
        assertFalse(config.toString().contains(TEST_KEY));
    }

    @Test
    void acceptsTheRequestedDottedGroqApiKeyProperty() {
        GroqConfig config = GroqConfig.load(Map.of("groq.api.key", TEST_KEY), Path.of("missing.env"));

        assertTrue(config.configured());
        assertFalse(config.toString().contains(TEST_KEY));
    }

    @Test
    void availabilityCheckSendsAuthenticatedJsonModeCompletionAndParsesOpenAiResponse() throws Exception {
        try (MockGroq server = new MockGroq(200, groqResponse("{\"status\":\"ok\"}"))) {
            GroqClient client = new GroqClient(HttpClient.newHttpClient(),
                    new GroqConfig(TEST_KEY, GroqConfig.DEFAULT_MODEL, ""),
                    server.endpoint());

            ProviderStatus status = client.checkProviderAvailability();

            assertTrue(status.configured());
            assertTrue(status.available());
            assertEquals("Groq", status.provider());
            assertEquals("Bearer " + TEST_KEY, server.authorization.get());
            assertEquals(GroqConfig.DEFAULT_MODEL,
                    server.request.get().getAsJsonObject().get("model").getAsString());
            assertEquals("json_object",
                    server.request.get().getAsJsonObject().getAsJsonObject("response_format")
                            .get("type").getAsString());
            assertTrue(server.request.get().toString().contains("Respond with valid JSON only"));
            assertFalse(status.message().contains(TEST_KEY));
        }
    }

    @Test
    void reportsAuthenticationAndRateLimitErrorsWithoutExposingTheKey() throws Exception {
        for (int code : List.of(401, 429)) {
            String error = "{\"error\":{\"message\":\""
                    + (code == 401 ? "Invalid API key " + TEST_KEY : "Rate limit reached")
                    + "\"}}";
            try (MockGroq server = new MockGroq(code, error)) {
                GroqClient client = new GroqClient(HttpClient.newHttpClient(),
                        new GroqConfig(TEST_KEY, GroqConfig.DEFAULT_MODEL, ""),
                        server.endpoint());

                ProviderStatus status = client.checkProviderAvailability();

                assertFalse(status.available());
                assertTrue(status.message().contains("HTTP " + code));
                assertTrue(status.message().contains(code == 401 ? "authentication failed" : "rate limit"));
                assertFalse(status.message().contains(TEST_KEY));
                assertEquals(1, server.calls.get());
            }
        }
    }

    @Test
    void retriesTemporaryGroqServerErrorsAndReportsTheFinalStatus() throws Exception {
        try (MockGroq server = new MockGroq(503, "{\"error\":{\"message\":\"Temporarily unavailable\"}}")) {
            GroqClient client = new GroqClient(HttpClient.newHttpClient(),
                    new GroqConfig(TEST_KEY, GroqConfig.DEFAULT_MODEL, ""),
                    server.endpoint());

            ProviderStatus status = client.checkProviderAvailability();

            assertFalse(status.available());
            assertTrue(status.message().contains("HTTP 503"));
            assertEquals(2, server.calls.get());
        }
    }

    @Test
    void timesOutClearlyAndDoesNotIncludeCredentials() throws Exception {
        try (MockGroq server = new MockGroq(200, groqResponse("{\"status\":\"ok\"}"), 250)) {
            GroqClient client = new GroqClient(HttpClient.newHttpClient(),
                    new GroqConfig(TEST_KEY, GroqConfig.DEFAULT_MODEL, ""),
                    server.endpoint(), Duration.ofMillis(75));

            ProviderStatus status = client.checkProviderAvailability();

            assertFalse(status.available());
            assertTrue(status.message().contains("timed out"));
            assertFalse(status.message().contains(TEST_KEY));
        }
    }

    @Test
    void marksMalformedChatCompletionUnavailable() throws Exception {
        try (MockGroq server = new MockGroq(200, "{\"choices\":[]}")) {
            GroqClient client = new GroqClient(HttpClient.newHttpClient(),
                    new GroqConfig(TEST_KEY, GroqConfig.DEFAULT_MODEL, ""),
                    server.endpoint());

            ProviderStatus status = client.checkProviderAvailability();

            assertFalse(status.available());
            assertTrue(status.message().contains("no chat completion choices"));
        }
    }

    @Test
    void fallsBackToGeminiWhenGroqAuthenticationFails() throws Exception {
        String ideaResponse = """
                {"problem_definition":"Reduce emergency response delays.",
                 "technical_mechanism":"Smartphone sensors identify road accidents.",
                 "core_solution":"An emergency coordination workflow.",
                 "target_users":["Emergency responders"],
                 "key_components":["Sensors","Dispatch"],
                 "value_proposition":"Faster coordination.",
                 "searchable_technical_concepts":["accident detection","emergency dispatch"],
                 "research_queries":["smartphone accident detection research",
                                     "emergency dispatch coordination patents"]}
                """;
        try (MockGroq groq = new MockGroq(401, "{\"error\":{\"message\":\"Invalid API key\"}}");
             MockGemini gemini = new MockGemini(ideaResponse)) {
            GeminiClient geminiClient = new GeminiClient(HttpClient.newHttpClient(),
                    new GeminiConfig("gemini-test-key", "gemini-3.5-flash-lite", "unused", ""),
                    gemini.endpoint());
            AiProviderRouter router = new AiProviderRouter(List.of(
                    new GroqClient(HttpClient.newHttpClient(),
                            new GroqConfig(TEST_KEY, GroqConfig.DEFAULT_MODEL, ""), groq.endpoint()),
                    geminiClient));

            ProviderResult<IdeaDna> result = router.analyzeIdeaDna(
                    "A smartphone system detects accidents and coordinates nearby emergency responders.");

            assertEquals("Gemini", result.provider());
            assertTrue(result.value().summary().startsWith("AI semantic interpretation"));
            assertEquals(1, result.fallbackFailures().size());
            assertFalse(result.fallbackFailures().toString().contains(TEST_KEY));
            assertFalse(result.fallbackFailures().toString().contains("gemini-test-key"));
        }
    }

    @Test
    void reportsModelNotFoundOnHttp404AndFallsBackToGemini() throws Exception {
        String ideaResponse = """
                {"problem_definition":"Reduce emergency response delays.",
                 "technical_mechanism":"Smartphone sensors identify road accidents.",
                 "core_solution":"An emergency coordination workflow.",
                 "target_users":["Emergency responders"],
                 "key_components":["Sensors","Dispatch"],
                 "value_proposition":"Faster coordination.",
                 "searchable_technical_concepts":["accident detection","emergency dispatch"],
                 "research_queries":["smartphone accident detection research",
                                     "emergency dispatch coordination patents"]}
                """;
        try (MockGroq groq = new MockGroq(404, "{\"error\":{\"message\":\"The model does not exist\"}}");
             MockGemini gemini = new MockGemini(ideaResponse)) {
            GroqClient groqClient = new GroqClient(HttpClient.newHttpClient(),
                    new GroqConfig(TEST_KEY, "missing-model", ""), groq.endpoint());

            ProviderStatus status = groqClient.checkProviderAvailability();
            assertFalse(status.available());
            assertTrue(status.message().contains("HTTP 404"));
            assertTrue(status.message().contains("missing-model"));
            assertFalse(status.message().contains(TEST_KEY));

            GeminiClient geminiClient = new GeminiClient(HttpClient.newHttpClient(),
                    new GeminiConfig("gemini-test-key", "gemini-3.5-flash-lite", "unused", ""),
                    gemini.endpoint());
            AiProviderRouter router = new AiProviderRouter(List.of(groqClient, geminiClient));
            ProviderResult<IdeaDna> result = router.analyzeIdeaDna(
                    "A smartphone system detects accidents and coordinates nearby emergency responders.");
            assertEquals("Gemini", result.provider());
            assertEquals(1, result.fallbackFailures().size());
        }
    }

    private static String groqResponse(String content) {
        return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":"
                + new com.google.gson.Gson().toJson(content) + "}}]}";
    }

    private static final class MockGroq implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable);
            thread.setDaemon(true);
            return thread;
        });
        private final int statusCode;
        private final String responseBody;
        private final long delayMillis;
        private final AtomicInteger calls = new AtomicInteger();
        private final AtomicReference<String> authorization = new AtomicReference<>();
        private final AtomicReference<JsonObject> request = new AtomicReference<>();

        private MockGroq(int statusCode, String responseBody) throws IOException {
            this(statusCode, responseBody, 0);
        }

        private MockGroq(int statusCode, String responseBody, long delayMillis) throws IOException {
            this.statusCode = statusCode;
            this.responseBody = responseBody;
            this.delayMillis = delayMillis;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(executor);
            server.createContext("/chat/completions", this::handle);
            server.start();
        }

        private URI endpoint() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/chat/completions");
        }

        private void handle(HttpExchange exchange) throws IOException {
            calls.incrementAndGet();
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            request.set(JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8)).getAsJsonObject());
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
            try {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(statusCode, body.length);
                exchange.getResponseBody().write(body);
            } catch (IOException ignored) {
                // The timeout test intentionally closes the client request before this response is written.
            } finally {
                exchange.close();
            }
        }

        @Override
        public void close() {
            server.stop(0);
            executor.shutdownNow();
        }
    }

    private static final class MockGemini implements AutoCloseable {
        private final HttpServer server;

        private MockGemini(String content) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/gemini", exchange -> {
                String escaped = content.replace("\\", "\\\\").replace("\"", "\\\"")
                        .replace("\r", "\\r").replace("\n", "\\n");
                String response = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\""
                        + escaped + "\"}]}}]}";
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(bytes);
                }
            });
            server.start();
        }

        private URI endpoint() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/gemini");
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
