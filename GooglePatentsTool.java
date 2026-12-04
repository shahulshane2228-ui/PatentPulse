package com.patentpulse;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

final class GooglePatentsTool {
    private static final URI API_URI = URI.create("https://patents.google.com/xhr/query");
    private static final Duration CACHE_TTL = Duration.ofMinutes(15);
    private static final Duration COOLDOWN_ON_BLOCK = Duration.ofMinutes(5);
    private static final long MIN_REQUEST_INTERVAL_MS = 350L;
    private final HttpClient http;
    private final URI endpoint;
    private final Map<String, CachedResult> cache = new ConcurrentHashMap<>();
    private volatile long lastRequestAtMs = 0L;
    private volatile long blockedUntilMs = 0L;

    GooglePatentsTool(HttpClient http) {
        this(http, API_URI);
    }

    GooglePatentsTool(HttpClient http, URI endpoint) {
        this.http = Objects.requireNonNull(http);
        this.endpoint = Objects.requireNonNull(endpoint);
    }

    ToolResult search(String query) {
        if (query == null || query.isBlank()) {
            return ToolResult.failure("Google Patents", "Google Patents requires a non-empty search query.");
        }
        String normalized = query.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        CachedResult cached = cache.get(normalized);
        long now = System.currentTimeMillis();
        if (cached != null && now < cached.expiresAtMs()) {
            return cached.result();
        }
        if (endpoint.equals(API_URI) && now < blockedUntilMs) {
            return ToolResult.failure("Google Patents",
                    "Google Patents is temporarily rate-limited; skipping request during cooldown.");
        }
        try {
            throttleIfNeeded();
            String xhrQuery = URLEncoder.encode("q=" + query + "&num=10", StandardCharsets.UTF_8);
            URI uri = URI.create(endpoint + "?url=" + xhrQuery + "&exp=");
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(25))
                    .header("User-Agent", "Mozilla/5.0 PatentPulse/1.0")
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() >= 200 && response.statusCode() < 300) {
                        String body = response.body();
                        if (looksLikeAntiBotHtml(body)) {
                            blockedUntilMs = System.currentTimeMillis() + COOLDOWN_ON_BLOCK.toMillis();
                            return ToolResult.failure("Google Patents",
                                    "Google Patents blocked automated access (anti-bot response); patent retrieval unavailable.");
                        }
                        ToolResult success = ToolResult.success("Google Patents", parseResults(body));
                        cache.put(normalized, new CachedResult(success, System.currentTimeMillis() + CACHE_TTL.toMillis()));
                        return success;
                    }
                    if (isRetryable(response.statusCode()) && attempt < 2) {
                        Thread.sleep(300L * attempt);
                        continue;
                    }
                    if (response.statusCode() == 429 || response.statusCode() == 503) {
                        blockedUntilMs = System.currentTimeMillis() + COOLDOWN_ON_BLOCK.toMillis();
                    }
                    return ToolResult.failure("Google Patents",
                            "Google Patents returned HTTP " + response.statusCode() + ".");
                } catch (java.net.http.HttpTimeoutException exception) {
                    if (attempt < 2) {
                        Thread.sleep(300L * attempt);
                        continue;
                    }
                    return ToolResult.failure("Google Patents", "Google Patents request timed out.");
                }
            }
        } catch (IOException exception) {
            return ToolResult.failure("Google Patents", "Google Patents request failed. Check network connectivity.");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return ToolResult.failure("Google Patents", "Google Patents request was interrupted.");
        } catch (RuntimeException exception) {
            return ToolResult.failure("Google Patents", "Google Patents returned data that could not be parsed.");
        }
        return ToolResult.failure("Google Patents", "Google Patents request failed after retries.");
    }

    private synchronized void throttleIfNeeded() throws InterruptedException {
        if (!endpoint.equals(API_URI)) {
            return;
        }
        long elapsed = System.currentTimeMillis() - lastRequestAtMs;
        if (elapsed < MIN_REQUEST_INTERVAL_MS) {
            Thread.sleep(MIN_REQUEST_INTERVAL_MS - elapsed);
        }
        lastRequestAtMs = System.currentTimeMillis();
    }

    private static boolean looksLikeAntiBotHtml(String body) {
        if (body == null) {
            return false;
        }
        String lower = body.toLowerCase(Locale.ROOT);
        return lower.contains("<html") && (lower.contains("automated queries") || lower.contains("captcha")
                || lower.contains("unusual traffic"));
    }

    private record CachedResult(ToolResult result, long expiresAtMs) {}

    static List<EvidenceItem> parseResults(String json) {
        JsonElement root = JsonParser.parseString(json);
        Map<String, EvidenceItem> results = new LinkedHashMap<>();
        collectPatentRecords(root, results);
        return new ArrayList<>(results.values());
    }

    private static void collectPatentRecords(JsonElement element, Map<String, EvidenceItem> results) {
        if (element == null || element.isJsonNull()) {
            return;
        }
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (JsonElement child : array) {
                collectPatentRecords(child, results);
            }
            return;
        }
        if (!element.isJsonObject()) {
            return;
        }
        JsonObject object = element.getAsJsonObject();
        String publicationNumber = stringValue(object, "publication_number");
        String title = stringValue(object, "title");
        if (!publicationNumber.isBlank() && !title.isBlank()) {
            String description = stringValue(object, "snippet");
            String priorityDate = stringValue(object, "priority_date");
            String filingDate = stringValue(object, "filing_date");
            String publicationDate = stringValue(object, "publication_date");
            String year = publicationDate.length() >= 4 ? publicationDate.substring(0, 4)
                    : priorityDate.length() >= 4 ? priorityDate.substring(0, 4) : "";
            String url = "https://patents.google.com/patent/" + publicationNumber + "/en";
            results.putIfAbsent(publicationNumber, new EvidenceItem(
                    publicationNumber, title, "Google Patents", url, year, description,
                    "Patent", stringOrArray(object, "assignee"), "", List.of(), "",
                    publicationDate, filingDate));
        }
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            collectPatentRecords(entry.getValue(), results);
        }
    }

    private static String stringValue(JsonObject object, String property) {
        return object.has(property) && !object.get(property).isJsonNull() && object.get(property).isJsonPrimitive()
                ? object.get(property).getAsString() : "";
    }

    private static String stringOrArray(JsonObject object, String property) {
        if (!object.has(property) || object.get(property).isJsonNull()) return "";
        JsonElement value = object.get(property);
        if (value.isJsonPrimitive()) return value.getAsString();
        if (value.isJsonArray()) {
            List<String> values = new ArrayList<>();
            for (JsonElement element : value.getAsJsonArray()) {
                if (element.isJsonPrimitive()) {
                    values.add(element.getAsString());
                } else if (element.isJsonObject()) {
                    String name = stringValue(element.getAsJsonObject(), "name");
                    if (!name.isBlank()) values.add(name);
                }
            }
            return String.join(", ", values);
        }
        if (value.isJsonObject()) {
            JsonObject nested = value.getAsJsonObject();
            return firstNonBlank(stringValue(nested, "name"), stringValue(nested, "display_name"));
        }
        return "";
    }

    private static String firstNonBlank(String first, String second) {
        return first.isBlank() ? second : first;
    }

    private static boolean isRetryable(int status) {
        return status == 429 || status == 500 || status == 502 || status == 503 || status == 504;
    }
}
