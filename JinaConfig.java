package com.patentpulse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

record JinaConfig(String apiKey, String configurationError) {
    JinaConfig {
        apiKey = apiKey == null ? "" : apiKey.trim();
        configurationError = configurationError == null ? "" : configurationError;
    }

    static JinaConfig load() {
        return load(System.getenv(), findRootDotEnv());
    }

    static JinaConfig load(Map<String, String> environment, Path dotenvFile) {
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
            return new JinaConfig("", "Could not read the root .env file. Check its permissions.");
        }
        values.putAll(environment);
        String key = values.getOrDefault("JINA_API_KEY", "").trim();
        return new JinaConfig(key, "");
    }

    boolean configured() {
        return !apiKey.isBlank();
    }

    private static Path findRootDotEnv() {
        java.util.ArrayList<Path> starts = new java.util.ArrayList<>();
        starts.add(Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().normalize());
        String mavenDirectory = System.getProperty("maven.multiModuleProjectDirectory");
        if (mavenDirectory != null && !mavenDirectory.isBlank()) {
            starts.add(Path.of(mavenDirectory).toAbsolutePath().normalize());
        }
        try {
            java.net.URI codeUri = JinaConfig.class.getProtectionDomain().getCodeSource().getLocation().toURI();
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
        return "JinaConfig[configured=" + configured() + ", configurationError='" + configurationError + "']";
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
