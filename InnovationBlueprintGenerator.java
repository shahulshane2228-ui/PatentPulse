package com.patentpulse;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class InnovationBlueprintGenerator {
    InnovationBlueprint generate(
            IdeaDna idea,
            List<InnovationGap> gaps,
            RealityCheck reality,
            ResourceBridgeOutput resources
    ) {
        String text = (idea.problem() + " " + idea.coreMechanism() + " "
                + String.join(" ", idea.searchableTechnicalConcepts())).toLowerCase(Locale.ROOT);
        boolean usesSensors = text.contains("sensor") || text.contains("smartphone");
        boolean wearable = text.contains("wearable") || text.contains("device");
        boolean coordinatesPeople = text.contains("ambulance") || text.contains("hospital")
                || text.contains("responder") || text.contains("dispatch");
        List<String> gapIds = gaps.stream().map(InnovationGap::id).toList();
        List<String> riskIds = reality.implementationRisks().stream().map(EngineeringRisk::id).toList();

        List<String> stack = new ArrayList<>();
        if (usesSensors) {
            stack.add("Mobile or wearable client using verified sensor/health APIs for selected, consented measurements");
            stack.add("Time-series preprocessing and interpretable event detection; avoid a medical claim until validated");
        }
        stack.add("Java 25 + Javalin REST API for workflow, validation, and audit records");
        stack.add("Vanilla JavaScript or a typed frontend for a responsive interface");
        stack.add("SQLite or PostgreSQL for prototype/test records, depending on deployment scale");
        if (coordinatesPeople) {
            stack.add("Authorized notification or dispatch adapter; use a mock integration until partner access is confirmed");
        }

        BlueprintPhase requirements = new BlueprintPhase("P1", "Requirements and evidence review",
                List.of("Confirm target users, event definitions, consent, and response responsibilities.",
                        "Review the selected source links and document which findings are confirmed versus inferred.",
                        "Define measurable acceptance criteria for the submitted problem."),
                List.of(), "Approved scope, requirement traceability matrix, and risk register",
                List.of("Stakeholder review.", "Trace each requirement to a source, gap, or explicitly labeled assumption."),
                gapIds, riskIds);
        BlueprintPhase prototype = new BlueprintPhase("P2", "Bounded prototype",
                usesSensors
                        ? List.of("Capture selected sensor inputs with explicit user consent.",
                                "Implement a local " + (wearable ? "wearable" : "sensor")
                                        + " event pipeline with observable false-positive states.",
                                "Create a reviewable dashboard that separates source observations from model interpretations.")
                        : List.of("Implement the smallest mechanism described in the submitted idea.",
                                "Record inputs, processing decisions, outputs, and failure states."),
                List.of("P1: Requirements and evidence review"),
                "Prototype produces observable outputs from controlled inputs",
                List.of("Unit-test parsing and decision boundaries.",
                        "Test unavailable devices, permissions, invalid inputs, and network conditions.",
                        "Document the test dataset and known limitations."),
                gapIds, riskIds);
        BlueprintPhase integration = new BlueprintPhase("P3", "Core functionality and integration",
                coordinatesPeople
                        ? List.of("Exercise alert and notification flows with a mock integration.",
                                "Seek authorized partner review before any live dispatch connection.")
                        : List.of("Connect the core processing module to persistence and the user interface.",
                                "Implement logging, retries, and clear error states."),
                List.of("P2: Bounded prototype"),
                "End-to-end demonstration in a controlled environment",
                List.of("Integration tests for normal, degraded, and failure scenarios.",
                        "Privacy and access-control review."),
                gapIds, riskIds);
        BlueprintPhase validation = new BlueprintPhase("P4", "Controlled validation",
                List.of("Run predefined test scenarios against baseline and proposed behavior.",
                        "Measure false positives, false negatives, latency, and usability where relevant.",
                        "Have technical reviewers inspect the trace from evidence to requirement to implementation."),
                List.of("P3: Core functionality and integration"),
                "Evidence-based prototype evaluation and unresolved-risk report",
                List.of("Approved validation protocol.",
                        "Review the same test set across multiple devices or representative inputs.",
                        "Record failures and do not claim unmeasured performance."),
                gapIds, riskIds);
        BlueprintPhase deployment = new BlueprintPhase("P5", "Deployment and refinement",
                List.of("Prepare a limited demo deployment with documented operating constraints.",
                        "Add monitoring, backup, and rollback procedures.",
                        "Resolve high-severity findings before public or operational use."),
                List.of("P4: Controlled validation"),
                "Demonstration-ready system with known limitations",
                List.of("Deployment smoke test.",
                        "Security review.",
                        "Final evidence, limitations, and ownership documentation."),
                gapIds, riskIds);

        return new InnovationBlueprint(
                List.of("Separate evidence collection, semantic interpretation, domain processing, and delivery boundaries.",
                        "Store source references and confidence labels alongside generated interpretations.",
                        "Keep a human-review or safe-failure path for any high-impact automated decision.",
                        "Do not claim verified operational performance without measured test evidence."),
                List.copyOf(stack),
                List.of(requirements, prototype, integration, validation, deployment),
                "Implement one clearly scoped end-to-end prototype for " + idea.coreSolution()
                        + ". Use controlled inputs or consented data, a test harness, and a reviewable output. Defer production integrations until scope, legality, and measured reliability are established.",
                List.of("Expand devices, users, integrations, or automation only after controlled validation.",
                        "Add production monitoring and security hardening before operational deployment."));
    }

    InnovationBlueprint generate(
            IdeaDna idea,
            InnovationOutcome innovation,
            List<InnovationGap> gaps,
            RealityCheck reality,
            ResourceBridgeOutput resources
    ) {
        if (innovation == null || innovation.selected().isEmpty()) {
            return generate(idea, gaps, reality, resources);
        }
        List<InnovationConcept> selected = innovation.selected();
        StringBuilder description = new StringBuilder();
        for (InnovationConcept concept : selected) {
            description.append("- ").append(concept.id()).append(": ")
                    .append(concept.name()).append(". Mechanism: ")
                    .append(ResearchText.compact(concept.mechanism(), 400))
                    .append(". Differentiation: ")
                    .append(ResearchText.compact(concept.whyExistingInsufficient(), 300))
                    .append('\n');
        }
        List<String> gapIds = gaps.stream().map(InnovationGap::id).toList();
        List<String> riskIds = reality.implementationRisks().stream()
                .map(EngineeringRisk::id).toList();
        BlueprintPhase foundation = new BlueprintPhase("P1", "Selected concept foundation",
                List.of("Review each selected concept: problem addressed, mechanism, differentiation, and feasibility."),
                List.of(), "Concept selection rationale and evidence linkage",
                List.of("Confirm the selected concept is not a renamed retrieved approach."),
                gapIds, riskIds);
        BlueprintPhase build = new BlueprintPhase("P2", "Concept implementation",
                List.of("Build the first selected concept prototype with controlled inputs."),
                List.of("P1: Selected concept foundation"),
                "First concept prototype",
                List.of("Run the concept validation test.", "Record false positives and negatives."),
                gapIds, riskIds);
        return new InnovationBlueprint(
                List.of("Derive implementation requirements from the selected concept mechanism rather than generic templates.",
                        "Store source references and confidence labels alongside generated interpretations.",
                        "Keep a human-review or safe-failure path for any high-impact automated decision.",
                        "Do not claim verified operational performance without measured test evidence."),
                List.of("Concept mechanism: " + ResearchText.compact(selected.get(0).mechanism(), 300)),
                List.of(foundation, build),
                "Implement the selected innovation concept using controlled inputs and reviewed sources. "
                        + description,
                List.of("Expand beyond the first selected concept only after controlled validation."));
    }
}
