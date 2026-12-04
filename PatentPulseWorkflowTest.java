package com.patentpulse;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.javalin.Javalin;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatentPulseWorkflowTest {
    private static final String IDEA =
            "An intelligent emergency response system that detects road accidents using smartphone sensors and automatically coordinates nearby ambulances, hospitals and emergency responders.";
    private static final String TEST_KEY = "workflow-test-key";

    @Test
    void servesHealthAndCompletesARealJobWithAttributedJinaAndExistingSourceEvidence() throws Exception {
        try (ProviderFixture providers = new ProviderFixture(200)) {
            HttpClient http = HttpClient.newHttpClient();
            AgentOrchestrator agent = providers.agent(http, new JinaConfig(TEST_KEY, ""), 2);
            Javalin app = PatentPulseApp.createApp(agent).start(0);
            try {
                String appRoot = "http://127.0.0.1:" + app.port();
                HttpResponse<String> homepage = http.send(
                        HttpRequest.newBuilder(URI.create(appRoot + "/")).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, homepage.statusCode());
                assertTrue(homepage.body().contains("Jina Search"));
                assertFalse(homepage.body().contains("Ollama"));

                HttpResponse<String> health = http.send(
                        HttpRequest.newBuilder(URI.create(appRoot + "/api/health")).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, health.statusCode());
                JsonObject healthJson = JsonParser.parseString(health.body()).getAsJsonObject();
                assertTrue(healthJson.get("jinaConfigured").getAsBoolean());
                assertTrue(healthJson.get("jinaAvailable").getAsBoolean());
                assertFalse(healthJson.get("geminiPrimaryKeyConfigured").getAsBoolean());
                assertFalse(healthJson.get("geminiSecondaryKeyConfigured").getAsBoolean());
                assertFalse(health.body().contains(TEST_KEY));
                assertEquals("Bearer " + TEST_KEY, providers.lastAuthorization.get());

                HttpRequest acceptedRequest = HttpRequest.newBuilder(URI.create(appRoot + "/api/research/jobs"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"idea\":\"" + IDEA + "\"}"))
                        .build();
                HttpResponse<String> accepted = http.send(acceptedRequest, HttpResponse.BodyHandlers.ofString());
                assertEquals(202, accepted.statusCode());
                String jobId = JsonParser.parseString(accepted.body()).getAsJsonObject().get("jobId").getAsString();
                HttpResponse<String> statusResponse = null;
                JsonObject snapshot = null;
                for (int attempt = 0; attempt < 150; attempt++) {
                    statusResponse = http.send(HttpRequest.newBuilder(
                                    URI.create(appRoot + "/api/research/jobs/" + jobId)).GET().build(),
                            HttpResponse.BodyHandlers.ofString());
                    snapshot = JsonParser.parseString(statusResponse.body()).getAsJsonObject();
                    if ("completed".equals(snapshot.get("status").getAsString())
                            || "failed".equals(snapshot.get("status").getAsString())) {
                        break;
                    }
                    Thread.sleep(30);
                }

                assertEquals(200, statusResponse.statusCode());
                assertEquals("completed", snapshot.get("status").getAsString(), statusResponse.body());
                assertEquals("SYNTHESIZE", snapshot.get("currentStage").getAsString());
                JsonObject report = snapshot.getAsJsonObject("report");
                assertEquals("Deterministic heuristics with Jina Search retrieval",
                        report.get("analysisMode").getAsString());
                assertTrue(report.getAsJsonArray("priorArt").size() >= 3);
                assertEquals(3, report.getAsJsonObject("priorArtAnalysis").getAsJsonArray("approaches").size());
                assertFalse(report.getAsJsonArray("gapAnalysis").isEmpty());
                assertTrue(report.getAsJsonObject("realityCheck").getAsJsonArray("implementationRisks").size() > 0);
                assertTrue(report.getAsJsonObject("resourceBridge").getAsJsonArray("resources").size() > 0);
                assertEquals(5, report.getAsJsonObject("blueprint").getAsJsonArray("phases").size());
                assertTrue(report.getAsJsonArray("workflowEvents").size() > 0);
                assertTrue(report.getAsJsonArray("toolExecutions").asList().stream()
                        .anyMatch(tool -> "Jina Search".equals(tool.getAsJsonObject().get("tool").getAsString())));
                assertTrue(report.getAsJsonArray("priorArt").asList().stream()
                        .anyMatch(item -> "Jina Search".equals(item.getAsJsonObject().get("source").getAsString())
                                && "https://research.example.test/jina-accident"
                                .equals(item.getAsJsonObject().get("url").getAsString())));
                for (var gap : report.getAsJsonArray("gapAnalysis")) {
                    assertFalse(gap.getAsJsonObject().getAsJsonArray("evidenceReferences").isEmpty());
                }
                assertTrue(providers.jinaCalls.get() >= 4);
                assertTrue(providers.openAlexCalls.get() >= 2);
                assertTrue(providers.patentCalls.get() >= 2);
            } finally {
                app.stop();
            }
        }
    }

    @Test
    void reportsRejectedJinaKeyAndKeepsPartialEvidenceWithoutInventingFallbacks() throws Exception {
        try (ProviderFixture providers = new ProviderFixture(401)) {
            HttpClient http = HttpClient.newHttpClient();
            AgentOrchestrator agent = providers.agent(http, new JinaConfig(TEST_KEY, ""), 1);
            Javalin app = PatentPulseApp.createApp(agent).start(0);
            try {
                String appRoot = "http://127.0.0.1:" + app.port();
                HttpResponse<String> health = http.send(
                        HttpRequest.newBuilder(URI.create(appRoot + "/api/health")).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                JsonObject healthJson = JsonParser.parseString(health.body()).getAsJsonObject();
                assertTrue(healthJson.get("jinaConfigured").getAsBoolean());
                assertFalse(healthJson.get("jinaAvailable").getAsBoolean());
                assertTrue(healthJson.get("message").getAsString().contains("Verify the key"));
                assertFalse(health.body().contains(TEST_KEY));

                HttpResponse<String> accepted = http.send(HttpRequest.newBuilder(
                                URI.create(appRoot + "/api/research/jobs"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"idea\":\"" + IDEA + "\"}"))
                        .build(), HttpResponse.BodyHandlers.ofString());
                String jobId = JsonParser.parseString(accepted.body()).getAsJsonObject().get("jobId").getAsString();
                JsonObject snapshot = pollUntilFinished(http, appRoot, jobId);

                assertEquals("completed", snapshot.get("status").getAsString());
                JsonObject report = snapshot.getAsJsonObject("report");
                assertTrue(report.getAsJsonArray("warnings").asList().stream()
                        .anyMatch(warning -> warning.getAsString().contains("Verify the key")));
                assertTrue(report.getAsJsonArray("priorArt").asList().stream()
                        .anyMatch(item -> "Google Patents".equals(item.getAsJsonObject().get("source").getAsString())));
                assertFalse(report.toString().contains(TEST_KEY));
            } finally {
                app.stop();
            }
        }
    }

    @Test
    void reportsMissingJinaKeyThroughHealthAndKeepsOtherSourcesUsable() throws Exception {
        try (ProviderFixture providers = new ProviderFixture(200)) {
            HttpClient http = HttpClient.newHttpClient();
            AgentOrchestrator agent = providers.agent(http, new JinaConfig("", ""), 1);
            Javalin app = PatentPulseApp.createApp(agent).start(0);
            try {
                HttpResponse<String> health = http.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/api/health"))
                                .GET().build(), HttpResponse.BodyHandlers.ofString());
                JsonObject body = JsonParser.parseString(health.body()).getAsJsonObject();

                assertFalse(body.get("jinaConfigured").getAsBoolean());
                assertFalse(body.get("jinaAvailable").getAsBoolean());
                assertTrue(body.get("message").getAsString().contains("JINA_API_KEY is missing"));
                assertEquals(0, providers.jinaCalls.get());
            } finally {
                app.stop();
            }
        }
    }

    @Test
    void healthChecksGroqConnectivityAndNeverReturnsItsCredential() throws Exception {
        try (ProviderFixture providers = new ProviderFixture(200)) {
            HttpClient http = HttpClient.newHttpClient();
            URI root = URI.create("http://127.0.0.1:" + providers.server.getAddress().getPort());
            AiProviderRouter aiProviders = new AiProviderRouter(java.util.List.of(
                    new GroqClient(http, new GroqConfig(TEST_KEY, GroqConfig.DEFAULT_MODEL, ""),
                            root.resolve("/groq")),
                    new GeminiClient(http, new GeminiConfig("", "", "", ""))));
            AgentOrchestrator agent = providers.agent(http, new JinaConfig("", ""), aiProviders, 1);
            Javalin app = PatentPulseApp.createApp(agent).start(0);
            try {
                HttpResponse<String> health = http.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/api/health"))
                                .GET().build(), HttpResponse.BodyHandlers.ofString());
                JsonObject body = JsonParser.parseString(health.body()).getAsJsonObject();

                assertEquals(200, health.statusCode());
                assertTrue(body.get("groqConfigured").getAsBoolean());
                assertTrue(body.get("groqAvailable").getAsBoolean());
                assertEquals("Groq AI", body.get("activeProvider").getAsString());
                assertFalse(body.toString().contains(TEST_KEY));
                assertEquals(1, providers.groqCalls.get());
                assertEquals("Bearer " + TEST_KEY, providers.lastGroqAuthorization.get());
                assertTrue(providers.lastGroqRequest.get().contains(GroqConfig.DEFAULT_MODEL));
            } finally {
                app.stop();
            }
        }
    }

    @Test
    void allowsSameOriginPostAndReturnsJson403ForDisallowedOrigin() throws Exception {
        try (ProviderFixture providers = new ProviderFixture(200)) {
            HttpClient http = HttpClient.newHttpClient();
            AgentOrchestrator agent = providers.agent(http, new JinaConfig("", ""), 1);
            Javalin app = PatentPulseApp.createApp(agent).start(0);
            try {
                String appRoot = "http://127.0.0.1:" + app.port();
                HttpResponse<String> sameOrigin = http.send(
                        HttpRequest.newBuilder(URI.create(appRoot + "/api/research/jobs"))
                                .header("Origin", appRoot)
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(
                                        "{\"idea\":\"A wearable acoustic sensor patch for asthma monitoring.\"}"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(202, sameOrigin.statusCode());
                assertTrue(sameOrigin.body().contains("jobId"));

                HttpResponse<String> disallowed = http.send(
                        HttpRequest.newBuilder(URI.create(appRoot + "/api/research/jobs"))
                                .header("Origin", "https://disallowed.example")
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(
                                        "{\"idea\":\"A wearable acoustic sensor patch for asthma monitoring.\"}"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(403, disallowed.statusCode());
                assertTrue(disallowed.body().contains("cors_origin_not_allowed"));
            } finally {
                app.stop();
            }
        }
    }

    private static JsonObject pollUntilFinished(HttpClient http, String appRoot, String jobId) throws Exception {
        JsonObject snapshot = null;
        for (int attempt = 0; attempt < 150; attempt++) {
            HttpResponse<String> status = http.send(HttpRequest.newBuilder(
                            URI.create(appRoot + "/api/research/jobs/" + jobId)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            snapshot = JsonParser.parseString(status.body()).getAsJsonObject();
            if ("completed".equals(snapshot.get("status").getAsString())
                    || "failed".equals(snapshot.get("status").getAsString())) {
                break;
            }
            Thread.sleep(30);
        }
        return snapshot;
    }

    private static final class ProviderFixture implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService executor = Executors.newCachedThreadPool();
        private final int jinaStatus;
        private final AtomicInteger jinaCalls = new AtomicInteger();
        private final AtomicInteger openAlexCalls = new AtomicInteger();
        private final AtomicInteger patentCalls = new AtomicInteger();
        private final AtomicInteger groqCalls = new AtomicInteger();
        private final AtomicReference<String> lastAuthorization = new AtomicReference<>();
        private final AtomicReference<String> lastGroqAuthorization = new AtomicReference<>();
        private final AtomicReference<String> lastGroqRequest = new AtomicReference<>();

        private ProviderFixture(int jinaStatus) throws IOException {
            this.jinaStatus = jinaStatus;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(executor);
            server.createContext("/jina", this::jina);
            server.createContext("/works", this::works);
            server.createContext("/crossref", this::crossref);
            server.createContext("/patents", this::patents);
            server.createContext("/groq", this::groq);
            server.start();
        }

        private AgentOrchestrator agent(HttpClient http, JinaConfig config, int maxIterations) {
            return agent(http, config, new AiProviderRouter(java.util.List.of(
                    new GeminiClient(http, new GeminiConfig("", "", "", "")))), maxIterations);
        }

        private AgentOrchestrator agent(
                HttpClient http, JinaConfig config, AiProviderRouter aiProviders, int maxIterations
        ) {
            URI root = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            return new AgentOrchestrator(new JinaSearchTool(http, config, root.resolve("/jina")),
                    new OpenAlexTool(http, root.resolve("/works")),
                    new CrossrefTool(http, root.resolve("/crossref")),
                    new GooglePatentsTool(http, root.resolve("/patents")), aiProviders, maxIterations);
        }

        private void jina(HttpExchange exchange) throws IOException {
            jinaCalls.incrementAndGet();
            lastAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            if (jinaStatus != 200) {
                send(exchange, jinaStatus, "{\"detail\":\"fixture error\"}");
                return;
            }
            send(exchange, 200, """
                    {"code":200,"status":20000,"data":[
                      {"title":"Smartphone sensors for road accident detection",
                       "url":"https://research.example.test/jina-accident",
                       "content":"Retrieved evidence on smartphone sensor-based road accident detection.",
                       "publishedTime":"2024"}]}
                    """);
        }

        private void works(HttpExchange exchange) throws IOException {
            openAlexCalls.incrementAndGet();
            send(exchange, 200, """
                    {"results":[{"id":"https://openalex.org/W123",
                      "title":"Emergency crash detection using mobile sensors",
                      "publication_year":2023,
                      "doi":"https://doi.org/10.0000/fixture",
                      "abstract_inverted_index":{"Mobile":[0],"sensors":[1],"are":[2],"studied.":[3]}}]}
                    """);
        }

        private void crossref(HttpExchange exchange) throws IOException {
            send(exchange, 200, "{\"message\":{\"items\":[]}}");
        }

        private void patents(HttpExchange exchange) throws IOException {
            patentCalls.incrementAndGet();
            send(exchange, 200, """
                    {"results":{"cluster":[{"result":[{"patent":{
                      "publication_number":"US-FIXTURE-A1",
                      "title":"Emergency dispatch coordination system",
                      "snippet":"Retrieved patent metadata describes dispatch coordination."
                    }}]}]}}
                    """);
        }

        private void groq(HttpExchange exchange) throws IOException {
            groqCalls.incrementAndGet();
            lastGroqAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            lastGroqRequest.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String completion = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":"
                    + new com.google.gson.Gson().toJson("{\"status\":\"ok\"}") + "}}]}";
            byte[] response = completion.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        }

        @Override
        public void close() {
            server.stop(0);
            executor.shutdownNow();
        }
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, response.length);
        try (var output = exchange.getResponseBody()) {
            output.write(response);
        }
    }
}
