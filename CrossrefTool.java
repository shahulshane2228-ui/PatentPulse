package com.patentpulse;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jsoup.Jsoup;

import java.io.IOException;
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

final class CrossrefTool {
    private static final URI API_URI = URI.create("https://api.crossref.org/works");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private final HttpClient http;
    private final URI endpoint;

    CrossrefTool(HttpClient http) {
        this(http, API_URI);
    }

    CrossrefTool(HttpClient http, URI endpoint) {
        this.http = Objects.requireNonNull(http);
        this.endpoint = Objects.requireNonNull(endpoint);
    }

    ToolResult search(String query) {
        if (query == null || query.isBlank()) {
            return ToolResult.failure("Crossref", "Crossref requires a non-empty search query.");
        }
        String selection = "DOI,title,author,publisher,URL,abstract,published,published-print,published-online";
        URI uri = URI.create(endpoint + "?query.bibliographic="
                + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8)
                + "&rows=5&select=" + selection);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("User-Agent", "PatentPulse/1.0 (academic metadata retrieval)")
                .GET()
                .build();
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    return ToolResult.success("Crossref", parseWorks(response.body()));
                }
                if (isRetryable(response.statusCode()) && attempt < 2) {
                    Thread.sleep(250L);
                    continue;
                }
                return ToolResult.failure("Crossref",
                        "Crossref returned HTTP " + response.statusCode() + ".");
            } catch (java.net.http.HttpTimeoutException exception) {
                if (attempt < 2) {
                    try {
                        Thread.sleep(250L);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return ToolResult.failure("Crossref", "Crossref request was interrupted.");
                    }
                    continue;
                }
                return ToolResult.failure("Crossref", "Crossref request timed out.");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return ToolResult.failure("Crossref", "Crossref request was interrupted.");
            } catch (IOException exception) {
                return ToolResult.failure("Crossref", "Crossref request failed. Check network connectivity.");
            } catch (RuntimeException exception) {
                return ToolResult.failure("Crossref", "Crossref returned data that could not be parsed.");
            }
        }
        return ToolResult.failure("Crossref", "Crossref request failed after retries.");
    }

    static List<EvidenceItem> parseWorks(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonObject message = root.has("message") && root.get("message").isJsonObject()
                ? root.getAsJsonObject("message") : null;
        JsonArray items = message != null && message.has("items") && message.get("items").isJsonArray()
                ? message.getAsJsonArray("items") : null;
        if (items == null) {
            throw new IllegalArgumentException("Crossref response did not contain message.items.");
        }
        List<EvidenceItem> evidence = new ArrayList<>();
        for (JsonElement element : items) {
            if (!element.isJsonObject()) continue;
            JsonObject item = element.getAsJsonObject();
            String title = firstString(item, "title");
            if (title.isBlank()) continue;
            String doi = stringValue(item, "DOI");
            String url = stringValue(item, "URL");
            if (!isHttpUrl(url)) {
                url = doi.isBlank() ? "" : "https://doi.org/" + doi;
            }
            if (url.isBlank()) continue;
            String publicationDate = publicationDate(item);
            String year = publicationDate.length() >= 4 ? publicationDate.substring(0, 4) : "";
            String abstractText = stringValue(item, "abstract");
            if (!abstractText.isBlank()) {
                abstractText = ResearchText.compact(Jsoup.parse(abstractText).text(), 1600);
            }
            evidence.add(new EvidenceItem(
                    doi.isBlank() ? url : doi,
                    ResearchText.cleanText(title),
                    "Crossref",
                    url,
                    year,
                    abstractText,
                    "Research paper",
                    stringValue(item, "publisher"),
                    "",
                    authors(item.getAsJsonArray("author")),
                    doi,
                    publicationDate,
                    ""));
        }
        return List.copyOf(evidence);
    }

    private static boolean isRetryable(int status) {
        return status == 429 || status == 500 || status == 502 || status == 503 || status == 504;
    }

    private static List<String> authors(JsonArray authors) {
        if (authors == null) return List.of();
        List<String> names = new ArrayList<>();
        for (JsonElement element : authors) {
            if (!element.isJsonObject()) continue;
            JsonObject author = element.getAsJsonObject();
            String name = (stringValue(author, "given") + " " + stringValue(author, "family")).trim();
            if (name.isBlank()) name = stringValue(author, "name");
            if (!name.isBlank()) names.add(name);
            if (names.size() == 8) break;
        }
        return List.copyOf(names);
    }

    private static String publicationDate(JsonObject item) {
        for (String field : List.of("published-print", "published-online", "published")) {
            if (!item.has(field) || !item.get(field).isJsonObject()) continue;
            JsonObject date = item.getAsJsonObject(field);
            if (!date.has("date-parts") || !date.get("date-parts").isJsonArray()) continue;
            JsonArray parts = date.getAsJsonArray("date-parts");
            if (parts.isEmpty() || !parts.get(0).isJsonArray()) continue;
            JsonArray dateParts = parts.get(0).getAsJsonArray();
            List<String> values = new ArrayList<>();
            for (JsonElement part : dateParts) {
                if (part.isJsonPrimitive()) values.add(part.getAsString());
            }
            if (!values.isEmpty()) return String.join("-", values);
        }
        return "";
    }

    private static String firstString(JsonObject object, String property) {
        if (!object.has(property) || !object.get(property).isJsonArray()) return "";
        JsonArray values = object.getAsJsonArray(property);
        return values.isEmpty() || !values.get(0).isJsonPrimitive() ? "" : values.get(0).getAsString();
    }

    private static String stringValue(JsonObject object, String property) {
        return object.has(property) && object.get(property).isJsonPrimitive()
                ? object.get(property).getAsString() : "";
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
}
