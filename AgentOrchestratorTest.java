package com.patentpulse;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentOrchestratorTest {
    private static final String IDEA =
            "An emergency response system detects road accidents using smartphone sensors and coordinates nearby ambulances, hospitals and responders.";

    @Test
    void researchIterationConfigurationHasDefaultAndEnforcedBounds() {
        assertEquals(3, AgentOrchestrator.configuredMaxIterations(Map.of()));
        assertEquals(2, AgentOrchestrator.configuredMaxIterations(Map.of("RESEARCH_MAX_ITERATIONS", "2")));
        assertTrue(assertThrows(IllegalArgumentException.class, () ->
                AgentOrchestrator.configuredMaxIterations(Map.of("RESEARCH_MAX_ITERATIONS", "6")))
                .getMessage().contains("between 1 and 5"));
    }

    @Test
    void emptySearchResultsStayEmptyAndDoNotCreateUnsupportedGaps() throws Exception {
        try (ResearchFixture fixture = new ResearchFixture(false, false)) {
            ResearchReport report = fixture.agent(1, true).research(IDEA);

            assertTrue(report.priorArt().isEmpty());
            assertTrue(report.warnings().stream().anyMatch(warning -> warning.contains("No records were retrieved")));
            assertTrue(report.gapAnalysis().isEmpty());
            assertEquals(9, report.toolExecutions().size());
            assertTrue(report.toolExecutions().stream().allMatch(tool -> tool.resultsReceived() == 0));
            assertEquals(1, report.researchIterations());
            assertEquals("Deterministic heuristics with Jina Search retrieval", report.analysisMode());
        }
    }

    @Test
    void sourceFailurePreservesOtherSourcesAndRecordsAttribution() throws Exception {
        try (ResearchFixture fixture = new ResearchFixture(true, true)) {
            ResearchReport report = fixture.agent(1, true).research(IDEA);

            assertEquals(3, report.priorArt().size());
            assertTrue(report.priorArt().stream().anyMatch(item -> item.source().equals("Jina Search")));
            assertTrue(report.priorArt().stream().anyMatch(item -> item.source().equals("Crossref")));
            assertTrue(report.priorArt().stream().anyMatch(item -> item.source().equals("Google Patents")));
            assertTrue(report.warnings().stream().anyMatch(warning -> warning.contains("OpenAlex returned HTTP 503")));
            assertEquals(2, report.toolExecutions().stream().filter(tool -> "failed".equals(tool.status())).count());
            assertEquals(3, report.gapAnalysis().get(0).evidenceReferences().size());
            assertTrue(report.gapAnalysis().get(0).evidenceReferences().stream()
                    .allMatch(reference -> reference.contains(":")));
        }
    }

    @Test
    void repeatsUsingRecordedQueriesOnlyWithinTheConfiguredBound() throws Exception {
        try (ResearchFixture fixture = new ResearchFixture(false, false)) {
            List<WorkflowEvent> events = new ArrayList<>();
            ResearchReport report = fixture.agent(2, true).research(IDEA, events::add);

            assertEquals(2, report.researchIterations());
            assertEquals(13, report.toolExecutions().size());
            assertTrue(events.stream().anyMatch(event -> "search_repeated".equals(event.action())));
            assertTrue(events.stream().anyMatch(event -> "stopped".equals(event.status())
                    && event.repeatReason().contains("iteration limit")));
            assertFalse(events.isEmpty());
            assertEquals(4, fixture.jinaCalls.get());
        }
    }

    @Test
    void missingJinaKeyIsReportedWhileOtherResearchSourcesRemainAvailable() throws Exception {
        try (ResearchFixture fixture = new ResearchFixture(true, true)) {
            ResearchReport report = fixture.agent(1, false).research(IDEA);

            assertTrue(report.warnings().stream().anyMatch(warning -> warning.contains("JINA_API_KEY is missing")));
            assertTrue(report.priorArt().stream().anyMatch(item -> item.source().equals("Google Patents")));
            assertEquals(0, fixture.jinaCalls.get());
        }
    }

    private static final class ResearchFixture implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService executor = Executors.newCachedThreadPool();
        private final boolean openAlexFails;
        private final boolean returnEvidence;
        private final AtomicInteger jinaCalls = new AtomicInteger();

        private ResearchFixture(boolean openAlexFails, boolean returnEvidence) throws IOException {
            this.openAlexFails = openAlexFails;
            this.returnEvidence = returnEvidence;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(executor);
            server.createContext("/jina", this::jina);
            server.createContext("/works", this::works);
            server.createContext("/crossref", this::crossref);
            server.createContext("/patents", this::patents);
            server.start();
        }

        private AgentOrchestrator agent(int iterations, boolean withJinaKey) {
            URI root = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            HttpClient http = HttpClient.newHttpClient();
            JinaConfig config = new JinaConfig(withJinaKey ? "test-key" : "", "");
            return new AgentOrchestrator(new JinaSearchTool(http, config, root.resolve("/jina")),
                    new OpenAlexTool(http, root.resolve("/works")),
                    new CrossrefTool(http, root.resolve("/crossref")),
                    new GooglePatentsTool(http, root.resolve("/patents")), iterations);
        }

        private void jina(HttpExchange exchange) throws IOException {
            jinaCalls.incrementAndGet();
            String body = returnEvidence
                    ? """
                      {"code":200,"status":20000,"data":[{"title":"Smartphone accident detection research",
                       "url":"https://research.example.test/accident-detection",
                       "content":"Retrieved source excerpt discusses smartphone sensors and accident detection.",
                       "publishedTime":"2024"}]}
                      """
                    : "{\"code\":200,\"status\":20000,\"data\":[]}";
            send(exchange, 200, body);
        }

        private void works(HttpExchange exchange) throws IOException {
            if (openAlexFails) {
                send(exchange, 503, "{\"error\":\"temporary fixture failure\"}");
            } else {
                send(exchange, 200, "{\"results\":[]}");
            }
        }

        private void crossref(HttpExchange exchange) throws IOException {
            if (!returnEvidence) {
                send(exchange, 200, "{\"message\":{\"items\":[]}}");
                return;
            }
            send(exchange, 200, """
                    {"message":{"items":[{"DOI":"10.1234/fixture",
                      "title":["Smartphone sensors for road accident detection research"],
                      "author":[{"given":"Test","family":"Author"}],
                      "publisher":"Fixture Research Press",
                      "URL":"https://doi.org/10.1234/fixture",
                      "abstract":"Retrieved academic evidence on smartphone sensor accident detection."}]}}
                    """);
        }

        private void patents(HttpExchange exchange) throws IOException {
            String body = returnEvidence
                    ? """
                      {"results":{"cluster":[{"result":[{"patent":{
                        "publication_number":"US-FIXTURE-A1",
                        "title":"Emergency dispatch coordination patent record",
                        "snippet":"Retrieved patent snippet describes response coordination."
                      }}]}]}}
                      """
                    : "{\"results\":{\"cluster\":[]}}";
            send(exchange, 200, body);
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
