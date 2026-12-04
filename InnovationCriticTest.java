package com.patentpulse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InnovationCriticTest {
    private final InnovationCritic critic = new InnovationCritic();

    @Test
    void rejectsConceptsFlaggedByTheCriticAndKeepsAcceptedConcepts() {
        InnovationConcept weak = concept("C1", "Renamed retrieved approach");
        InnovationConcept strong = concept("C2", "Solar canopy acoustic detection");
        List<ConceptCritique> critiques = List.of(
                new ConceptCritique("C1", "REJECT", 1, 2, 3, 4, 5, "The mechanism is a renamed retrieved method.",
                        "Invent a mechanism that is not present in the retrieved literature."),
                new ConceptCritique("C2", "ACCEPT", 4, 4, 4, 4, 4, "Strong first-principles differentiation.",
                        "No refinement required."));

        List<InnovationConcept> selected = critic.select(List.of(weak, strong), critiques);

        assertEquals(1, selected.size());
        assertEquals("C2", selected.get(0).id());
    }

    @Test
    void keepsConceptsThatRequireRefinementInsteadOfSilentlyAcceptingThem() {
        InnovationConcept concept = concept("C1", "Offline inference approach");
        List<ConceptCritique> critiques = List.of(
                new ConceptCritique("C1", "REVISE", 2, 3, 3, 3, 3, "The mechanism needs stronger novelty evidence.",
                        "Clarify the novel mechanism and add a falsifiable test."));

        List<InnovationConcept> selected = critic.select(List.of(concept), critiques);

        assertEquals(1, selected.size());
        assertEquals("C1", selected.get(0).id());
    }

    @Test
    void returnsEmptySelectionWhenNoConceptsWereGenerated() {
        assertTrue(critic.select(List.of(), List.of()).isEmpty());
    }

    @Test
    void rejectsImplausibleConceptsWithLowMechanismOrFeasibilityScores() {
        InnovationConcept implausible = concept("C1", "Toilet acoustic dehydration sensor");
        InnovationConcept plausible = concept("C2", "Bioimpedance wrist patch");
        List<ConceptCritique> critiques = List.of(
                new ConceptCritique("C1", "REVISE", 4, 1, 3, 2, 2, "Unverified acoustic physics.", "Replace mechanism."),
                new ConceptCritique("C2", "ACCEPT", 3, 4, 4, 4, 4, "Plausible bioimpedance.", "Calibrate."));

        List<InnovationConcept> selected = critic.select(List.of(implausible, plausible), critiques);

        assertEquals(1, selected.size());
        assertEquals("C2", selected.get(0).id());
    }

    private static InnovationConcept concept(String id, String name) {
        return new InnovationConcept(
                id,
                name,
                "Crop disease detection",
                name,
                "Offline edge mechanism for crop disease detection",
                "The retrieved records describe a similar mechanism.",
                "First principles",
                "Cross-domain biology inspiration",
                "Constraints",
                List.of("Edge processor"),
                "MEDIUM",
                List.of("Hardware cost"),
                List.of(),
                "Novel claim");
    }
}
