package com.patentpulse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

record GeminiConfig(
        String apiKey,
        String secondaryApiKey,
        String model,
        String endpoint,
        String configurationError
) {
    private static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";
    private static final String DEFAULT_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/";

    GeminiConfig(String apiKey, String model, String endpoint, String configurationError) {
        this(apiKey, "", model, endpoint, configurationError);
    }

    GeminiConfig {
        apiKey = apiKey == null ? "" : apiKey.trim();
        secondaryApiKey = secondaryApiKey == null ? "" : secondaryApiKey.trim();
        model = model == null || model.isBlank() ? DEFAULT_MODEL : model.trim();
        endpoint = endpoint == null || endpoint.isBlank() ? DEFAULT_ENDPOINT : endpoint.trim();
        configurationError = configurationError == null ? "" : configurationError;
    }

    static GeminiConfig load() {
        return load(System.getenv(), findRootDotEnv());
    }

    static GeminiConfig load(Map<String, String> environment, Path dotenvFile) {
        Map<String, String> values = new LinkedHashMap<>();
        try {
            if (Files.isRegularFile(dotenvFile)) {
                for (String line : Files.readAllLines(dotenvFile)) {
                    String trimmed = line.trim();
                    if (trimmed.startsWith("export ")) {
                        trimmed = trimmed.substring("export ".length()).trim();
                    }
                    int separator = trimmed.indexOf('=');
                    if (separator <= 0 || trimmed.startsWith("#")) {
                        continue;
                    }
                    String name = trimmed.substring(0, separator).trim();
                    String value = unquote(trimmed.substring(separator + 1).trim());
                    values.put(name, value);
                }
            }
        } catch (IOException exception) {
            return new GeminiConfig("", DEFAULT_MODEL, DEFAULT_ENDPOINT,
                    "Could not read the root .env file. Check its permissions.");
        }
        String dotenvPrimaryKey = values.getOrDefault("GEMINI_API_KEY", "").trim();
        values.putAll(environment);
        String propertyKey = System.getProperty("GEMINI_API_KEY", "").trim();
        String key = !propertyKey.isBlank()
                ? propertyKey
                : values.getOrDefault("GEMINI_API_KEY", "").trim();
        String secondaryPropertyKey = System.getProperty("GEMINI_API_KEY_2", "").trim();
        String secondaryKey = !secondaryPropertyKey.isBlank()
                ? secondaryPropertyKey
                : values.getOrDefault("GEMINI_API_KEY_2", "").trim();
        if (secondaryKey.isBlank() && !dotenvPrimaryKey.isBlank() && !dotenvPrimaryKey.equals(key)) {
            secondaryKey = dotenvPrimaryKey;
        }
        String model = values.getOrDefault("GEMINI_MODEL", DEFAULT_MODEL).trim();
        String endpoint = values.getOrDefault("GEMINI_API_ENDPOINT", DEFAULT_ENDPOINT).trim();
        return new GeminiConfig(key, secondaryKey, model, endpoint, "");
    }

    boolean configured() {
        return !apiKey.isBlank() || !secondaryApiKey.isBlank();
    }

    boolean primaryConfigured() {
        return !apiKey.isBlank();
    }

    boolean secondaryConfigured() {
        return !secondaryApiKey.isBlank();
    }

    List<String> apiKeys() {
        List<String> keys = new ArrayList<>(2);
        if (!apiKey.isBlank()) {
            keys.add(apiKey);
        }
        if (!secondaryApiKey.isBlank() && !secondaryApiKey.equals(apiKey)) {
            keys.add(secondaryApiKey);
        }
        return List.copyOf(keys);
    }

    private static Path findRootDotEnv() {
        java.util.ArrayList<Path> starts = new java.util.ArrayList<>();
        starts.add(Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().normalize());
        String mavenDirectory = System.getProperty("maven.multiModuleProjectDirectory");
        if (mavenDirectory != null && !mavenDirectory.isBlank()) {
            starts.add(Path.of(mavenDirectory).toAbsolutePath().normalize());
        }
        try {
            java.net.URI codeUri = GeminiConfig.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            if ("file".equalsIgnoreCase(codeUri.getScheme())) {
                starts.add(Path.of(codeUri).toAbsolutePath().normalize());
            }
        } catch (java.net.URISyntaxException | IllegalArgumentException exception) {
            // Continue with the process working-directory candidates.
        }
        for (Path start : starts) {
            for (Path directory = start.toFile().isDirectory() ? start : start.getParent();
                 directory != null; directory = directory.getParent()) {
                if (Files.isRegularFile(directory.resolve("pom.xml"))) {
                    Path dotenv = directory.resolve(".env");
                    if (Files.isRegularFile(dotenv)) {
                        return dotenv;
                    }
                }
            }
        }
        return Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().normalize().resolve(".env");
    }

    @Override
    public String toString() {
        return "GeminiConfig[primaryConfigured=" + primaryConfigured()
                + ", secondaryConfigured=" + secondaryConfigured() + ", model='" + model + "']";
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1).trim();
            }
        }
        return value;
    }
}

