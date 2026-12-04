package com.patentpulse;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class JinaSearchTool implements RetrievalProvider {
    static final URI SEARCH_ENDPOINT = URI.create("https://s.jina.ai/");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(35);
    private static final String HEALTH_QUERY = "PatentPulse API connectivity check";

    private final HttpClient http;
    private final JinaConfig config;
    private final URI endpoint;

    JinaSearchTool(HttpClient http, JinaConfig config) {
        this(http, config, SEARCH_ENDPOINT);
    }

    JinaSearchTool(HttpClient http, JinaConfig config, URI endpoint) {
        this.http = Objects.requireNonNull(http);
        this.config = Objects.requireNonNull(config);
        this.endpoint = Objects.requireNonNull(endpoint);
    }

    @Override
    public String name() {
        return "Jina Search";
    }

    @Override
    public boolean configured() {
        return config.configured();
    }

    @Override
    public ProviderStatus checkProviderAvailability() {
        JinaStatus status = checkAvailability();
        return new ProviderStatus(name(), status.configured(), status.available(), status.message());
    }

    @Override
    public ToolResult search(String query) {
        if (!config.configurationError().isBlank()) {
            return ToolResult.failure("Jina Search", config.configurationError());
        }
        if (!config.configured()) {
            return ToolResult.failure("Jina Search",
                    "JINA_API_KEY is missing. Add it to the root .env file or environment and restart PatentPulse.");
        }
        if (query == null || query.isBlank()) {
            return ToolResult.failure("Jina Search", "Jina Search requires a non-empty query.");
        }

        URI uri = URI.create(endpoint + "?q=" + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + config.apiKey())
                .header("Accept", "application/json")
                .header("User-Agent", "PatentPulse/1.0")
                .GET()
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return ToolResult.failure("Jina Search", errorForStatus(response.statusCode()));
            }
            return ToolResult.success("Jina Search", parseResults(response.body()));
        } catch (ConnectException exception) {
            return ToolResult.failure("Jina Search", "Cannot connect to Jina Search. Check network connectivity.");
        } catch (java.net.http.HttpTimeoutException exception) {
            return ToolResult.failure("Jina Search", "Jina Search request timed out. Retry after the service recovers.");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return ToolResult.failure("Jina Search", "Jina Search request was interrupted.");
        } catch (IOException exception) {
            return ToolResult.failure("Jina Search", "Jina Search request failed. Check network connectivity.");
        } catch (RuntimeException exception) {
            return ToolResult.failure("Jina Search", "Jina Search returned a malformed response.");
        }
    }

    JinaStatus checkAvailability() {
        if (!config.configurationError().isBlank()) {
            return new JinaStatus(false, false, config.configurationError());
        }
        if (!config.configured()) {
            return new JinaStatus(false, false,
                    "JINA_API_KEY is missing. Add it to the root .env file or environment and restart PatentPulse.");
        }
        ToolResult result = search(HEALTH_QUERY);
        if (result.error() != null) {
            return new JinaStatus(true, false, result.error());
        }
        return new JinaStatus(true, true, "Jina Search API is reachable.");
    }

    static List<EvidenceItem> parseResults(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (!root.has("data") || !root.get("data").isJsonArray()) {
            throw new IllegalArgumentException("Jina Search response did not contain a data array.");
        }
        JsonArray results = root.getAsJsonArray("data");
        List<EvidenceItem> evidence = new ArrayList<>();
        for (JsonElement element : results) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject item = element.getAsJsonObject();
            String title = stringValue(item, "title");
            String url = stringValue(item, "url");
            if (title.isBlank() || !isHttpUrl(url)) {
                continue;
            }
            String content = stringValue(item, "content");
            if (content.isBlank()) {
                content = stringValue(item, "description");
            }
            if (content.length() > 1600) {
                content = content.substring(0, 1600);
            }
            evidence.add(new EvidenceItem(url, title, "Jina Search", url,
                    stringValue(item, "publishedTime"), content,
                    "Institutional or technical source", "", ""));
        }
        return List.copyOf(evidence);
    }

    private static String errorForStatus(int status) {
        if (status == 401 || status == 403) {
            return "Jina rejected JINA_API_KEY (HTTP " + status
                    + "). Verify the key in the root .env file and restart PatentPulse.";
        }
        if (status == 429) {
            return "Jina Search rate limit reached (HTTP 429). Wait before retrying; no results were assumed.";
        }
        return "Jina Search returned HTTP " + status + ". No results were assumed.";
    }

    private static boolean isHttpUrl(String value) {
        try {
            URI uri = URI.create(value);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static String stringValue(JsonObject object, String property) {
        return object.has(property) && object.get(property).isJsonPrimitive()
                && object.getAsJsonPrimitive(property).isString()
                ? object.get(property).getAsString() : "";
    }
}

record JinaStatus(boolean configured, boolean available, String message) {}
