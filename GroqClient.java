package com.patentpulse;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;

final class GroqClient extends GeminiClient {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(45);
    private static final int MAX_ATTEMPTS = 2;
    private final HttpClient http;
    private final GroqConfig groqConfig;
    private final URI endpoint;
    private final Duration requestTimeout;

    GroqClient(HttpClient http, GroqConfig config) {
        this(http, config, URI.create(GroqConfig.BASE_URL + "/chat/completions"), REQUEST_TIMEOUT);
    }

    GroqClient(HttpClient http, GroqConfig config, URI endpoint) {
        this(http, config, endpoint, REQUEST_TIMEOUT);
    }

    GroqClient(HttpClient http, GroqConfig config, URI endpoint, Duration requestTimeout) {
        super(http, new GeminiConfig("", "", "", ""));
        this.http = Objects.requireNonNull(http);
        this.groqConfig = Objects.requireNonNull(config);
        this.endpoint = Objects.requireNonNull(endpoint);
        this.requestTimeout = Objects.requireNonNull(requestTimeout);
    }

    @Override
    boolean configured() {
        return groqConfig.configured();
    }

    @Override
    String providerName() {
        return "Groq";
    }

    @Override
    ProviderStatus checkProviderAvailability() {
        if (!groqConfig.configurationError().isBlank()) {
            return new ProviderStatus(providerName(), false, false, groqConfig.configurationError());
        }
        GeminiStatus status = checkAvailability();
        return new ProviderStatus(providerName(), configured(), status.available(), status.message());
    }

    @Override
    String generateJson(String prompt, String purpose) throws IOException, InterruptedException {
        return generateJson(prompt, purpose, 0.2);
    }

    @Override
    String generateJson(String prompt, String purpose, double temperature) throws IOException, InterruptedException {
        if (!configured()) {
            throw new IOException("GROQ_API_KEY (or groq.api.key) is missing.");
        }

        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", groqConfig.model());
        JsonObject userMessage = new JsonObject();
        userMessage.addProperty("role", "user");
        userMessage.add("content", new JsonPrimitive(prompt));
        JsonArray messages = new JsonArray();
        messages.add(userMessage);
        requestBody.add("messages", messages);
        requestBody.addProperty("temperature", temperature);
        requestBody.addProperty("max_tokens", 4096);
        JsonObject responseFormat = new JsonObject();
        responseFormat.addProperty("type", "json_object");
        requestBody.add("response_format", responseFormat);

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(requestTimeout)
                    .header("Authorization", "Bearer " + groqConfig.apiKey())
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                    .build();
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return parseResponse(response.body(), purpose);
                }
                if (isTransientServerError(status) && attempt < MAX_ATTEMPTS) {
                    Thread.sleep(250L * attempt);
                    continue;
                }
                throw new IOException(formatHttpError(status, response.body(), purpose));
            } catch (java.net.http.HttpTimeoutException exception) {
                if (attempt < MAX_ATTEMPTS) {
                    continue;
                }
                throw new IOException("Groq request timed out while performing " + purpose + ".");
            } catch (ConnectException exception) {
                throw new IOException("Cannot connect to Groq while performing " + purpose + ".");
            }
        }
        throw new IOException("Groq request failed after retries for " + purpose + ".");
    }

    private String parseResponse(String body, String purpose) throws IOException {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonArray choices = root.has("choices") && root.get("choices").isJsonArray()
                    ? root.getAsJsonArray("choices") : null;
            if (choices == null || choices.isEmpty() || !choices.get(0).isJsonObject()) {
                throw new IOException("Groq returned no chat completion choices for " + purpose + ".");
            }
            JsonObject choice = choices.get(0).getAsJsonObject();
            if (!choice.has("message") || !choice.get("message").isJsonObject()) {
                throw new IOException("Groq returned a malformed chat completion for " + purpose + ".");
            }
            JsonObject message = choice.getAsJsonObject("message");
            if (!message.has("content") || !message.get("content").isJsonPrimitive()
                    || !message.getAsJsonPrimitive("content").isString()) {
                throw new IOException("Groq returned a non-text response for " + purpose + ".");
            }
            String content = message.get("content").getAsString().trim();
            if (content.isBlank()) {
                throw new IOException("Groq returned an empty text response for " + purpose + ".");
            }
            if (content.startsWith("```")) {
                content = content.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
            }
            return content;
        } catch (JsonParseException | IllegalStateException exception) {
            throw new IOException("Groq returned a malformed JSON response for " + purpose + ".");
        }
    }

    private String formatHttpError(int status, String body, String purpose) {
        String message = "";
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            if (root.has("error") && root.get("error").isJsonObject()) {
                JsonObject error = root.getAsJsonObject("error");
                if (error.has("message") && error.get("message").isJsonPrimitive()) {
                    message = error.get("message").getAsString();
                }
            }
        } catch (JsonParseException | IllegalStateException ignored) {
            // Report the status only when the error payload is not structured JSON.
        }
        String classification = switch (status) {
            case 401, 403 -> "authentication failed; verify the Groq API key and account permissions";
            case 404 -> "endpoint or configured model '" + groqConfig.model() + "' was not found";
            case 429 -> "rate limit or quota exceeded";
            default -> status >= 500 ? "Groq service error" : "request rejected";
        };
        String safeMessage = redact(message);
        return "Groq " + classification + " (HTTP " + status + ") for " + purpose
                + (safeMessage.isBlank() ? "." : ": " + safeMessage);
    }

    private String redact(String message) {
        String safe = message == null ? "" : message;
        if (groqConfig.configured()) {
            safe = safe.replace(groqConfig.apiKey(), "[redacted]");
        }
        safe = safe.replaceAll("(?i)gsk_[A-Za-z0-9_-]{12,}", "[redacted]")
                .replaceAll("(?i)bearer\\s+\\S+", "Bearer [redacted]")
                .replaceAll("[\\r\\n\\t]+", " ")
                .trim();
        return safe.length() > 350 ? safe.substring(0, 350) : safe;
    }

    private static boolean isTransientServerError(int status) {
        return status == 500 || status == 502 || status == 503 || status == 504;
    }
}
