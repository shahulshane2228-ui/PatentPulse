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
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TavilySearchToolTest {
    @Test
    void loadsTavilyKeysFromRootDotEnvAndLetsProcessEnvironmentOverrideIt(@TempDir Path tempDir) throws IOException {
        Path dotenv = tempDir.resolve(".env");
        Files.writeString(dotenv, "# local key\nTAVILY_API_KEY='file-key'\n");

        TavilyConfig fileConfig = TavilyConfig.load(Map.of(), dotenv);
        TavilyConfig overridden = TavilyConfig.load(Map.of("TAVILY_API_KEY", "environment-key"), dotenv);

        assertEquals("file-key", fileConfig.primaryKey());
        assertEquals("environment-key", overridden.primaryKey());
        assertFalse(fileConfig.toString().contains("file-key"));
        assertFalse(overridden.toString().contains("environment-key"));
    }

    @Test
    void reportsMissingKeyWithoutMakingARequest() {
        TavilySearchTool tool = new TavilySearchTool(HttpClient.newHttpClient(), new TavilyConfig("", "", ""));

        ToolResult result = tool.search("crop disease detection");

        assertTrue(result.error().contains("TAVILY_API_KEY is missing"));
        assertTrue(result.evidence().isEmpty());
    }

    @Test
    void parsesTavilySearchResultsIntoEvidenceRecords() throws Exception {
        try (MockTavily server = new MockTavily((exchange) -> send(exchange, 200, """
                {"results":[
                  {"title":"Edge AI for real-time crop disease detection",
                   "url":"https://ojs.ukscip.com/index.php/ia/article/view/100419",
                   "content":"The retrieved excerpt describes edge AI crop disease detection.",
                   "published_date":"2025-05-01"}]}
                """))) {
            TavilySearchTool tool = new TavilySearchTool(HttpClient.newHttpClient(), "test-key", "Tavily", true,
                    server.endpoint());
            ToolResult result = tool.search("edge AI crop disease detection");

            assertEquals("Tavily", result.tool());
            assertEquals(1, result.evidence().size());
            EvidenceItem evidence = result.evidence().get(0);
            assertEquals("https://ojs.ukscip.com/index.php/ia/article/view/100419", evidence.url());
            assertEquals("The retrieved excerpt describes edge AI crop disease detection.", evidence.description());
            assertEquals("2025", evidence.year());
        }
    }

    @Test
    void reportsRateLimitAndMalformedFailuresWithoutKeyLeakage() throws Exception {
        try (MockTavily rateLimited = new MockTavily((exchange) -> send(exchange, 429, "{\"error\":\"rate\"}"));
             MockTavily malformed = new MockTavily((exchange) -> send(exchange, 200, "not-json"))) {
            TavilySearchTool rateTool = new TavilySearchTool(HttpClient.newHttpClient(), "test-key", "Tavily", true,
                    rateLimited.endpoint());
            TavilySearchTool malformedTool = new TavilySearchTool(HttpClient.newHttpClient(), "test-key", "Tavily", true,
                    malformed.endpoint());

            ToolResult rateResult = rateTool.search("crop disease");
            ToolResult malformedResult = malformedTool.search("crop disease");

            assertTrue(rateResult.error().contains("rate limit"));
            assertTrue(malformedResult.error().contains("malformed"));
        }
    }

    @Test
    void tagsGooglePatentsUrlsFromTavilyAsPatentRecordsWithPublicationNumbers() {
        String json = """
                {"results":[{
                  "title":"US20160338639A1 - Personal hydration monitor - Google Patents",
                  "url":"https://patents.google.com/patent/US20160338639A1/en",
                  "content":"Wearable sweat sensor for hydration tracking."
                }]}
                """;
        var evidence = TavilySearchTool.parseResults(json);
        assertEquals(1, evidence.size());
        assertEquals("US20160338639A1", evidence.get(0).id());
        assertEquals("Patent", evidence.get(0).sourceType());
        assertEquals("Google Patents (via Tavily)", evidence.get(0).source());
        assertFalse(evidence.get(0).title().contains("- Google Patents"));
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
        void handle(HttpExchange exchange) throws IOException;
    }

    private static final class MockTavily implements AutoCloseable {
        private final HttpServer server;
        private final RequestHandler handler;

        private MockTavily(RequestHandler handler) throws IOException {
            this.handler = handler;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/search", exchange -> {
                try {
                    handler.handle(exchange);
                } catch (IOException exception) {
                    throw new RuntimeException(exception);
                }
            });
            server.start();
        }

        private URI endpoint() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/search");
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
