package com.patentpulse;

import org.jsoup.parser.Parser;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ResearchText {
    private static final Pattern WORD = Pattern.compile("[a-zA-Z][a-zA-Z0-9-]{2,}");
    private static final Set<String> STOP_WORDS = Set.of(
            "about", "after", "also", "and", "are", "based", "been", "being", "between", "both", "can",
            "could", "detect", "detects", "each", "from", "have", "into", "its", "may", "more", "most",
            "nearby", "not", "our", "over", "proposed", "should", "some", "such", "system", "that", "their",
            "them", "there", "these", "this", "through", "using", "was", "were", "which", "while", "with",
            "would", "your", "intelligent", "automatically", "coordinates", "coordinate", "response");

    private ResearchText() {}

    static List<String> concepts(String text) {
        Matcher matcher = WORD.matcher(text);
        List<String> words = new ArrayList<>();
        while (matcher.find()) {
            words.add(matcher.group().toLowerCase(Locale.ROOT));
        }
        LinkedHashSet<String> concepts = new LinkedHashSet<>();
        for (int index = 0; index < words.size(); index++) {
            String current = words.get(index);
            if (!STOP_WORDS.contains(current)) {
                concepts.add(current);
            }
            if (index + 1 < words.size() && !STOP_WORDS.contains(current)
                    && !STOP_WORDS.contains(words.get(index + 1))) {
                concepts.add(current + " " + words.get(index + 1));
            }
        }
        return concepts.stream().limit(12).toList();
    }

    static List<String> matchingConcepts(String text, List<String> concepts) {
        String normalized = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return concepts.stream().filter(concept -> normalized.contains(concept.toLowerCase(Locale.ROOT)))
                .toList();
    }

    static List<String> distinctNonBlank(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().filter(value -> value != null && !value.isBlank())
                .map(String::trim).distinct().toList();
    }

    static String compact(String text, int limit) {
        if (text == null) {
            return "";
        }
        String normalized = cleanText(text).replaceAll("\\s+", " ").trim();
        return normalized.length() <= limit ? normalized : normalized.substring(0, limit).trim();
    }

    static String cleanText(String text) {
        if (text == null) return "";
        String normalized = Parser.unescapeEntities(text, false);
        return normalized
                .replace("\uFFFD", "")
                .replace("â", "—")
                .replace("â", "–")
                .replace("â", "’")
                .replace("â", "“")
                .replace("â", "”")
                .replace("â¦", "…")
                .replace("Â ", " ")
                .replaceAll("[\\p{Cntrl}&&[^\\n\\r\\t]]", "")
                .replaceAll("\\s+", " ")
                .trim();
    }
}
