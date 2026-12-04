package com.patentpulse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the primary and backup Tavily credentials. Process environment values
 * override the root .env file, matching the other provider configurations.
 *
 * The legacy misspelling {@code Tavilly_API_KEY} is accepted so an existing
 * configuration keeps working without rewriting credentials.
 */
record TavilyConfig(String primaryKey, String secondaryKey, String configurationError) {
    private static final List<String> PRIMARY_NAMES =
            List.of("TAVILY_API_KEY", "Tavily_API_KEY", "Tavilly_API_KEY", "TAVILLY_API_KEY");
    private static final List<String> SECONDARY_NAMES =
            List.of("TAVILY_API_KEY_2", "Tavily_API_KEY_2", "TAVILLY_API_KEY_2");

    TavilyConfig {
        primaryKey = primaryKey == null ? "" : primaryKey.trim();
        secondaryKey = secondaryKey == null ? "" : secondaryKey.trim();
        configurationError = configurationError == null ? "" : configurationError;
    }

    static TavilyConfig load() {
        return load(System.getenv(), findRootDotEnv());
    }

    static TavilyConfig load(Map<String, String> environment, Path dotenvFile) {
        Map<String, String> values = new LinkedHashMap<>();
        try {
            if (dotenvFile != null && Files.isRegularFile(dotenvFile)) {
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
                    values.put(name, unquote(trimmed.substring(separator + 1).trim()));
                }
            }
        } catch (IOException exception) {
            return new TavilyConfig("", "", "Could not read the root .env file. Check its permissions.");
        }
        values.putAll(environment);
        String primary = firstConfigured(values, PRIMARY_NAMES);
        String secondary = firstConfigured(values, SECONDARY_NAMES);
        if (secondary.equals(primary)) {
            // A duplicated value is not a genuine backup key.
            secondary = "";
        }
        return new TavilyConfig(primary, secondary, "");
    }

    boolean configured() {
        return !primaryKey.isBlank() || !secondaryKey.isBlank();
    }

    boolean primaryConfigured() {
        return !primaryKey.isBlank();
    }

    boolean secondaryConfigured() {
        return !secondaryKey.isBlank();
    }

    @Override
    public String toString() {
        return "TavilyConfig[primaryConfigured=" + primaryConfigured()
                + ", secondaryConfigured=" + secondaryConfigured() + "]";
    }

    private static String firstConfigured(Map<String, String> values, List<String> names) {
        for (String name : names) {
            String value = values.get(name);
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private static Path findRootDotEnv() {
        java.util.ArrayList<Path> starts = new java.util.ArrayList<>();
        starts.add(Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().normalize());
        String mavenDirectory = System.getProperty("maven.multiModuleProjectDirectory");
        if (mavenDirectory != null && !mavenDirectory.isBlank()) {
            starts.add(Path.of(mavenDirectory).toAbsolutePath().normalize());
        }
        try {
            java.net.URI codeUri = TavilyConfig.class.getProtectionDomain().getCodeSource().getLocation().toURI();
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
