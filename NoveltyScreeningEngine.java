package com.patentpulse;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Deterministic novelty screening of a candidate innovation concept against the
 * retrieved evidence. Combines token-overlap comparison with the critic's
 * mechanism assessment; it never proves patentability.
 */
final class NoveltyScreeningEngine {
    NoveltyAssessment screen(InnovationConcept concept, List<EvidenceItem> evidence) {
        if (concept == null || evidence == null || evidence.isEmpty()) {
            return new NoveltyAssessment(concept == null ? "" : concept.id(), "INSUFFICIENT_EVIDENCE",
                    List.of(), "Insufficient evidence was available to compare mechanisms.",
                    concept == null ? "" : concept.whyExistingInsufficient(), List.of(),
                    "LOW");
        }
        List<EvidenceItem> usable = evidence.stream()
                .filter(item -> item != null && item.url() != null && item.url().toLowerCase(Locale.ROOT).startsWith("http"))
                .limit(6)
                .toList();
        List<String> relatedReferences = new ArrayList<>();
        double bestOverlap = 0.0;
        String sharedMechanism = "";
        String differentiator = concept.whyExistingInsufficient();
        long patentCount = usable.stream().filter(item -> "Patent".equalsIgnoreCase(item.sourceType())).count();
        for (EvidenceItem item : usable) {
            double overlap = weightedOverlap(concept, item);
            if (overlap > bestOverlap) {
                bestOverlap = overlap;
                sharedMechanism = item.title();
                relatedReferences.add(PriorArtIntelligence.reference(item));
            } else if (overlap > 0.0) {
                relatedReferences.add(PriorArtIntelligence.reference(item));
            }
        }
        String similarity = similarityLabel(bestOverlap);
        String confidence = ("HIGH".equals(similarity) || "PARTIAL".equals(similarity))
                ? "MEDIUM"
                : (patentCount > 0 ? "MEDIUM" : "LOW");
        List<String> uncertainties = new ArrayList<>();
        uncertainties.add("Screened against " + usable.size() + " retrieved record(s) (" + patentCount + " patent(s)).");
        if (patentCount == 0) {
            uncertainties.add("No patent records were retrieved; patentability and freedom-to-operate remain unverified.");
        } else {
            uncertainties.add("Patent screening is based on public titles and excerpts, not full independent patent claims.");
        }
        uncertainties.add("A low similarity score never proves patent novelty; manual claim-by-claim review is required.");
        return new NoveltyAssessment(
                concept.id(),
                similarity,
                List.copyOf(relatedReferences.stream().distinct().toList()),
                sharedMechanism,
                differentiator,
                List.copyOf(uncertainties),
                confidence);
    }

    private static double weightedOverlap(InnovationConcept concept, EvidenceItem evidence) {
        Set<String> coreTokens = new LinkedHashSet<>();
        addTokens(coreTokens, concept.mechanism());
        addTokens(coreTokens, concept.firstPrinciples());
        for (String component : concept.components()) {
            addTokens(coreTokens, component);
        }
        Set<String> contextTokens = new LinkedHashSet<>(coreTokens);
        addTokens(contextTokens, concept.problemAddressed());
        addTokens(contextTokens, concept.concept());

        Set<String> evidenceTokens = new LinkedHashSet<>();
        addTokens(evidenceTokens, evidence.title());
        addTokens(evidenceTokens, evidence.description());
        addTokens(evidenceTokens, evidence.technicalMechanism());
        if (coreTokens.isEmpty() || evidenceTokens.isEmpty()) {
            return 0.0;
        }
        double coreScore = jaccard(coreTokens, evidenceTokens);
        double contextScore = jaccard(contextTokens, evidenceTokens);
        return Math.max(coreScore, (coreScore * 0.7) + (contextScore * 0.3));
    }

    private static void addTokens(Set<String> target, String value) {
        target.addAll(tokens(value));
    }

    private static double jaccard(Set<String> first, Set<String> second) {
        Set<String> intersection = new LinkedHashSet<>(first);
        intersection.retainAll(second);
        if (intersection.isEmpty()) {
            return 0.0;
        }
        Set<String> union = new LinkedHashSet<>(first);
        union.addAll(second);
        return (double) intersection.size() / (double) union.size();
    }

    private static List<String> tokens(String value) {
        if (value == null) {
            return List.of();
        }
        return java.util.Arrays.stream(value.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
                .map(token -> token.trim())
                .filter(token -> token.length() >= 4)
                .distinct()
                .collect(Collectors.toList());
    }

    private static String similarityLabel(double overlap) {
        if (overlap <= 0.0) {
            return "NO_SIMILARITY";
        }
        if (overlap >= 0.35) {
            return "HIGH";
        }
        if (overlap >= 0.18) {
            return "PARTIAL";
        }
        return "LOW";
    }
}
