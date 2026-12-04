package com.patentpulse;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Tavily web search. Each instance owns exactly one key so the router can use
 * the backup key only after a genuine primary failure.
 */
final class TavilySearchTool implements RetrievalProvider {
    static final URI SEARCH_ENDPOINT = URI.create("https://api.tavily.com/search");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration AVAILABILITY_CACHE = Duration.ofMinutes(10);
    private static final String HEALTH_QUERY = "PatentPulse API connectivity check";

    private final HttpClient http;
    private final URI endpoint;
    private final String apiKey;
    private final String providerName;
    private final boolean primaryKey;
    private volatile Instant availabilityCheckedAt;
    private volatile ProviderStatus cachedAvailability;

    TavilySearchTool(HttpClient http, TavilyConfig config) {
        this(http, config.primaryKey(), "Tavily", true, SEARCH_ENDPOINT);
    }

    TavilySearchTool(HttpClient http, TavilyConfig config, boolean useSecondaryKey) {
        this(http,
                useSecondaryKey ? config.secondaryKey() : config.primaryKey(),
                useSecondaryKey ? "Tavily Backup" : "Tavily",
                !useSecondaryKey,
                SEARCH_ENDPOINT);
    }

    TavilySearchTool(HttpClient http, String apiKey, String providerName, boolean primaryKey, URI endpoint) {
        this.http = Objects.requireNonNull(http);
        this.endpoint = Objects.requireNonNull(endpoint);
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.providerName = providerName;
        this.primaryKey = primaryKey;
    }

    @Override
    public String name() {
        return providerName;
    }

    @Override
    public boolean configured() {
        return !apiKey.isBlank();
    }

    @Override
    public ToolResult search(String query) {
        return search(query, 6);
    }

    ToolResult search(String query, int maxResults) {
        if (!configured()) {
            return ToolResult.failure(providerName,
                    "TAVILY_API_KEY is missing. Add it to the root .env file or environment and restart PatentPulse.");
        }
        if (query == null || query.isBlank()) {
            return ToolResult.failure(providerName, providerName + " requires a non-empty query.");
        }

        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("query", query.trim());
        requestBody.addProperty("search_depth", "basic");
        requestBody.addProperty("max_results", Math.max(1, Math.min(10, maxResults)));
        requestBody.addProperty("include_answer", false);
        requestBody.addProperty("include_raw_content", false);

        for (int attempt = 1; attempt <= 2; attempt++) {
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                    .build();
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return ToolResult.success(providerName, parseResults(response.body()));
                }
                if (isRetryable(status) && attempt < 2) {
                    Thread.sleep(300L * attempt);
                    continue;
                }
                return ToolResult.failure(providerName, errorForStatus(status, response.body()));
            } catch (java.net.http.HttpTimeoutException exception) {
                if (attempt < 2) {
                    continue;
                }
                return ToolResult.failure(providerName, providerName + " request timed out.");
            } catch (ConnectException exception) {
                return ToolResult.failure(providerName, "Cannot connect to " + providerName + ".");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return ToolResult.failure(providerName, providerName + " request was interrupted.");
            } catch (IOException exception) {
                return ToolResult.failure(providerName, providerName + " request failed. Check network connectivity.");
            } catch (RuntimeException exception) {
                return ToolResult.failure(providerName, providerName + " returned a malformed response.");
            }
        }
        return ToolResult.failure(providerName, providerName + " request failed after retries.");
    }

    @Override
    public ProviderStatus checkProviderAvailability() {
        if (!configured()) {
            return new ProviderStatus(providerName, false, false,
                    "TAVILY_API_KEY is missing. Add it to the root .env file or environment and restart PatentPulse.",
                    false, !primaryKey);
        }
        Instant checkedAt = availabilityCheckedAt;
        if (checkedAt != null && checkedAt.plus(AVAILABILITY_CACHE).isAfter(Instant.now())) {
            return cachedAvailability;
        }
        ToolResult result = search(HEALTH_QUERY, 1);
        ProviderStatus status = result.error() == null
                ? new ProviderStatus(providerName, true, true, providerName + " API is reachable.",
                        primaryKey, !primaryKey)
                : new ProviderStatus(providerName, true, false, result.error(), primaryKey, !primaryKey);
        cachedAvailability = status;
        availabilityCheckedAt = Instant.now();
        return status;
    }

    static List<EvidenceItem> parseResults(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (!root.has("results") || !root.get("results").isJsonArray()) {
            throw new IllegalArgumentException("Tavily response did not contain a results array.");
        }
        JsonArray results = root.getAsJsonArray("results");
        List<EvidenceItem> evidence = new ArrayList<>();
        for (JsonElement element : results) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject item = element.getAsJsonObject();
            String title = stringValue(item, "title").trim();
            String url = stringValue(item, "url").trim();
            if (title.isBlank() || !isHttpUrl(url)) {
                continue;
            }
            String content = stringValue(item, "content").trim();
            if (content.isBlank()) {
                content = stringValue(item, "raw_content").trim();
            }
            if (content.length() > 1600) {
                content = content.substring(0, 1600);
            }
            String published = stringValue(item, "published_date").trim();
            String year = published.length() >= 4 ? published.substring(0, 4) : "";
            String patentNumber = extractGooglePatentNumber(url);
            boolean isPatent = !patentNumber.isBlank();
            String sourceType = isPatent ? "Patent" : "Web source";
            String sourceName = isPatent ? "Google Patents (via Tavily)" : "Tavily";
            String cleanedTitle = isPatent
                    ? title.replaceFirst("\\s*-\\s*Google Patents\\s*$", "").trim()
                    : title;
            evidence.add(new EvidenceItem(
                    isPatent ? patentNumber : url,
                    ResearchText.cleanText(cleanedTitle),
                    sourceName,
                    url,
                    year,
                    ResearchText.compact(content, 1600),
                    sourceType,
                    hostOf(url),
                    "",
                    List.of(),
                    "",
                    published,
                    ""));
        }
        return List.copyOf(evidence);
    }

    private String errorForStatus(int status, String body) {
        String classification = switch (status) {
            case 401, 403 -> "authentication failed; verify the Tavily API key";
            case 429, 432 -> "rate limit or quota exceeded";
            case 400 -> "request rejected";
            default -> status >= 500 ? "Tavily service error" : "request rejected";
        };
        String safeBody = redact(body);
        return providerName + " " + classification + " (HTTP " + status + ")"
                + (safeBody.isBlank() ? "." : ": " + safeBody);
    }

    private String redact(String body) {
        String safe = body == null ? "" : body;
        if (!apiKey.isBlank()) {
            safe = safe.replace(apiKey, "[redacted]");
        }
        safe = safe.replaceAll("(?i)tvly-[A-Za-z0-9_-]{8,}", "[redacted]")
                .replaceAll("(?i)bearer\\s+\\S+", "Bearer [redacted]")
                .replaceAll("[\\r\\n\\t]+", " ")
                .trim();
        return safe.length() > 240 ? safe.substring(0, 240) : safe;
    }

    private static boolean isRetryable(int status) {
        return status == 429 || status == 432 || status == 500 || status == 502
                || status == 503 || status == 504;
    }

    private static String extractGooglePatentNumber(String url) {
        if (url == null) {
            return "";
        }
        var matcher = java.util.regex.Pattern
                .compile("(?i)patents\\.google\\.com/patent/([A-Z]{2}[0-9A-Z]+)")
                .matcher(url);
        return matcher.find() ? matcher.group(1).toUpperCase(java.util.Locale.ROOT) : "";
    }

    private static String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? "" : host;
        } catch (IllegalArgumentException exception) {
            return "";
        }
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
