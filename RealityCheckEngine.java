package com.patentpulse;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class RealityCheckEngine {
    RealityCheck evaluate(IdeaDna idea, List<InnovationGap> gaps) {
        String text = (idea.problem() + " " + idea.coreMechanism() + " "
                + String.join(" ", idea.searchableTechnicalConcepts())).toLowerCase(Locale.ROOT);
        boolean usesSensors = text.contains("sensor") || text.contains("smartphone");
        boolean coordinatesPeople = text.contains("ambulance") || text.contains("responder")
                || text.contains("hospital") || text.contains("dispatch") || text.contains("coordinate");
        boolean processesSensitiveData = text.contains("location") || text.contains("health")
                || text.contains("emergency") || text.contains("medical");

        List<String> technologies = new ArrayList<>(idea.keyTechnicalComponents());
        if (usesSensors) {
            technologies.add("Sensor signal processing and event detection (implementation choice to validate)");
        }
        if (coordinatesPeople) {
            technologies.add("Reliable event notification and stakeholder coordination (interfaces not verified)");
        }
        List<String> hardware = usesSensors
                ? List.of("A compatible smartphone or sensor-capable test device (specific hardware not selected)")
                : List.of("Hardware requirements depend on the final mechanism.");
        List<String> software = new ArrayList<>();
        if (usesSensors) {
            software.add("Platform-specific sensor and location APIs; permissions and availability require verification.");
        }
        if (coordinatesPeople) {
            software.add("A notification/dispatch integration layer; no partner API or access has been verified.");
        }
        software.add("Test harness for evaluating false positives, false negatives, and failure handling.");

        List<EngineeringRisk> risks = new ArrayList<>();
        int riskNumber = 1;
        if (usesSensors) {
            risks.add(new EngineeringRisk("F" + riskNumber++, "Sensor noise or device variation may affect event detection.", "HIGH"));
        }
        if (processesSensitiveData) {
            risks.add(new EngineeringRisk("F" + riskNumber++, "Sensor or location data may be sensitive; consent, minimization, retention, and access controls need design.", "HIGH"));
        }
        if (coordinatesPeople) {
            risks.add(new EngineeringRisk("F" + riskNumber++, "False alarms, network outages, or delayed integrations could disrupt time-critical coordination.", "HIGH"));
        }
        if (risks.isEmpty()) {
            risks.add(new EngineeringRisk("F1", "Core performance and integration assumptions have not been tested.", "MEDIUM"));
        }

        String complexity = usesSensors && coordinatesPeople ? "HIGH" : "MEDIUM";
        String complexityRationale = usesSensors && coordinatesPeople
                ? "Heuristic rating: sensing, event interpretation, and coordination across multiple systems add integration and safety complexity."
                : "Heuristic rating based on the submitted mechanism; component details and integration boundaries remain incomplete.";
        return new RealityCheck(
                ResearchText.distinctNonBlank(technologies),
                hardware,
                ResearchText.distinctNonBlank(software),
                complexity,
                complexityRationale,
                risks,
                coordinatesPeople
                        ? List.of("Stakeholder identity, notification routing, and any dispatch interface require partner and operational validation.")
                        : List.of("The final integration boundary and data exchange requirements need clarification."),
                processesSensitiveData
                        ? List.of("Privacy, consent, data minimization, secure transmission, and abuse prevention require dedicated review.")
                        : List.of("Threat model and data handling requirements should be defined before implementation."),
                "MEDIUM",
                "Heuristic assessment only: a limited prototype may be feasible, but there is no evidence here of operational readiness or measured performance.",
                realWorldUnknowns(usesSensors, coordinatesPeople, processesSensitiveData, gaps));
    }

    private static List<String> realWorldUnknowns(
            boolean usesSensors,
            boolean coordinatesPeople,
            boolean sensitiveData,
            List<InnovationGap> gaps
    ) {
        List<String> unknowns = new ArrayList<>();
        if (usesSensors) {
            unknowns.add("Detection accuracy across devices, environments, and user behavior is unknown.");
        }
        if (coordinatesPeople) {
            unknowns.add("Dispatch partner participation, API access, response times, and fallback procedures are unknown.");
        }
        if (sensitiveData) {
            unknowns.add("Applicable consent, privacy, retention, and security requirements need domain review.");
        }
        if (gaps.isEmpty()) {
            unknowns.add("No research records were available to inform or narrow these engineering unknowns.");
        }
        unknowns.add("Human factors and operational acceptance require real-world validation.");
        return List.copyOf(unknowns);
    }
}
