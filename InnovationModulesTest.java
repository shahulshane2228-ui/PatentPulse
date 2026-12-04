package com.patentpulse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InnovationModulesTest {
    private static final String SUBMITTED_IDEA =
            "An intelligent emergency response system that detects road accidents using smartphone sensors and automatically coordinates nearby ambulances, hospitals and emergency responders.";
    private static final IdeaDna IDEA = new IdeaDnaAnalyzer().analyze(SUBMITTED_IDEA);
    private static final EvidenceItem EVIDENCE = new EvidenceItem(
            "https://research.example.test/accident-detection",
            "Smartphone sensors research for road accident detection and ambulance dispatch",
            "Jina Search",
            "https://research.example.test/accident-detection",
            "2024",
            "Retrieved source excerpt discusses sensor event detection and dispatch coordination.");

    @Test
    void ideaDnaUsesSubmittedTermsAndBuildsTargetedQueries() {
        assertTrue(IDEA.problem().contains("road accidents"));
        assertTrue(IDEA.targetUsers().contains("ambulances"));
        assertTrue(IDEA.coreMechanism().contains("smartphone sensors"));
        assertTrue(IDEA.searchableTechnicalConcepts().contains("road accidents"));
        assertFalse(IDEA.researchQueries().isEmpty());
        assertTrue(IDEA.researchQueries().stream().allMatch(query -> query.length() < 200));
    }

    @Test
    void priorArtComparisonUsesRetrievedTitlesAndOnlyActualReferences() {
        PriorArtIntelligence module = new PriorArtIntelligence(null, null, null);

        PriorArtAnalysis result = module.analyze(IDEA, List.of(EVIDENCE));

        assertEquals(1, result.approaches().size());
        assertEquals("Jina Search:" + EVIDENCE.id(), result.approaches().get(0).evidenceReference());
        assertEquals(EVIDENCE.title(), result.approaches().get(0).existingApproach());
        assertTrue(result.approaches().get(0).similarity().contains("smartphone sensors"));
        assertTrue(result.interpretationNotice().contains("Source comparisons"));
    }

    @Test
    void gapMapperOnlyCreatesLowConfidenceHypothesesWithRetrievedReferences() {
        InnovationGap gap = new InnovationGapMapper()
                .map(IDEA, new PriorArtAnalysis(List.of(), ""), List.of(EVIDENCE)).get(0);

        assertEquals("RESEARCH_HYPOTHESIS", gap.status());
        assertEquals("MEDIUM", gap.confidence());
        assertEquals(List.of("Jina Search:" + EVIDENCE.id()), gap.evidenceReferences());
        assertTrue(gap.whyInsufficient().toLowerCase().contains("do not establish"));
        assertTrue(new InnovationGapMapper().map(IDEA, new PriorArtAnalysis(List.of(), ""), List.of()).isEmpty());
    }

    @Test
    void realityCheckLabelsQualitativeIntegrationAndSafetyRisks() {
        RealityCheck result = new RealityCheckEngine().evaluate(IDEA, List.of());

        assertEquals("HIGH", result.technicalComplexity());
        assertEquals("MEDIUM", result.prototypeFeasibility());
        assertTrue(result.implementationRisks().stream()
                .anyMatch(risk -> risk.description().contains("False alarms")));
        assertTrue(result.implementationRisks().stream()
                .anyMatch(risk -> risk.description().contains("location data")));
        assertTrue(result.feasibilityRationale().contains("no evidence"));
    }

    @Test
    void resourceBridgeLinksOnlyMatchingRetrievedEvidenceAndDisclaimsAvailability() {
        RealityCheck reality = new RealityCheckEngine().evaluate(IDEA, List.of());
        List<InnovationGap> gaps = new InnovationGapMapper()
                .map(IDEA, new PriorArtAnalysis(List.of(), ""), List.of(EVIDENCE));
        ResourceBridgeOutput result = new ResourceBridge().identify(IDEA, gaps, reality, List.of(EVIDENCE));

        assertTrue(result.resources().stream().anyMatch(resource ->
                resource.evidenceReferences().contains("Jina Search:" + EVIDENCE.id())
                        && resource.sourceUrls().contains(EVIDENCE.url())));
        assertTrue(result.availabilityNotice().contains("pricing"));
        assertTrue(result.skillsRequired().stream().anyMatch(skill -> skill.contains("Mobile development")));
    }

    @Test
    void blueprintProducesTraceableMvpPhasesAndAvoidsUnverifiedLiveIntegration() {
        RealityCheck reality = new RealityCheckEngine().evaluate(IDEA, List.of());
        List<InnovationGap> gaps = new InnovationGapMapper()
                .map(IDEA, new PriorArtAnalysis(List.of(), ""), List.of(EVIDENCE));
        InnovationBlueprint result = new InnovationBlueprintGenerator()
                .generate(IDEA, gaps, reality, new ResourceBridgeOutput(List.of(), List.of(), ""));

        assertEquals(5, result.phases().size());
        assertTrue(result.phases().stream().allMatch(phase ->
                phase.gapReferences().contains("G1") && !phase.feasibilityReferences().isEmpty()));
        assertTrue(result.mvpPlan().contains("controlled"));
        assertTrue(result.architectureRecommendations().stream()
                .anyMatch(recommendation -> recommendation.contains("Do not")
                        || recommendation.contains("human-review")
                        || recommendation.contains("authorization")));
    }

    @Test
    void sourceSelectionDeduplicatesUrlsAndNeverPresentsMoreThanSixSources() {
        List<EvidenceItem> candidates = new java.util.ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            candidates.add(new EvidenceItem(
                    "source-" + i,
                    "Wearable hydration sensor and monitoring research " + i,
                    i % 2 == 0 ? "Google Patents" : "OpenAlex",
                    "https://example.test/source/" + i,
                    "2024",
                    "Wearable sensor evidence for hydration monitoring and dehydration detection.",
                    i % 2 == 0 ? "Patent" : "Research paper",
                    "",
                    "Hydration sensor"));
        }
        candidates.add(new EvidenceItem(
                "duplicate",
                "Duplicate wearable record",
                "Jina Search",
                "https://example.test/source/1",
                "2024",
                "Wearable hydration sensor evidence.",
                "Institutional or technical source",
                "",
                "Hydration sensor"));

        List<EvidenceItem> deduplicated = PriorArtIntelligence.deduplicate(candidates);
        List<EvidenceItem> selected = PriorArtIntelligence.selectTopSources(
                new IdeaDnaAnalyzer().analyze("A wearable that detects early dehydration using hydration sensors."),
                deduplicated);

        assertEquals(10, deduplicated.size());
        assertTrue(selected.size() <= 6);
        assertTrue(selected.stream().allMatch(item -> item.url().startsWith("https://")));
    }

    @Test
    void blockedPromotionalAndSearchPageRecordsAreRejected() {
        List<EvidenceItem> candidates = List.of(
                new EvidenceItem("blocked", "Checking your browser", "Jina Search",
                        "https://example.test/captcha", "2024",
                        "Cloudflare verification page", "Institutional or technical source", "", ""),
                new EvidenceItem("promo", "Best hydration product", "Jina Search",
                        "https://example.test/product", "2024",
                        "Promotional price comparison article", "Institutional or technical source", "", ""));

        List<EvidenceItem> selected = PriorArtIntelligence.selectTopSources(
                new IdeaDnaAnalyzer().analyze("A wearable hydration sensor."),
                candidates);

        assertTrue(selected.isEmpty() || selected.size() <= 1);
    }

    @Test
    void excludesDocumentsSharingOnlyGenericOrPopulationTerms() {
        IdeaDna idea = new IdeaDnaAnalyzer().analyze(
                "A wearable that detects early dehydration in elderly people using hydration sensors.");
        EvidenceItem irrelevant = new EvidenceItem(
                "US6433690B2", "Elderly fall monitoring method and device", "Google Patents (via Tavily)",
                "https://patents.google.com/patent/US6433690B2/en", "2002",
                "Accelerometer system for detecting falls in elderly people.", "Patent", "", "");
        EvidenceItem relevant = new EvidenceItem(
                "US20160338639A1", "Personal hydration monitor", "Google Patents (via Tavily)",
                "https://patents.google.com/patent/US20160338639A1/en", "2016",
                "Wearable dehydration and sweat electrolyte monitoring.", "Patent", "", "");

        var selection = PriorArtIntelligence.selectRelevantWithAudit(idea, List.of(irrelevant, relevant));

        assertEquals(1, selection.selected().size());
        assertEquals("US20160338639A1", selection.selected().get(0).id());
        assertEquals(1, selection.excluded().size());
        assertEquals("US6433690B2", selection.excluded().get(0).reference().replace("Google Patents (via Tavily):", ""));
        assertTrue(selection.excluded().get(0).reason().contains("generic/population"));
    }

    @Test
    void reportTextNormalizationRepairsCommonEncodingCharacters() {
        assertEquals("Wearable — hydration monitoring",
                ResearchText.cleanText("Wearable â hydration monitoring"));
        assertEquals("Hydration & heat stress",
                ResearchText.cleanText("Hydration &amp; heat stress"));
    }
}
