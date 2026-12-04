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
import java.util.List;
import java.util.Objects;

final class OpenAlexTool {
    private static final URI API_URI = URI.create("https://api.openalex.org/works");
    private final HttpClient http;
    private final URI endpoint;

    OpenAlexTool(HttpClient http) {
        this(http, API_URI);
    }

    OpenAlexTool(HttpClient http, URI endpoint) {
        this.http = Objects.requireNonNull(http);
        this.endpoint = Objects.requireNonNull(endpoint);
    }

    ToolResult search(String query) {
        try {
            String encodedQuery = URLEncoder.encode(query, StandardCharsets.UTF_8);
            URI uri = URI.create(endpoint + "?search=" + encodedQuery
                    + "&per-page=5&select=id,title,publication_year,publication_date,authorships,primary_location,doi,abstract_inverted_index");
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "PatentPulse/1.0 (research discovery)")
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return ToolResult.failure("OpenAlex", "OpenAlex returned HTTP " + response.statusCode() + ".");
            }
            return ToolResult.success("OpenAlex", parseWorks(response.body()));
        } catch (IOException exception) {
            return ToolResult.failure("OpenAlex", "OpenAlex request failed: " + exception.getMessage());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return ToolResult.failure("OpenAlex", "OpenAlex request was interrupted.");
        } catch (RuntimeException exception) {
            return ToolResult.failure("OpenAlex", "OpenAlex returned data that could not be parsed.");
        }
    }

    static List<EvidenceItem> parseWorks(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonArray results = root.getAsJsonArray("results");
        List<EvidenceItem> evidence = new ArrayList<>();
        if (results == null) {
            return evidence;
        }
        for (JsonElement element : results) {
            JsonObject work = element.getAsJsonObject();
            String title = stringValue(work, "title");
            if (title.isBlank()) {
                continue;
            }
            String id = stringValue(work, "id");
            String doi = stringValue(work, "doi");
            String url = doi.isBlank() ? landingPage(work) : doi;
            String year = work.has("publication_year") && !work.get("publication_year").isJsonNull()
                    ? work.get("publication_year").getAsString() : "";
            String publicationDate = stringValue(work, "publication_date");
            List<String> authors = authors(work.getAsJsonArray("authorships"));
            String organization = primaryLocationName(work);
            String abstractText = reconstructAbstract(work.getAsJsonObject("abstract_inverted_index"));
            evidence.add(new EvidenceItem(id, title, "OpenAlex", url, year, abstractText,
                    "Research paper", organization, "", authors, doi, publicationDate, ""));
        }
        return evidence;
    }

    static String reconstructAbstract(JsonObject invertedIndex) {
        if (invertedIndex == null || invertedIndex.size() == 0) {
            return "";
        }
        List<String> words = new ArrayList<>();
        for (var entry : invertedIndex.entrySet()) {
            JsonArray positions = entry.getValue().getAsJsonArray();
            for (JsonElement position : positions) {
                int index = position.getAsInt();
                while (words.size() <= index) {
                    words.add("");
                }
                words.set(index, entry.getKey());
            }
        }
        return String.join(" ", words).trim();
    }

    private static String landingPage(JsonObject work) {
        if (work.has("primary_location") && work.get("primary_location").isJsonObject()) {
            JsonObject location = work.getAsJsonObject("primary_location");
            if (location.has("landing_page_url") && !location.get("landing_page_url").isJsonNull()) {
                return location.get("landing_page_url").getAsString();
            }
        }
        return stringValue(work, "id");
    }

    private static String primaryLocationName(JsonObject work) {
        if (!work.has("primary_location") || !work.get("primary_location").isJsonObject()) {
            return "";
        }
        JsonObject location = work.getAsJsonObject("primary_location");
        if (!location.has("source") || !location.get("source").isJsonObject()) {
            return "";
        }
        return stringValue(location.getAsJsonObject("source"), "display_name");
    }

    private static List<String> authors(JsonArray authorships) {
        if (authorships == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (JsonElement element : authorships) {
            if (!element.isJsonObject()) continue;
            JsonObject authorship = element.getAsJsonObject();
            if (!authorship.has("author") || !authorship.get("author").isJsonObject()) continue;
            String name = stringValue(authorship.getAsJsonObject("author"), "display_name");
            if (!name.isBlank()) names.add(name);
            if (names.size() == 8) break;
        }
        return List.copyOf(names);
    }

    private static String stringValue(JsonObject object, String property) {
        return object.has(property) && !object.get(property).isJsonNull()
                ? object.get(property).getAsString() : "";
    }
}
