package com.patentpulse;

import java.util.List;

record ResearchPlan(String problem, String targetUsers, String mechanism, List<String> queries) {}

record AgentReflection(boolean continueResearch, String followupQuery, String reasoning) {}

record EvidenceItem(
        String id,
        String title,
        String source,
        String url,
        String year,
        String description,
        String sourceType,
        String organization,
        String technicalMechanism,
        List<String> authors,
        String doi,
        String publicationDate,
        String filingDate
) {
    EvidenceItem {
        authors = authors == null ? List.of() : List.copyOf(authors);
        doi = doi == null ? "" : doi;
        publicationDate = publicationDate == null ? "" : publicationDate;
        filingDate = filingDate == null ? "" : filingDate;
    }

    EvidenceItem(
            String id,
            String title,
            String source,
            String url,
            String year,
            String description,
            String sourceType,
            String organization,
            String technicalMechanism
    ) {
        this(id, title, source, url, year, description, sourceType, organization,
                technicalMechanism, List.of(), "", "", "");
    }

    EvidenceItem(String id, String title, String source, String url, String year, String description) {
        this(id, title, source, url, year, description, inferSourceType(source), "",
                "", List.of(), "", "", "");
    }

    private static String inferSourceType(String source) {
        if (source == null) return "Research resource";
        String name = source.toLowerCase(java.util.Locale.ROOT);
        if (name.contains("patent")) return "Patent";
        if (name.contains("openalex")) return "Research paper";
        return "Institutional or technical source";
    }
}

record ToolResult(String tool, List<EvidenceItem> evidence, String error) {
    static ToolResult success(String tool, List<EvidenceItem> evidence) {
        return new ToolResult(tool, evidence, null);
    }

    static ToolResult failure(String tool, String error) {
        return new ToolResult(tool, List.of(), error);
    }
}

record ResourceSuggestion(String item, String purpose, String category) {}

record RoadmapStep(String step, String objective, String validation) {}

record FinalAnalysis(
        String executiveSummary,
        List<String> innovationGaps,
        String feasibilityAssessment,
        List<String> technicalRisks,
        List<ResourceSuggestion> resources,
        List<RoadmapStep> roadmap
) {}

record IdeaDna(
        String summary,
        String problem,
        String targetUsers,
        String coreMechanism,
        List<String> researchQueries,
        List<String> existingAlternatives,
        List<String> keyTechnicalComponents,
        List<String> mainInnovationClaims,
        List<String> searchableTechnicalConcepts
        ,
        String valueProposition,
        String coreSolution,
        List<String> explicitInformation,
        List<String> inferredInformation,
        List<String> clarificationNeeded,
        List<IdeaDnaField> fieldClassifications
) {
    IdeaDna(
            String summary,
            String problem,
            String targetUsers,
            String coreMechanism,
            List<String> researchQueries,
            List<String> existingAlternatives,
            List<String> keyTechnicalComponents,
            List<String> mainInnovationClaims,
            List<String> searchableTechnicalConcepts
    ) {
        this(summary, problem, targetUsers, coreMechanism, researchQueries,
                existingAlternatives, keyTechnicalComponents, mainInnovationClaims,
                searchableTechnicalConcepts, "", "", List.of(), List.of(),
                List.of(), List.of());
    }

    IdeaDna(
            String summary,
            String problem,
            String targetUsers,
            String coreMechanism,
            List<String> researchQueries,
            List<String> existingAlternatives,
            List<String> keyTechnicalComponents,
            List<String> mainInnovationClaims,
            List<String> searchableTechnicalConcepts,
            String valueProposition,
            List<String> explicitInformation,
            List<String> inferredInformation,
            List<String> clarificationNeeded,
            List<IdeaDnaField> fieldClassifications
    ) {
        this(summary, problem, targetUsers, coreMechanism, researchQueries,
                existingAlternatives, keyTechnicalComponents, mainInnovationClaims,
                searchableTechnicalConcepts, valueProposition, "",
                explicitInformation, inferredInformation, clarificationNeeded, fieldClassifications);
    }
}

record IdeaDnaField(
        String field,
        String classification,
        String content,
        String rationale
) {}

record PriorArtEntry(
        String evidenceReference,
        String existingApproach,
        String similarity,
        String difference,
        String limitation
) {}

record PriorArtAnalysis(List<PriorArtEntry> approaches, String interpretationNotice) {}

record InnovationGap(
        String id,
        String status,
        String description,
        List<String> evidenceReferences,
        String whyInsufficient,
        String confidence,
        String recommendedDirection
) {}

record EngineeringRisk(String id, String description, String severity) {}

