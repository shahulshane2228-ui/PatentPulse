package com.patentpulse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InnovationBlueprintTest {
    private static final String FARMING_IDEA =
            "Smallholder farms lose crops because they cannot detect disease early or afford continuous soil monitoring.";

    @Test
    void conceptDrivenBlueprintComposesFromTheSelectedDifferentiatedConcept() {
        InnovationConcept concept = new InnovationConcept(
                "C1",
                "Solar powered acoustic canopy",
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
        InnovationOutcome outcome = new InnovationOutcome(List.of(concept), List.of(), List.of(), List.of(concept),
                "Selected the accepted concept.", "Gemini");
        IdeaDna dna = new IdeaDnaAnalyzer().analyze(FARMING_IDEA);

        InnovationBlueprint blueprint = new InnovationBlueprintGenerator().generate(
                dna, outcome, new InnovationGapMapper().map(dna, new PriorArtAnalysis(List.of(), ""), List.of()),
                new RealityCheckEngine().evaluate(dna, List.of()),
                new ResourceBridgeOutput(List.of(), List.of(), ""));

        assertEquals(2, blueprint.phases().size());
        assertTrue(blueprint.mvpPlan().toLowerCase().contains("solar"));
    }

    @Test
    void farmingBlueprintAvoidsCrossDomainEducationAndDeliveryComponents() {
        InnovationBlueprint blueprint = new InnovationBlueprintGenerator().generate(
                new IdeaDnaAnalyzer().analyze(FARMING_IDEA),
                new InnovationGapMapper().map(new IdeaDnaAnalyzer().analyze(FARMING_IDEA),
                        new PriorArtAnalysis(List.of(), ""), List.of()),
                new RealityCheckEngine().evaluate(new IdeaDnaAnalyzer().analyze(FARMING_IDEA), List.of()),
                new ResourceBridgeOutput(List.of(), List.of(), ""));

        String blueprintText = (blueprint.mvpPlan() + " " + blueprint.architectureRecommendations().stream().reduce((a, b) -> a + b).orElse("")
                + " " + blueprint.technologyStack().stream().reduce((a, b) -> a + b).orElse("")).toLowerCase();

        assertFalse(blueprintText.contains("learning interface"));
        assertFalse(blueprintText.contains("routing engine"));
        assertFalse(blueprintText.contains("dispatch"));
    }
}
