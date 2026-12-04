package com.patentpulse;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GooglePatentsToolTest {
    @Test
    void extractsAndDeduplicatesRealPatentRecordsFromNestedSearchResults() {
        String response = """
                {"results":{"cluster":[{"result":[
                  {"patent":{"publication_number":"US1234567A1","title":"Sensor system","snippet":"A sensor.",
                    "assignee":["Example Research Group"],"filing_date":"2022-01-03","publication_date":"2024-06-07"}},
                  {"patent":{"publication_number":"US1234567A1","title":"Sensor system","snippet":"A sensor.",
                    "assignee":["Example Research Group"],"filing_date":"2022-01-03","publication_date":"2024-06-07"}}
                ]}]}}
                """;

        var records = GooglePatentsTool.parseResults(response);

        assertEquals(1, records.size());
        assertEquals("Sensor system", records.get(0).title());
        assertEquals("https://patents.google.com/patent/US1234567A1/en", records.get(0).url());
        assertTrue(records.get(0).source().equals("Google Patents"));
        assertEquals("Example Research Group", records.get(0).organization());
        assertEquals("2022-01-03", records.get(0).filingDate());
        assertEquals("2024-06-07", records.get(0).publicationDate());
    }

    @Test
    void cachesRepeatedQueriesAndRejectsAntiBotHtmlPages() throws Exception {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/xhr", exchange -> {
            int count = calls.incrementAndGet();
            String body = count == 1
                    ? "{\"results\":{\"cluster\":[{\"result\":[{\"patent\":{\"publication_number\":\"US9999999B2\",\"title\":\"Soil sensor\",\"snippet\":\"Moisture probe.\"}}]}]}}"
                    : "<html><body>Sorry... your computer or network may be sending automated queries.</body></html>";
            byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();
        try {
            GooglePatentsTool tool = new GooglePatentsTool(java.net.http.HttpClient.newHttpClient(),
                    java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/xhr"));
            ToolResult first = tool.search("soil sensor");
            ToolResult cached = tool.search("soil sensor");
            ToolResult blocked = tool.search("different query");

            assertEquals(1, first.evidence().size());
            assertEquals(1, cached.evidence().size());
            assertEquals(2, calls.get());
            assertTrue(blocked.error() != null && blocked.error().contains("anti-bot"));
        } finally {
            server.stop(0);
        }
    }
}
