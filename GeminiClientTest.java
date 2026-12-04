package com.patentpulse;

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
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeminiClientTest {
    @Test
    void loadsGeminiKeyFromTheActualProjectRoot() {
        GeminiConfig config = GeminiConfig.load();
        assertEquals(config.primaryConfigured() || config.secondaryConfigured(), config.configured());
        if (config.primaryConfigured()) {
            assertFalse(config.toString().contains(config.apiKey()));
        }
        if (config.secondaryConfigured()) {
            assertFalse(config.toString().contains(config.secondaryApiKey()));
        }
    }

    @Test
    void loadsGeminiKeyFromDotEnvAndLetsProcessEnvironmentOverrideIt(@TempDir Path tempDir) throws IOException {
        Path dotenv = tempDir.resolve(".env");
        Files.writeString(dotenv, "# local keys\nGEMINI_API_KEY='file-key'\nGEMINI_API_KEY_2=\"secondary-file-key\"\n");

        GeminiConfig fileConfig = GeminiConfig.load(Map.of(), dotenv);
        GeminiConfig overridden = GeminiConfig.load(Map.of("GEMINI_API_KEY", "environment-key"), dotenv);

        assertEquals("file-key", fileConfig.apiKey());
        assertEquals("secondary-file-key", fileConfig.secondaryApiKey());
        assertEquals("environment-key", overridden.apiKey());
        assertEquals("secondary-file-key", overridden.secondaryApiKey());
        assertFalse(fileConfig.toString().contains("file-key"));
        assertFalse(fileConfig.toString().contains("secondary-file-key"));
        assertEquals("gemini-3.5-flash-lite", fileConfig.model());
    }

    @Test
    void reportsMissingKeyWithoutMakingARequest() {
        GeminiClient client = new GeminiClient(HttpClient.newHttpClient(),
                new GeminiConfig("", "", "", ""));

        GeminiStatus status = client.checkAvailability();

        assertFalse(status.configured());
        assertFalse(status.available());
        assertFalse(status.primaryKeyConfigured());
        assertFalse(status.secondaryKeyConfigured());
        assertTrue(status.message().contains("GEMINI_API_KEY is missing"));
    }

    @Test
    void validatesStructuredGeminiResponsesAndKeepsTheKeyOutOfTheResult() throws Exception {
        try (MockGemini server = new MockGemini()) {
            GeminiClient client = new GeminiClient(HttpClient.newHttpClient(),
                    new GeminiConfig("test-key", "gemini-3.5-flash-lite", "unused", ""),
                    server.endpoint());
            GeminiStatus status = client.checkAvailability();

            assertTrue(status.configured());
            assertTrue(status.available());
            assertTrue(status.primaryKeyConfigured());
            assertFalse(status.secondaryKeyConfigured());
            assertFalse(status.message().contains("test-key"));
            assertEquals(List.of("test-key"), server.authorizations);
        }
    }

    @Test
    void fallsBackToSecondaryKeyAfterPrimaryRateLimit() throws Exception {
        try (MockGemini server = new MockGemini("{\"status\":\"ok\"}", 429, 200)) {
            GeminiClient client = new GeminiClient(HttpClient.newHttpClient(),
                    new GeminiConfig("primary-key", "secondary-key",
                            "gemini-3.5-flash-lite", "unused", ""), server.endpoint());

            GeminiStatus status = client.checkAvailability();

            assertTrue(status.available());
            assertTrue(status.primaryKeyConfigured());
            assertTrue(status.secondaryKeyConfigured());
            assertEquals(List.of("primary-key", "secondary-key"), server.authorizations);
            assertFalse(status.message().contains("primary-key"));
            assertFalse(status.message().contains("secondary-key"));
        }
    }

    @Test
    void fallsBackToDotEnvKeyWhenShadowedEnvironmentKeyReturnsHttp400(@TempDir Path tempDir) throws Exception {
        Path dotenv = tempDir.resolve(".env");
        Files.writeString(dotenv, "GEMINI_API_KEY=valid-dotenv-key\n");
        GeminiConfig config = GeminiConfig.load(Map.of("GEMINI_API_KEY", "stale-env-key"), dotenv);
        assertEquals("stale-env-key", config.apiKey());
        assertEquals("valid-dotenv-key", config.secondaryApiKey());

        try (MockGemini server = new MockGemini("{\"error\":{\"message\":\"API key not valid\",\"status\":\"INVALID_ARGUMENT\"}}", 400, 200)) {
            GeminiClient client = new GeminiClient(HttpClient.newHttpClient(), config, server.endpoint());
            GeminiStatus status = client.checkAvailability();

            assertTrue(status.available());
            assertEquals(List.of("stale-env-key", "valid-dotenv-key"), server.authorizations);
        }
    }

    @Test
    void retriesTemporaryServerErrorsThenFallsBackOnce() throws Exception {
        try (MockGemini server = new MockGemini("{\"status\":\"ok\"}", 503, 503, 200)) {
            GeminiClient client = new GeminiClient(HttpClient.newHttpClient(),
                    new GeminiConfig("primary-key", "secondary-key",
                            "gemini-3.5-flash-lite", "unused", ""), server.endpoint());

            GeminiStatus status = client.checkAvailability();

            assertTrue(status.available());
            assertEquals(List.of("primary-key", "primary-key", "secondary-key"), server.authorizations);
        }
    }

    @Test
    void reflectsOnRetrievedEvidenceBeforeSuggestingAnotherSearch() throws Exception {
        try (MockGemini server = new MockGemini("""
                {"continue_research":true,"followup_query":"soil moisture forecast irrigation validation",
                 "reasoning":"Retrieved papers cover sensors but not forecast validation."}
                """)) {
            GeminiClient client = new GeminiClient(HttpClient.newHttpClient(),
                    new GeminiConfig("test-key", "gemini-3.5-flash-lite", "unused", ""),
                    server.endpoint());
            IdeaDna idea = new IdeaDna("summary", "water use", "farmers", "soil sensing",
                    List.of("soil moisture irrigation"), List.of(), List.of("soil moisture"),
                    List.of(), List.of("soil moisture"));
            List<EvidenceItem> evidence = List.of(new EvidenceItem(
                    "doi:10.1234/soil", "Soil moisture sensors for irrigation",
                    "Crossref", "https://doi.org/10.1234/soil", "2024",
                    "Retrieved paper abstract on soil sensing."));

            AgentReflection reflection = client.reflectOnResearch(idea, evidence, 1, 3);

            assertTrue(reflection.continueResearch());
            assertEquals("soil moisture forecast irrigation validation", reflection.followupQuery());
            assertTrue(server.requestBodies.toString().contains("Retrieved paper abstract"));
        }
    }

    @Test
    void includesSafeGoogleErrorMessageWhenAvailabilityCheckFails() throws Exception {
        String apiKey = "test-key";
        String errorBody = """
                {"error":{"code":400,"message":"Invalid API key test-key","status":"INVALID_ARGUMENT"}}
                """;
        try (MockGemini server = new MockGemini(errorBody, 400)) {
            GeminiClient client = new GeminiClient(HttpClient.newHttpClient(),
                    new GeminiConfig(apiKey, "secondary-key",
                            "gemini-3.5-flash-lite", "unused", ""),
                    server.endpoint());

            GeminiStatus status = client.checkAvailability();

            assertFalse(status.available());
            assertTrue(status.message().contains("HTTP 400"));
            assertTrue(status.message().contains("Invalid API key [redacted]"));
            assertFalse(status.message().contains(apiKey));
            assertEquals(List.of(apiKey), server.authorizations);
        }
    }

    @Test
    void actuallySendsIdeasToGeminiAndParsesSemanticIdeaDnaForThreeDomains() throws Exception {
        String responseJson = """
                {
                  "problem_definition":"The idea addresses delays and coordination gaps in a real-world service workflow.",
                  "target_users":["End users","Service providers","Operations staff"],
                  "technical_mechanism":"It combines data collection, intelligent prioritization, notifications, and coordinated follow-up.",
                  "core_solution":"An intelligent workflow coordination platform.",
                  "key_components":["Data collection","Prioritization","Notifications","Coordination"],
                  "value_proposition":"Faster and more consistent service delivery.",
                  "existing_alternatives":["Manual dispatch","Static matching systems"],
                  "innovation_claims":["AI-assisted prioritization is an interpretation to evaluate."],
                  "searchable_technical_concepts":["workflow optimization","dynamic assignment","service coordination"],
                  "research_queries":["Dynamic service dispatch optimization techniques","Human verification for automated service coordination"],
                  "explicit_information":["The idea requests a digital coordination workflow."],
                  "inferred_information":["End users and providers are likely stakeholders."],
                  "clarification_needed":["Specific geography and integration partners should be confirmed if important."],
                  "field_classifications":{
                    "problem_definition":{"classification":"AI-inferred","rationale":"Supported by the submitted workflow context."},
                    "target_users":{"classification":"AI-inferred","rationale":"Likely stakeholders inferred from the service description."},
                    "technical_mechanism":{"classification":"AI-inferred","rationale":"Based on the described coordination behavior."},
                    "core_solution":{"classification":"AI-inferred","rationale":"A semantic summary of the proposed platform."},
                    "key_components":{"classification":"AI-inferred","rationale":"Components are meaningfully inferred from the workflow."},
                    "value_proposition":{"classification":"AI-inferred","rationale":"The intended benefit follows from faster coordinated delivery."}
                  }
                }
                """;
        try (MockGemini server = new MockGemini(responseJson)) {
            GeminiClient client = new GeminiClient(HttpClient.newHttpClient(),
                    new GeminiConfig("test-key", "gemini-3.5-flash-lite", "unused", ""),
                    server.endpoint());
            String[] ideas = {
                "A food delivery application optimizes restaurant orders and delivery partner routes.",
                "An intelligent emergency response system detects road accidents using smartphone sensors.",
                "An AI-powered student learning assistant adapts lessons to individual progress."
            };
            for (String idea : ideas) {
                IdeaDna dna = client.analyzeIdeaDna(idea);
                assertTrue(dna.summary().startsWith("AI semantic interpretation"));
                assertFalse(dna.problem().isBlank());
                assertFalse(dna.targetUsers().isBlank());
                assertFalse(dna.coreSolution().isBlank());
                assertEquals(2, dna.researchQueries().size());
                assertTrue(dna.researchQueries().stream().noneMatch(query ->
                        query.matches("(?i).*\\b(\\w+)\\s+\\1\\b.*")));
                assertFalse(dna.fieldClassifications().isEmpty());
            }
            assertEquals(3, server.requestCount.get());
            for (String idea : ideas) {
                assertTrue(server.requestBodies.toString().contains(idea));
            }
        }
    }

    private static final class MockGemini implements AutoCloseable {
        private final HttpServer server;
        private final AtomicInteger requestCount = new AtomicInteger();
        private final StringBuilder requestBodies = new StringBuilder();
        private final List<String> authorizations = new java.util.concurrent.CopyOnWriteArrayList<>();
        private final List<Integer> statuses;

        private MockGemini() throws IOException {
            this("{\"status\":\"ok\"}", 200);
        }

        private MockGemini(String responseJson) throws IOException {
            this(responseJson, 200);
        }

        private MockGemini(String responseJson, int... statuses) throws IOException {
            this.statuses = java.util.Arrays.stream(statuses).boxed().toList();
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/gemini", exchange -> {
                int requestNumber = requestCount.incrementAndGet();
                authorizations.add(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
                requestBodies.append(new String(exchange.getRequestBody().readAllBytes(),
                        StandardCharsets.UTF_8));
                int status = this.statuses.get(Math.min(requestNumber - 1, this.statuses.size() - 1));
                if (status >= 400) {
                    send(exchange, status, responseJson);
                } else {
                    String escaped = responseJson.replace("\\", "\\\\").replace("\"", "\\\"")
                            .replace("\r", "\\r").replace("\n", "\\n");
                    String body = """
                            {"candidates":[{"content":{"parts":[{"text":"%s"}]}}]}
                            """.formatted(escaped);
                    send(exchange, status, body);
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

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
