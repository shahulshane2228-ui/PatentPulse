package com.patentpulse;

import java.util.ArrayList;
import java.util.List;

final class InnovationGapMapper {
    List<InnovationGap> map(IdeaDna idea, PriorArtAnalysis priorArt, List<EvidenceItem> evidence) {
        if (evidence.isEmpty()) {
            return List.of();
        }
        List<InnovationGap> gaps = new ArrayList<>();
        String mechanism = idea.coreMechanism();
        List<String> refs = evidence.stream().limit(6)
                .map(PriorArtIntelligence::reference).distinct().toList();
        if (!refs.isEmpty()) {
            EvidenceItem first = evidence.get(0);
            String title = ResearchText.compact(first.title(), 180);
            String context = title.isBlank() ? "the first selected source" : "\"" + title + "\"";
            gaps.add(new InnovationGap(
                    "G1",
                    "RESEARCH_HYPOTHESIS",
                    "Cross-source coverage is incomplete for the proposed mechanism",
                    refs,
                    "The retrieved sources discuss related subjects, but the available titles and excerpts do not establish a direct end-to-end comparison with " + mechanism + ". " + context + " provides only one perspective.",
                    "MEDIUM",
                    "Review the selected full sources and explicitly compare sensing, processing, integration, and outcome requirements. Define a controlled test of " + mechanism + " before expansion."));
        }
        EvidenceItem weak = evidence.stream()
                .filter(item -> item.description() == null || item.description().isBlank())
                .findFirst().orElse(null);
        if (weak != null) {
            List<String> weakRefs = List.of(PriorArtIntelligence.reference(weak));
            gaps.add(new InnovationGap(
                    "G2",
                    "EVIDENCE_LIMITATION",
                    "Technical limitations cannot be confirmed from the current excerpt",
                    weakRefs,
                    "The record \"" + ResearchText.compact(weak.title(), 160)
                            + "\" has no usable abstract or relevant excerpt. It is unsafe to claim a performance limitation, absent feature, or verified advantage from the title alone.",
                    "LOW",
                    "Open the official source and extract only verified limitations, then repeat the comparison."));
        }
        gaps.add(new InnovationGap(
                "G3",
                "RESEARCH_HYPOTHESIS",
                "Operational reliability and validation remain unresolved",
                refs,
                "The selected records do not demonstrate the proposed project's real-world accuracy, false-alert behavior, cost, privacy constraints, or stakeholder adoption.",
                "MEDIUM",
                "Build a bounded prototype and validate it with a representative test protocol, explicit acceptance criteria, and participant or expert review."));
        return gaps.stream().limit(3).toList();
    }
}
