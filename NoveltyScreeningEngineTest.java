package com.patentpulse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NoveltyScreeningEngineTest {
    private final NoveltyScreeningEngine engine = new NoveltyScreeningEngine();

    @Test
    void flagsHighMechanismOverlapWithRetrievedEvidence() {
        InnovationConcept concept = new InnovationConcept(
                "C1",
                "Quantized MobileNetV2 crop disease detector",
                "Crop disease detection",
                "Crop disease detection",
                "Crop disease classification using a quantized MobileNetV2 edge neural network",
                "The retrieved paper already covers this mechanism.",
                "First principles",
                "Cross-domain biology inspiration",
                "Constraints",
                List.of("Edge processor"),
                "MEDIUM",
                List.of(),
                List.of(),
                "Novel claim");
        EvidenceItem evidence = new EvidenceItem(
                "OpenAlex:W4411854928",
                "Crop Disease Classification for Edge Devices: A Quantized MobileNetV2 Approach",
                "OpenAlex",
                "https://openalex.org/W4411854928",
                "2025",
                "The retrieved paper describes a quantized MobileNetV2 approach for crop disease classification.",
                "Research paper",
                "OpenAlex",
                "Quantized MobileNetV2");

        NoveltyAssessment assessment = engine.screen(concept, List.of(evidence));

        assertEquals("C1", assessment.conceptId());
        assertEquals("HIGH", assessment.similarityLevel());
        assertEquals(1, assessment.relatedEvidenceReferences().size());
        assertFalse(assessment.sharedMechanism().isBlank());
        assertEquals("MEDIUM", assessment.confidence());
    }

    @Test
    void reportsLowOverlapWhenTheConceptUsesADifferentMechanism() {
        InnovationConcept concept = new InnovationConcept(
                "C2",
                "Solar powered acoustic canopy detection",
                "Crop disease detection",
                "Crop disease detection",
                "Solar powered acoustic canopy for crop disease detection",
                "The retrieved records focus on camera based classification.",
                "First principles",
                "Cross-domain biology inspiration",
                "Constraints",
                List.of("Solar panel"),
                "MEDIUM",
                List.of(),
                List.of(),
                "Novel claim");
        EvidenceItem evidence = new EvidenceItem(
                "OpenAlex:W2188657601",
                "Support system for irrigation scheduling via SMS",
                "OpenAlex",
                "https://doi.org/10.15809/irriga.2015v20n2p286",
                "2015",
                "Retrieved SMS scheduling support for irrigation.");

        NoveltyAssessment assessment = engine.screen(concept, List.of(evidence));

        assertEquals("NO_SIMILARITY", assessment.similarityLevel());
        assertTrue(assessment.relatedEvidenceReferences().isEmpty());
        assertEquals("LOW", assessment.confidence());
        assertFalse(assessment.evidenceGaps().isEmpty());
    }

    @Test
    void returnsInsufficientEvidenceAssessmentWhenNothingWasRetrieved() {
        InnovationConcept concept = new InnovationConcept(
                "C1", "Solar powered acoustic canopy", "Crop disease detection", "Crop disease detection",
                "Solar powered acoustic canopy", "Differentiator", "First principles", "Cross-domain biology",
                "Constraints", List.of(), "MEDIUM", List.of(), List.of(), "Novel claim");

        NoveltyAssessment assessment = engine.screen(concept, List.of());

        assertEquals("C1", assessment.conceptId());
        assertEquals("INSUFFICIENT_EVIDENCE", assessment.similarityLevel());
    }
}
