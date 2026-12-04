package com.patentpulse;

import java.util.ArrayList;
import java.util.List;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class IdeaDnaAnalyzer {
    private final GeminiClient gemini;
    private static final Pattern DETECTED_PROBLEM = Pattern.compile(
            "(?i)\\b(?:detects?|identifies|identify|recognizes|recognise)\\s+(.+?)(?:\\s+using\\b|\\s+via\\b|\\s+through\\b|[.;]|$)");
    private static final Pattern MECHANISM = Pattern.compile(
            "(?i)\\b(?:using|via|through|based on)\\s+(.+?)(?:[.;]|$)");
    private static final Pattern STAKEHOLDERS = Pattern.compile(
            "(?i)\\b(?:coordinates?|connects?|alerts?|notifies?)\\s+(.+?)(?:[.;]|$)");

    IdeaDnaAnalyzer() {
        this(new GeminiClient(java.net.http.HttpClient.newHttpClient(),
                new GeminiConfig("", "", "", "")));
    }

    IdeaDnaAnalyzer(GeminiClient gemini) {
        this.gemini = gemini == null
                ? new GeminiClient(java.net.http.HttpClient.newHttpClient(),
                        new GeminiConfig("", "", "", ""))
                : gemini;
    }

    IdeaDna analyze(String idea) {
        if (gemini.configured()) {
            try {
                return gemini.analyzeIdeaDna(idea);
            } catch (IOException | InterruptedException | RuntimeException exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                return deterministicFallback(idea,
                        "Deterministic fallback used because the configured AI provider could not complete semantic Idea DNA analysis.");
            }
        }
        return deterministicFallback(idea,
                "Deterministic fallback is active because no AI provider is configured.");
    }

    private IdeaDna deterministicFallback(String idea, String fallbackNotice) {
        String submittedIdea = idea.trim();
        List<String> concepts = ResearchText.concepts(submittedIdea);
        String problem = capture(DETECTED_PROBLEM, submittedIdea,
                "The submitted idea describes a problem context that needs user confirmation.");
        String mechanism = capture(MECHANISM, submittedIdea,
                "The proposed approach can be interpreted from the complete submitted description.");
        String stakeholders = capture(STAKEHOLDERS, submittedIdea,
                "Likely stakeholders can be inferred only when the idea is connected to specific users.");

        List<String> components = concepts.stream().filter(value -> value.contains(" ")
                || containsTechnicalTerm(value)).limit(6).toList();
        if (components.isEmpty()) {
            components = concepts.stream().limit(4).toList();
        }
        List<String> queries = buildQueries(submittedIdea, concepts);
        String componentText = components.isEmpty() ? "technical components require clarification"
                : String.join(", ", components);
        return new IdeaDna(
                fallbackNotice + " " + ResearchText.compact(submittedIdea, 400),
                problem,
                stakeholders,
                mechanism,
                queries,
                List.of("No existing alternative is established by the submitted idea; retrieved records must be reviewed."),
                components,
                List.of("The proposal combines " + componentText
                        + "; this is a claim to investigate, not a verified novelty claim."),
                concepts,
                "The intended value proposition requires clarification from the user.",
                "The submitted idea is not being treated as confirmed implementation.",
                List.of(),
                List.of(),
                List.of("Confirm the primary users and the intended outcome if they are important for scoping."),
                List.of(
                        new IdeaDnaField("problem_definition", "Needs clarification",
                                problem, fallbackNotice),
                        new IdeaDnaField("target_users", "Needs clarification",
                                stakeholders, fallbackNotice),
                        new IdeaDnaField("technical_mechanism", "Needs clarification",
                                mechanism, fallbackNotice),
                        new IdeaDnaField("core_solution", "Needs clarification",
                                "The submitted idea is not being treated as confirmed implementation.",
                                fallbackNotice),
                        new IdeaDnaField("key_components", "Needs clarification",
                                String.join(", ", components), fallbackNotice),
                        new IdeaDnaField("value_proposition", "Needs clarification",
                                "The intended value proposition requires clarification.",
                                fallbackNotice)));
    }

    private static List<String> buildQueries(String idea, List<String> concepts) {
        List<String> queries = new ArrayList<>();
        String conceptQuery = String.join(" ", concepts.stream().limit(7).toList());
        if (!conceptQuery.isBlank()) {
            queries.add(conceptQuery + " research techniques");
            queries.add(conceptQuery + " implementation limitations");
        }
        if (queries.isEmpty()) {
            queries.add(ResearchText.compact(idea, 140));
        }
        return queries.stream().distinct().limit(2).toList();
    }

    private static boolean containsTechnicalTerm(String value) {
        return value.contains("sensor") || value.contains("smartphone") || value.contains("ambulance")
                || value.contains("hospital") || value.contains("response") || value.contains("dispatch")
                || value.contains("accident") || value.contains("emergency");
    }

    private static String capture(Pattern pattern, String text, String fallback) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return fallback;
        }
        return ResearchText.compact(matcher.group(1), 300);
    }
}