record RealityCheck(
        List<String> requiredTechnologies,
        List<String> hardwareDependencies,
        List<String> softwareDependencies,
        String technicalComplexity,
        String complexityRationale,
        List<EngineeringRisk> implementationRisks,
        List<String> integrationChallenges,
        List<String> securityAndScalabilityConcerns,
        String prototypeFeasibility,
        String feasibilityRationale,
        List<String> realWorldUnknowns
) {}

record ResourceItem(
        String name,
        String category,
        String purpose,
        List<String> alternatives,
        List<String> evidenceReferences,
        List<String> sourceUrls
) {}

record ResourceBridgeOutput(List<ResourceItem> resources, List<String> skillsRequired, String availabilityNotice) {}

record BlueprintPhase(
        String id,
        String title,
        List<String> tasks,
        List<String> dependencies,
        String milestone,
        List<String> testingStrategy,
        List<String> gapReferences,
        List<String> feasibilityReferences
) {}

record InnovationBlueprint(
        List<String> architectureRecommendations,
        List<String> technologyStack,
        List<BlueprintPhase> phases,
        String mvpPlan,
        List<String> futureImprovements
) {}

record EvidenceClassification(
        String retrievedEvidence,
        String aiInterpretation,
        String researchGapHypotheses,
        String engineeringEstimates,
        String recommendations
) {}

record UniqueFeature(
        String name,
        String description,
        String problemSolved,
        String gapAddressed,
        String improvement,
        String implementation,
        String complexity,
        String dependencies,
        String validationMethod,
        String provenance
) {
    UniqueFeature(String name, String description, String problemSolved, String gapAddressed,
                  String improvement, String implementation, String complexity, String dependencies,
                  String validationMethod) {
        this(name, description, problemSolved, gapAddressed, improvement, implementation,
                complexity, dependencies, validationMethod, "BLUEPRINT_INDEPENDENT");
    }

    UniqueFeature(String name, String description, String problemSolved, String gapAddressed,
                  String improvement, String implementation, String complexity, String dependencies) {
        this(name, description, problemSolved, gapAddressed, improvement, implementation,
                complexity, dependencies, "Controlled prototype test against explicitly defined criteria.",
                "BLUEPRINT_INDEPENDENT");
    }
}

record GeminiGap(
        String title,
        String existingApproaches,
        String evidence,
        String unresolved,
        String whyMatters,
        String opportunity,
        String confidence,
        String validation
) {}

record GeminiBlueprint(
        List<String> architectureComponents,
        List<String> architectureDataFlow,
        List<String> technologyStack,
        List<String> modules,
        List<String> roadmap,
        String mvpScope,
        List<String> risks,
        List<String> developmentGuidance
) {}

record GeminiAnalysis(
        String executiveSummary,
        String problemDefinition,
        String existingSolutionsComparison,
        String limitationsAndDrawbacks,
        String innovationOpportunities,
        List<UniqueFeature> uniqueFeatures,
        List<String> technicalRecommendations,
        List<String> risksAndChallenges,
        String evidenceNote,
        List<GeminiGap> innovationGapDetails,
        GeminiBlueprint blueprintDetails
) {
    GeminiAnalysis(String executiveSummary, String problemDefinition,
                   String existingSolutionsComparison, String limitationsAndDrawbacks,
                   String innovationOpportunities, List<UniqueFeature> uniqueFeatures,
                   List<String> technicalRecommendations, List<String> risksAndChallenges,
                   String evidenceNote) {
        this(executiveSummary, problemDefinition, existingSolutionsComparison,
                limitationsAndDrawbacks, innovationOpportunities, uniqueFeatures,
                technicalRecommendations, risksAndChallenges, evidenceNote, List.of(),
                new GeminiBlueprint(List.of(), List.of(), List.of(), List.of(),
                        List.of(), "", List.of(), List.of()));
    }
}

record InnovationConcept(
        String id,
        String name,
        String problemAddressed,
        String concept,
        String mechanism,
        String whyExistingInsufficient,
        String firstPrinciples,
        String crossDomainInspiration,
        String constraintsInverted,
        List<String> components,
        String feasibility,
        List<String> risks,
        List<String> evidenceReferences,
        String noveltyClaim
) {
    InnovationConcept {
        components = components == null ? List.of() : List.copyOf(components);
        risks = risks == null ? List.of() : List.copyOf(risks);
        evidenceReferences = evidenceReferences == null ? List.of() : List.copyOf(evidenceReferences);
    }
}

record ConceptCritique(
        String conceptId,
        String verdict,
        int noveltyScore,
        int mechanismScore,
        int problemScore,
        int feasibilityScore,
        int testabilityScore,
        String reasoning,
        String improvement
) {
    boolean accepted() {
        return "ACCEPT".equalsIgnoreCase(verdict);
    }

    boolean rejected() {
        return "REJECT".equalsIgnoreCase(verdict);
    }
}

