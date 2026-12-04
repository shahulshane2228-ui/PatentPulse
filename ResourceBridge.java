package com.patentpulse;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class ResourceBridge {
    String resourceSearchQuery(IdeaDna idea) {
        String concepts = String.join(" ", idea.searchableTechnicalConcepts().stream().limit(5).toList());
        if (concepts.isBlank()) concepts = ResearchText.compact(idea.coreSolution(), 120);
        return concepts + " official API documentation open-source tools datasets";
    }

    ResourceBridgeOutput identify(
            IdeaDna idea,
            List<InnovationGap> gaps,
            RealityCheck reality,
            List<EvidenceItem> evidence
    ) {
        return identify(idea, gaps, reality, evidence,
                evidence.stream().filter(item -> "Jina Search".equals(item.source())).toList());
    }

    ResourceBridgeOutput identify(
            IdeaDna idea,
            List<InnovationGap> gaps,
            RealityCheck reality,
            List<EvidenceItem> evidence,
            List<EvidenceItem> retrievedResources
    ) {
        String text = (idea.problem() + " " + idea.coreMechanism() + " "
                + String.join(" ", idea.searchableTechnicalConcepts())).toLowerCase(Locale.ROOT);
        List<ResourceItem> resources = new ArrayList<>();
        Set<String> seenUrls = new LinkedHashSet<>();
        for (EvidenceItem item : retrievedResources) {
            if (item == null || item.url() == null || !item.url().matches("(?i)^https?://.+")
                    || item.title() == null || item.title().isBlank() || !seenUrls.add(item.url())) {
                continue;
            }
            String description = item.description() == null ? "" : item.description().trim();
            String purpose = description.isBlank()
                    ? "Retrieved technical reference. Review the original source for API details, licensing, and current availability."
                    : ResearchText.compact(description, 500);
            resources.add(new ResourceItem(
                    item.title(),
                    resourceCategory(item),
                    purpose,
                    List.of(),
                    List.of(PriorArtIntelligence.reference(item)),
                    List.of(item.url())));
            if (resources.size() == 6) break;
        }

        List<String> skills = new ArrayList<>();
        if (text.contains("smartphone") || text.contains("sensor")) {
            skills.add("Mobile development and sensor integration");
        }
        if (!gaps.isEmpty() || !evidence.isEmpty()) {
            skills.add("Evidence review and test design");
        }
        if (text.contains("ambulance") || text.contains("hospital") || text.contains("responder")) {
            skills.add("Emergency-service stakeholder and integration analysis");
        }
        if (text.contains("health") || text.contains("location") || text.contains("emergency")) {
            skills.add("Privacy, security, and safety engineering");
        }
        if (skills.isEmpty()) {
            skills.add("Requirements analysis and prototype testing");
        }
        String notice = resources.isEmpty()
                ? "No resource-specific source was retrieved. No API, dataset, library, price, or access claim is made."
                : "Resource links are retrieved public references. Licensing, pricing, current availability, and access permissions have not been independently verified.";
        return new ResourceBridgeOutput(List.copyOf(resources), List.copyOf(skills), notice);
    }

    private static String resourceCategory(EvidenceItem item) {
        String text = (item.title() + " " + item.url() + " " + item.description())
                .toLowerCase(Locale.ROOT);
        if (text.contains("dataset") || text.contains("data set")) return "Dataset";
        if (text.contains("api") || text.contains("documentation") || text.contains("/docs")) {
            return "API / Documentation";
        }
        if (text.contains("github.com") || text.contains("open source") || text.contains("library")) {
            return "Open-source tool";
        }
        return "Technical reference";
    }
}
