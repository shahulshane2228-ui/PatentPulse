package com.patentpulse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

record GroqConfig(String apiKey, String model, String configurationError) {
    static final String DEFAULT_MODEL = "openai/gpt-oss-120b";
    static final String BASE_URL = "https://api.groq.com/openai/v1";

    GroqConfig {
        apiKey = apiKey == null ? "" : apiKey.trim();
        model = model == null || model.isBlank() ? DEFAULT_MODEL : model.trim();
        configurationError = configurationError == null ? "" : configurationError;
    }

    static GroqConfig load() {
        Map<String, String> values = new LinkedHashMap<>(System.getenv());
        for (String property : new String[] {"groq.api.key", "groq.model"}) {
            String value = System.getProperty(property);
            if (value != null && !value.isBlank()) {
                values.put(property, value);
            }
        }
        return load(values, findRootDotEnv());
    }

    static GroqConfig load(Map<String, String> environment, Path dotenvFile) {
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
                    values.put(trimmed.substring(0, separator).trim(),
                            unquote(trimmed.substring(separator + 1).trim()));
                }
            }
        } catch (IOException exception) {
            return new GroqConfig("", DEFAULT_MODEL,
                    "Could not read the root .env file. Check its permissions.");
        }
        values.putAll(environment);

        String key = firstNonBlank(environment.get("groq.api.key"),
                firstNonBlank(environment.get("GROQ_API_KEY"),
                        firstNonBlank(values.get("groq.api.key"), values.get("GROQ_API_KEY"))));
        key = resolveEnvironmentPlaceholder(key, values);
        String model = firstNonBlank(environment.get("groq.model"),
                firstNonBlank(environment.get("GROQ_MODEL"),
                        firstNonBlank(values.get("groq.model"), values.get("GROQ_MODEL"))));
        return new GroqConfig(key, model, "");
    }

    boolean configured() {
        return !apiKey.isBlank();
    }

    @Override
    public String toString() {
        return "GroqConfig[configured=" + configured() + ", model='" + model + "']";
    }

    private static String resolveEnvironmentPlaceholder(String value, Map<String, String> values) {
        if (value != null && value.matches("^\\$\\{[A-Za-z_][A-Za-z0-9_]*}$")) {
            String variable = value.substring(2, value.length() - 1);
            return values.getOrDefault(variable, "");
        }
        return value == null ? "" : value;
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred == null || preferred.isBlank() ? fallback : preferred;
    }

    private static Path findRootDotEnv() {
        Path start = Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        for (Path directory = start; directory != null; directory = directory.getParent()) {
            if (Files.isRegularFile(directory.resolve("pom.xml"))) {
                return directory.resolve(".env");
            }
        }
        return start.resolve(".env");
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