record NoveltyAssessment(
        String conceptId,
        String similarityLevel,
        List<String> relatedEvidenceReferences,
        String sharedMechanism,
        String differentiator,
        List<String> evidenceGaps,
        String confidence
) {
    NoveltyAssessment {
        relatedEvidenceReferences = relatedEvidenceReferences == null
                ? List.of() : List.copyOf(relatedEvidenceReferences);
        evidenceGaps = evidenceGaps == null ? List.of() : List.copyOf(evidenceGaps);
    }
}

record InnovationOutcome(
        List<InnovationConcept> generated,
        List<ConceptCritique> critiques,
        List<NoveltyAssessment> screenings,
        List<InnovationConcept> selected,
        String engineNote,
        String creativeProvider
) {
    InnovationOutcome {
        generated = generated == null ? List.of() : List.copyOf(generated);
        critiques = critiques == null ? List.of() : List.copyOf(critiques);
        screenings = screenings == null ? List.of() : List.copyOf(screenings);
        selected = selected == null ? List.of() : List.copyOf(selected);
    }

    static InnovationOutcome empty(String note) {
        return new InnovationOutcome(List.of(), List.of(), List.of(), List.of(), note, "");
    }
}

record ModuleOutput(String title, String content, String status) {}

record ReportSection(String title, String content, String status) {}

record ExcludedEvidence(
        String reference,
        String title,
        String source,
        String url,
        String sourceType,
        int relevanceScore,
        String reason
) {}

record QualityMetrics(
        String evidenceRelevance,
        String patentCoverage,
        String sourceDiversity,
        String scientificPlausibility,
        String conceptDifferentiation,
        String criticConfidence,
        String feasibilityEvidence,
        boolean innovationGenerationSuccess,
        String scoringCriteria
) {}

record ResearchReport(
        IdeaDna ideaDna,
        List<EvidenceItem> priorArt,
        List<String> innovationGaps,
        String feasibilityAssessment,
        List<String> technicalRisks,
        List<ResourceSuggestion> resources,
        List<RoadmapStep> roadmap,
        String estimatedPrototypeCostRange,
        String costEstimateBasis,
        List<AgentStep> trace,
        List<String> warnings,
        String analysisMode,
        PriorArtAnalysis priorArtAnalysis,
        List<InnovationGap> gapAnalysis,
        RealityCheck realityCheck,
        ResourceBridgeOutput resourceBridge,
        InnovationBlueprint blueprint,
        List<ToolExecution> toolExecutions,
        List<WorkflowEvent> workflowEvents,
        int researchIterations,
        EvidenceClassification evidenceClassification,
        GeminiAnalysis geminiAnalysis,
        InnovationOutcome innovation,
        List<ExcludedEvidence> excludedEvidence,
        QualityMetrics qualityMetrics
) {
    ResearchReport(
            IdeaDna ideaDna, List<EvidenceItem> priorArt, List<String> innovationGaps,
            String feasibilityAssessment, List<String> technicalRisks, List<ResourceSuggestion> resources,
            List<RoadmapStep> roadmap, String estimatedPrototypeCostRange, String costEstimateBasis,
            List<AgentStep> trace, List<String> warnings, String analysisMode,
            PriorArtAnalysis priorArtAnalysis, List<InnovationGap> gapAnalysis, RealityCheck realityCheck,
            ResourceBridgeOutput resourceBridge, InnovationBlueprint blueprint, List<ToolExecution> toolExecutions,
            List<WorkflowEvent> workflowEvents, int researchIterations,
            EvidenceClassification evidenceClassification, GeminiAnalysis geminiAnalysis,
            InnovationOutcome innovation
    ) {
        this(ideaDna, priorArt, innovationGaps, feasibilityAssessment, technicalRisks, resources,
                roadmap, estimatedPrototypeCostRange, costEstimateBasis, trace, warnings, analysisMode,
                priorArtAnalysis, gapAnalysis, realityCheck, resourceBridge, blueprint, toolExecutions,
                workflowEvents, researchIterations, evidenceClassification, geminiAnalysis, innovation,
                List.of(), null);
    }
}

record AgentStep(int iteration, String phase, String detail, int evidenceCount) {}

record ToolExecution(String tool, String query, int resultsReceived, String status, String error) {}

record WorkflowEvent(
        long sequence,
        String timestamp,
        int iteration,
        String stage,
        String action,
        String tool,
        String query,
        int resultsReceived,
        String observation,
        String repeatReason,
        String status
) {}

record ResearchRequest(String idea) {}

record ApiError(String code, String error) {}

record ResearchJobAccepted(String jobId, String status) {}

record ResearchJobSnapshot(
        String jobId,
        String status,
        String currentStage,
        List<WorkflowEvent> events,
        ResearchReport report,
        String error
) {}
