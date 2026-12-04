package com.patentpulse;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

final class AgentOrchestrator {
    private static final int DEFAULT_MAX_RESEARCH_ITERATIONS = 3;
    private static final int MAX_ALLOWED_RESEARCH_ITERATIONS = 5;
    private static final String COST_NOT_ESTIMATED = "Not estimated";
    private static final String COST_BASIS = "No verified supplier pricing source is integrated.";

    private final RetrievalProvider webRetrieval;
    private final AiProviderRouter aiProviders;
    private final IdeaDnaAnalyzer ideaDnaAnalyzer;
    private final PriorArtIntelligence priorArtIntelligence;
    private final InnovationGapMapper gapMapper;
    private final RealityCheckEngine realityCheckEngine;
    private final ResourceBridge resourceBridge;
    private final InnovationBlueprintGenerator blueprintGenerator;
    private final NoveltyScreeningEngine noveltyScreeningEngine;
    private final InnovationCritic innovationCritic;
    private final int maxResearchIterations;

    AgentOrchestrator() {
        this(defaultDependencies());
    }

    private AgentOrchestrator(Dependencies dependencies) {
        this(dependencies.webRetrieval(), dependencies.openAlex(), dependencies.crossref(),
                dependencies.googlePatents(), dependencies.aiProviders(), configuredMaxIterations());
    }

    AgentOrchestrator(JinaSearchTool jina, OpenAlexTool openAlex, GooglePatentsTool googlePatents) {
        this(jina, openAlex, null, googlePatents,
                new AiProviderRouter(List.of(new GeminiClient(
                        HttpClient.newHttpClient(), new GeminiConfig("", "", "", "")))),
                DEFAULT_MAX_RESEARCH_ITERATIONS);
    }

    AgentOrchestrator(
            JinaSearchTool jina,
            OpenAlexTool openAlex,
            GooglePatentsTool googlePatents,
            int maxResearchIterations
    ) {
        this(jina, openAlex, null, googlePatents,
                new AiProviderRouter(List.of(new GeminiClient(
                        HttpClient.newHttpClient(), new GeminiConfig("", "", "", "")))),
                maxResearchIterations);
    }

    AgentOrchestrator(
            JinaSearchTool jina,
            OpenAlexTool openAlex,
            CrossrefTool crossref,
            GooglePatentsTool googlePatents,
            int maxResearchIterations
    ) {
        this(jina, openAlex, crossref, googlePatents,
                new AiProviderRouter(List.of(new GeminiClient(
                        HttpClient.newHttpClient(), new GeminiConfig("", "", "", "")))),
                maxResearchIterations);
    }

    AgentOrchestrator(
            JinaSearchTool jina,
            OpenAlexTool openAlex,
            CrossrefTool crossref,
            GooglePatentsTool googlePatents,
            GeminiClient gemini,
            int maxResearchIterations
    ) {
        this(jina, openAlex, crossref, googlePatents,
                new AiProviderRouter(List.of(gemini)), maxResearchIterations);
    }

    AgentOrchestrator(
            JinaSearchTool jina,
            OpenAlexTool openAlex,
            CrossrefTool crossref,
            GooglePatentsTool googlePatents,
            AiProviderRouter aiProviders,
            int maxResearchIterations
    ) {
        this((RetrievalProvider) jina, openAlex, crossref, googlePatents, aiProviders, maxResearchIterations);
    }

    AgentOrchestrator(
            RetrievalProvider webRetrieval,
            OpenAlexTool openAlex,
            CrossrefTool crossref,
            GooglePatentsTool googlePatents,
            AiProviderRouter aiProviders,
            int maxResearchIterations
    ) {
        if (maxResearchIterations < 1 || maxResearchIterations > MAX_ALLOWED_RESEARCH_ITERATIONS) {
            throw new IllegalArgumentException("Research iteration limit must be between 1 and "
                    + MAX_ALLOWED_RESEARCH_ITERATIONS + ".");
        }
        this.webRetrieval = webRetrieval;
        this.aiProviders = aiProviders;
        this.maxResearchIterations = maxResearchIterations;
        this.ideaDnaAnalyzer = new IdeaDnaAnalyzer();
        this.priorArtIntelligence = new PriorArtIntelligence(webRetrieval, openAlex, crossref, googlePatents);
        this.gapMapper = new InnovationGapMapper();
        this.realityCheckEngine = new RealityCheckEngine();
        this.resourceBridge = new ResourceBridge();
        this.blueprintGenerator = new InnovationBlueprintGenerator();
        this.noveltyScreeningEngine = new NoveltyScreeningEngine();
        this.innovationCritic = new InnovationCritic();
    }

    JinaStatus checkJinaAvailability() {
        ProviderStatus status = webRetrieval.checkProviderAvailability();
        return new JinaStatus(status.configured(), status.available(), status.message());
    }

    GeminiStatus checkGeminiAvailability() {
        return aiProviders.checkGeminiAvailability();
    }

    List<ProviderStatus> checkAiProvidersAvailability() {
        return aiProviders.checkAvailability();
    }

    ProviderStatus checkWebRetrievalAvailability() {
        return webRetrieval.checkProviderAvailability();
    }

    ResearchReport research(String rawIdea) throws IOException, InterruptedException {
        return research(rawIdea, ignored -> {});
    }

    ResearchReport research(String rawIdea, Consumer<WorkflowEvent> eventConsumer)
            throws IOException, InterruptedException {
        String idea = validateIdea(rawIdea);
        ResearchWorkflowState state = new ResearchWorkflowState(eventConsumer);
        state.emit(0, "PLAN", "workflow_started", "", "", 0,
                "Starting semantic and evidence research workflow.", "", "started");
        state.emit(0, "IDEA_DNA", "stage_started", "", "", 0,
                "Interpreting the complete idea with a configured AI provider or transparent fallback.",
                "", "started");
        if (aiProviders.configured()) {
            try {
                ProviderResult<IdeaDna> ideaResult = aiProviders.analyzeIdeaDna(idea);
                state.ideaDna = ideaResult.value();
                state.activeAiProvider = ideaResult.provider();
                state.aiSuccessful = true;
                state.warnings.addAll(ideaResult.fallbackFailures());
                state.toolExecutions.add(new ToolExecution(ideaResult.provider(), "Semantic Idea DNA analysis",
                        1, "completed", null));
                state.emit(0, "IDEA_DNA", "stage_completed", ideaResult.provider(), "",
                        0, "The configured AI provider interpreted the complete submitted idea.", "", "completed");
            } catch (IOException | InterruptedException | RuntimeException exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                String message = safeErrorMessage(exception, "AI idea analysis was unavailable.");
                state.ideaDna = ideaDnaAnalyzer.analyze(idea);
                state.warnings.add("AI idea analysis unavailable: " + message);
                state.toolExecutions.add(new ToolExecution("AI provider", "Semantic Idea DNA analysis",
                        0, "failed", message));
                state.emit(0, "IDEA_DNA", "stage_completed", "", "",
                        0, "Using the transparent deterministic Idea DNA fallback.", "", "completed");
            }
        } else {
            state.ideaDna = ideaDnaAnalyzer.analyze(idea);
            state.emit(0, "IDEA_DNA", "stage_completed", "", "",
                    0, "Using the transparent deterministic Idea DNA fallback.", "", "completed");
        }
        Set<String> seenQueries = new LinkedHashSet<>();
        List<String> pendingQueries = state.ideaDna.researchQueries();
        if (state.ideaDna.summary().startsWith("AI semantic interpretation")) {
            state.warnings.add(state.activeAiProvider + " generated the semantic Idea DNA and focused research queries.");
            state.emit(0, "PLAN", "ai_idea_dna", state.activeAiProvider,
                    String.join(" | ", pendingQueries), 0,
                    state.activeAiProvider + " interpreted the complete idea and generated its research framing.",
                    "", "completed");
        }

        for (int iteration = 1; iteration <= maxResearchIterations; iteration++) {
            state.iterations = iteration;
            state.emit(iteration, "ACT", "search_batch_started", "", "", state.evidence.size(),
                    "Executing the configured web retrieval, academic search, and patent sources for the planned queries.", "", "started");
            for (String query : pendingQueries) {
                String normalizedQuery = normalizeQuery(query);
                if (!seenQueries.add(normalizedQuery)) {
                    continue;
                }
                SearchBatch batch = priorArtIntelligence.search(normalizedQuery);
                state.toolExecutions.addAll(batch.executions());
                state.warnings.addAll(batch.warnings());
                for (ToolExecution execution : batch.executions()) {
                    state.emit(iteration, "ACT", "tool_completed", execution.tool(), normalizedQuery,
                            execution.resultsReceived(),
                            execution.error() == null ? "Tool returned retrieved records."
                                    : "Tool failed: " + execution.error(),
                            "", execution.status());
                }
                state.evidence.addAll(batch.evidence());
            }
            state.evidence = new ArrayList<>(PriorArtIntelligence.deduplicate(state.evidence));
            state.emit(iteration, "OBSERVE", "evidence_observed", "", "", state.evidence.size(),
                    "Observed " + state.evidence.size() + " unique retrieved records after normalization and deduplication.",
                    "", "completed");
            if (iteration == maxResearchIterations) {
                state.emit(iteration, "REPEAT", "search_stopped", "", "", state.evidence.size(),
                        "No further search was run.", "Configured iteration limit reached.", "stopped");
                break;
            }

            int currentIteration = iteration;
            RepeatDecision decision = stage(state, "REASON", iteration,
                    "Reviewing observed evidence coverage and the configured iteration bound.",
                    () -> decideResearch(state, currentIteration));
            String followup = normalizeQuery(decision.query());
            if (!decision.repeat()) {
                state.emit(iteration, "REPEAT", "search_stopped", "", "", state.evidence.size(),
                        "The deterministic search rule stopped further retrieval.", decision.reason(), "stopped");
                break;
            }
            if (followup.isBlank() || seenQueries.contains(followup)) {
                String reason = followup.isBlank() ? "No usable follow-up query was produced."
                        : "The follow-up query duplicated an earlier search.";
                state.emit(iteration, "REPEAT", "search_stopped", "", followup, state.evidence.size(),
                        "The workflow did not repeat a search.", reason, "stopped");
                break;
            }
            state.emit(iteration, "REPEAT", "search_repeated", "", followup, state.evidence.size(),
                    "The deterministic rule selected an additional targeted search.", decision.reason(), "continued");
            pendingQueries = List.of(followup);
        }
        state.rawRetrievedCount = state.evidence.size();
        PriorArtIntelligence.PriorArtSelection selection =
                PriorArtIntelligence.selectRelevantWithAudit(state.ideaDna, state.evidence);
        state.evidence = new ArrayList<>(selection.selected());
        state.excludedEvidence = selection.excluded();
        state.emit(state.iterations, "OBSERVE", "top_sources_selected", "", "",
                state.evidence.size(),
                "Selected " + state.evidence.size() + " relevant source(s); excluded "
                        + state.excludedEvidence.size() + " irrelevant or lower-ranked record(s).",
                "", "completed");

        state.ideaDna = new IdeaDna(state.ideaDna.summary(), state.ideaDna.problem(), state.ideaDna.targetUsers(),
                state.ideaDna.coreMechanism(), List.copyOf(seenQueries), state.ideaDna.existingAlternatives(),
                state.ideaDna.keyTechnicalComponents(), state.ideaDna.mainInnovationClaims(),
                state.ideaDna.searchableTechnicalConcepts(),
                state.ideaDna.valueProposition(),
                state.ideaDna.coreSolution(),
                state.ideaDna.explicitInformation(),
                state.ideaDna.inferredInformation(),
                state.ideaDna.clarificationNeeded(),
                state.ideaDna.fieldClassifications());
        state.priorArtAnalysis = stage(state, "PRIOR_ART", state.iterations,
                "Comparing retrieved titles and snippets using transparent keyword-overlap heuristics.",
                () -> priorArtIntelligence.analyze(state.ideaDna, state.evidence));
        state.gapAnalysis = stage(state, "INNOVATION_GAP", state.iterations,
                "Creating low-confidence research hypotheses only when source records exist.",
                () -> gapMapper.map(state.ideaDna, state.priorArtAnalysis, state.evidence));
        state.realityCheck = stage(state, "REALITY_CHECK", state.iterations,
                "Applying qualitative engineering rules; no experimental results are inferred.",
                () -> realityCheckEngine.evaluate(state.ideaDna, state.gapAnalysis));
        retrieveResources(state);
        state.resourceBridge = stage(state, "RESOURCEBRIDGE", state.iterations,
                "Linking recommendations only to resource references retrieved from the web.",
                () -> resourceBridge.identify(state.ideaDna, state.gapAnalysis, state.realityCheck,
                        state.evidence, state.resourceEvidence));
        state.innovation = InnovationOutcome.empty("The divergent innovation stage did not run.");
        if (aiProviders.configured()) {
            state.emit(state.iterations, "DIVERGENT", "divergent_stage_started", "AI provider", "",
                    state.evidence.size(),
                    "Requesting independently generated innovation concepts from the creative provider.",
                    "", "started");
            try {
                state.innovation = divergentStages(state, idea);
                state.emit(state.iterations, "DIVERGENT", "divergent_stage_completed", "AI provider", "",
                        state.evidence.size(),
                        "Generated, screened, critiqued, and selected divergent innovation concepts.",
                        "", "completed");
            } catch (IOException | InterruptedException | RuntimeException exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                String message = safeErrorMessage(exception, "Divergent innovation generation was unavailable.");
                state.innovation = InnovationOutcome.empty(
                        "FAILED: Divergent innovation generation failed (" + message + "). No validated concepts were selected.");
                state.warnings.add("Divergent innovation generation failed: " + message);
                state.emit(state.iterations, "DIVERGENT", "divergent_stage_failed", "AI provider", "",
                        state.evidence.size(),
                        "Divergent innovation generation failed; no validated concepts were selected.",
                        message, "failed");
            }
        }
        state.blueprint = stage(state, "BLUEPRINT", state.iterations,
                "Building the implementation blueprint from the selected differentiated concepts.",
                () -> blueprintGenerator.generate(
                        state.ideaDna, state.innovation, state.gapAnalysis, state.realityCheck, state.resourceBridge));

        if (aiProviders.configured()) {
            state.emit(state.iterations, "SYNTHESIZE", "ai_analysis_started", "AI provider", "",
                    state.evidence.size(), "Requesting structured AI interpretation of retrieved evidence.",
                    "", "started");
            try {
                ProviderResult<GeminiAnalysis> result = aiProviders.analyze(
                        idea, state.ideaDna, state.priorArtAnalysis, state.evidence, state.gapAnalysis,
                        state.realityCheck, state.resourceBridge, state.blueprint, state.innovation);
                state.geminiAnalysis = result.value();
                applyGeminiStructuredAnalysis(state);
                state.aiSuccessful = true;
                state.activeAiProvider = result.provider();
                state.warnings.addAll(result.fallbackFailures());
                state.toolExecutions.add(new ToolExecution(result.provider(), "Structured evidence analysis",
                        state.evidence.size(), "completed", null));
                state.emit(state.iterations, "SYNTHESIZE", "ai_analysis_completed", result.provider(), "",
                        state.evidence.size(), result.provider() + " returned a structured interpretation.",
                        "", "completed");
            } catch (IOException | InterruptedException | RuntimeException exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                String message = safeErrorMessage(exception, "AI analysis was unavailable.");
                state.warnings.add("AI analysis unavailable: " + message);
                state.toolExecutions.add(new ToolExecution("AI provider", "Structured evidence analysis",
                        0, "failed", message));
                state.emit(state.iterations, "SYNTHESIZE", "ai_analysis_failed", "AI provider", "",
                        state.evidence.size(), "AI failed; retaining source-backed deterministic analysis.",
                        "", "failed");
                state.aiSuccessful = false;
                state.geminiAnalysis = fallbackGeminiAnalysis(state);
            }
        } else {
            state.geminiAnalysis = fallbackGeminiAnalysis(state);
        }

        if (state.evidence.isEmpty()) {
            state.warnings.add("No records were retrieved. Do not interpret this as evidence that no prior art exists.");
        } else if (state.evidence.stream().noneMatch(item -> "Patent".equalsIgnoreCase(item.sourceType()))) {
            state.warnings.add("No patent records were retrieved for this query; prior-art analysis relies on scholarly and web sources and is not a substitute for a formal patent search.");
        }
        state.warnings.add("Retrieval sources provide evidence; configured AI providers provide interpretation where available. Deterministic modules remain traceable fallbacks.");
        state.warnings.add("Research coverage is limited to queried sources and search terms; this is not a legal patentability opinion.");
        Set<String> uniqueWarnings = new LinkedHashSet<>(state.warnings);
        state.warnings.clear();
        state.warnings.addAll(uniqueWarnings);

        state.emit(state.iterations, "SYNTHESIZE", "report_synthesized", "", "", state.evidence.size(),
                "Combined retrieved facts with explicitly labeled deterministic analysis, hypotheses, estimates, and recommendations.",
                "", "completed");
        return state.toReport();
    }

    private InnovationOutcome divergentStages(ResearchWorkflowState state, String idea)
            throws IOException, InterruptedException {
        ProviderResult<List<InnovationConcept>> diverger = aiProviders.diverge(
                idea, state.ideaDna, state.gapAnalysis, state.evidence, CREATIVE_CONCEPT_COUNT);
        List<InnovationConcept> concepts = diverger.value() == null ? List.of() : diverger.value();
        if (concepts.isEmpty()) {
            return InnovationOutcome.empty("Divergent generation returned no usable concepts.");
        }
        state.toolExecutions.add(new ToolExecution(diverger.provider(), "Divergent innovation generation",
                concepts.size(), "completed", null));
        List<NoveltyAssessment> screenings = new ArrayList<>();
        for (InnovationConcept concept : concepts) {
            screenings.add(noveltyScreeningEngine.screen(concept, state.evidence));
        }
        List<ConceptCritique> critiques = new ArrayList<>();
        try {
            ProviderResult<List<ConceptCritique>> criticResult = aiProviders.critique(
                    idea, concepts, state.evidence);
            if (criticResult.value() != null) {
                critiques = criticResult.value();
            }
        } catch (IOException | InterruptedException | RuntimeException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            critiques = new ArrayList<>();
        }
        List<InnovationConcept> refined = concepts;
        try {
            ProviderResult<List<InnovationConcept>> refinementResult = aiProviders.refine(
                    idea, concepts, critiques, state.evidence);
            if (refinementResult.value() != null && !refinementResult.value().isEmpty()) {
                refined = refinementResult.value();
            }
        } catch (IOException | InterruptedException | RuntimeException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            refined = concepts;
        }
        List<InnovationConcept> selected = innovationCritic.select(refined, critiques);
        String engineNote = selected.isEmpty()
                ? "No concept survived the innovation critic; the workflow retained the refined candidates for transparency."
                : "The innovation critic retained the accepted concept set for the final blueprint.";
        return new InnovationOutcome(List.copyOf(concepts), List.copyOf(critiques), List.copyOf(screenings),
                selected, engineNote, diverger.provider());
    }

    private void retrieveResources(ResearchWorkflowState state) {
        String query = normalizeQuery(resourceBridge.resourceSearchQuery(state.ideaDna));
        if (query.isBlank()) return;
        state.emit(state.iterations, "ACT", "resource_search_started", webRetrieval.name(), query,
                0, "Searching for official documentation, APIs, datasets, and technical tools.", "", "started");
        ToolResult result = webRetrieval.search(query);
        boolean failed = result.error() != null && !result.error().isBlank();
        state.resourceEvidence = failed ? List.of() : result.evidence();
        state.toolExecutions.add(new ToolExecution(result.tool(), query, result.evidence().size(),
                failed ? "failed" : "completed", result.error()));
        if (failed) state.warnings.add(result.error());
        state.emit(state.iterations, "ACT", "resource_search_completed", result.tool(), query,
                result.evidence().size(),
                failed ? "Resource search failed: " + result.error()
                        : "Retrieved " + result.evidence().size() + " resource search result(s).",
                "", failed ? "failed" : "completed");
    }

    private RepeatDecision decideResearch(ResearchWorkflowState state, int iteration)
            throws IOException, InterruptedException {
        if (!aiProviders.configured()) {
            return priorArtIntelligence.decideRepeat(
                    state.ideaDna, state.evidence, iteration, maxResearchIterations);
        }
        state.emit(iteration, "REASON", "ai_reflection_started", "AI provider", "",
                state.evidence.size(), "Requesting an evidence-coverage decision from the configured AI provider.",
                "", "started");
        try {
            ProviderResult<AgentReflection> result = aiProviders.reflectOnResearch(
                    state.ideaDna, state.evidence, iteration, maxResearchIterations);
            AgentReflection reflection = result.value();
            state.activeAiProvider = result.provider();
            state.warnings.addAll(result.fallbackFailures());
            state.toolExecutions.add(new ToolExecution(result.provider(), "Evidence coverage reflection",
                    state.evidence.size(), "completed", null));
            state.emit(iteration, "REASON", "ai_reflection_completed", result.provider(), "",
                    state.evidence.size(), reflection.reasoning(), "", "completed");
            return new RepeatDecision(reflection.continueResearch(),
                    reflection.followupQuery(), reflection.reasoning());
        } catch (IOException | InterruptedException | RuntimeException exception) {
            String message = safeErrorMessage(exception, "AI evidence reflection was unavailable.");
            state.toolExecutions.add(new ToolExecution("AI provider", "Evidence coverage reflection",
                    0, "failed", message));
            state.warnings.add("AI research reasoning unavailable: " + message);
            state.emit(iteration, "REASON", "ai_reflection_failed", "AI provider", "",
                    state.evidence.size(), "AI reflection failed; using the bounded deterministic search rule.",
                    message, "failed");
            return priorArtIntelligence.decideRepeat(
                    state.ideaDna, state.evidence, iteration, maxResearchIterations);
        }
    }

    private static void applyGeminiStructuredAnalysis(ResearchWorkflowState state) {
        GeminiAnalysis analysis = state.geminiAnalysis;
        if (analysis == null) return;
        if (!analysis.uniqueFeatures().isEmpty() && state.innovation != null) {
            List<UniqueFeature> tagged = new ArrayList<>(analysis.uniqueFeatures().size());
            for (UniqueFeature feature : analysis.uniqueFeatures()) {
                tagged.add(new UniqueFeature(
                        feature.name(), feature.description(), feature.problemSolved(),
                        feature.gapAddressed(), feature.improvement(), feature.implementation(),
                        feature.complexity(), feature.dependencies(), feature.validationMethod(),
                        classifyFeatureProvenance(feature.name(), state.innovation)));
            }
            state.geminiAnalysis = new GeminiAnalysis(
                    analysis.executiveSummary(), analysis.problemDefinition(),
                    analysis.existingSolutionsComparison(), analysis.limitationsAndDrawbacks(),
                    analysis.innovationOpportunities(), List.copyOf(tagged),
                    analysis.technicalRecommendations(), analysis.risksAndChallenges(),
                    analysis.evidenceNote(), analysis.innovationGapDetails(), analysis.blueprintDetails());
        }
        if (!analysis.innovationGapDetails().isEmpty()) {
            List<String> evidenceRefs = state.evidence.stream()
                    .limit(6).map(PriorArtIntelligence::reference).distinct().toList();
            List<InnovationGap> gaps = new ArrayList<>();
            int index = 1;
            for (GeminiGap detail : analysis.innovationGapDetails()) {
                if (detail.title().isBlank() && detail.unresolved().isBlank()) continue;
                gaps.add(new InnovationGap(
                        "G" + index++,
                        "RESEARCH_HYPOTHESIS",
                        detail.title().isBlank()
                                ? detail.unresolved()
                                : detail.title() + ": " + detail.unresolved(),
                        evidenceRefs,
                        detail.evidence().isBlank()
                                ? "Supporting evidence is limited to the selected source excerpts; detailed source review is required."
                                : detail.evidence(),
                        detail.confidence().isBlank() ? "LOW" : detail.confidence().toUpperCase(),
                        detail.opportunity().isBlank() ? detail.validation() : detail.opportunity()));
            }
            if (!gaps.isEmpty()) {
                state.gapAnalysis = List.copyOf(gaps);
            }
        }

        GeminiBlueprint details = analysis.blueprintDetails();
        if (details == null) return;
        boolean hasBlueprint = !details.architectureComponents().isEmpty()
                || !details.technologyStack().isEmpty() || !details.modules().isEmpty()
                || !details.roadmap().isEmpty();
        if (!hasBlueprint) return;
        List<String> gapIds = state.gapAnalysis.stream().map(InnovationGap::id).toList();
        List<String> riskIds = state.realityCheck.implementationRisks().stream()
                .map(EngineeringRisk::id).toList();
        List<BlueprintPhase> phases = new ArrayList<>();
        for (int i = 0; i < details.roadmap().size(); i++) {
            String phaseText = details.roadmap().get(i);
            phases.add(new BlueprintPhase(
                    "P" + (i + 1),
                    "Implementation phase " + (i + 1),
                    List.of(phaseText),
                    i == 0 ? List.of() : List.of("P" + i),
                    "Demonstrable progress for this phase",
                    List.of("Test against the acceptance criteria defined for this phase."),
                    gapIds,
                    riskIds));
        }
        if (phases.isEmpty()) {
            phases = state.blueprint.phases();
        }
        List<String> architecture = new ArrayList<>();
        architecture.addAll(details.architectureComponents());
        architecture.addAll(details.architectureDataFlow());
        architecture.addAll(details.modules());
        List<String> aiRisks = new ArrayList<>();
        aiRisks.addAll(details.risks());
        state.blueprint = new InnovationBlueprint(
                architecture,
                details.technologyStack(),
                phases,
                details.mvpScope(),
                mergeDevelopmentGuidance(details.developmentGuidance(), aiRisks));
    }

    private static String classifyFeatureProvenance(String featureName, InnovationOutcome innovation) {
        if (featureName == null || featureName.isBlank() || innovation.selected().isEmpty()) {
            return "BLUEPRINT_INDEPENDENT";
        }
        String normalized = featureName.trim().toLowerCase(java.util.Locale.ROOT);
        for (InnovationConcept concept : innovation.selected()) {
            String conceptName = concept.name() == null ? "" : concept.name().trim().toLowerCase(java.util.Locale.ROOT);
            if (!conceptName.isBlank() && (normalized.equals(conceptName)
                    || normalized.contains(conceptName) || conceptName.contains(normalized))) {
                boolean accepted = innovation.critiques().stream()
                        .anyMatch(c -> c.conceptId().equals(concept.id()) && c.accepted());
                return accepted ? "CRITIC_RETAINED" : "CRITIC_REVISED";
            }
        }
        return "BLUEPRINT_INDEPENDENT";
    }

    private static List<String> mergeDevelopmentGuidance(List<String> developmentGuidance, List<String> aiRisks) {
        List<String> guidance = new ArrayList<>(developmentGuidance);
        for (String risk : aiRisks) {
            guidance.add("AI-flagged risk: " + risk);
        }
        return List.copyOf(guidance.stream().distinct().toList());
    }

    private static GeminiAnalysis fallbackGeminiAnalysis(ResearchWorkflowState state) {
        List<UniqueFeature> features = new ArrayList<>();
        String gapContext = state.gapAnalysis.isEmpty()
                ? "No sufficient retrieved evidence is available to identify a grounded feature gap."
                : state.gapAnalysis.get(0).description();
        String sourceSummary = state.evidence.isEmpty()
                ? "No usable source records were retrieved."
                : "The report is grounded in " + state.evidence.size()
                        + " selected source record(s): " + state.evidence.stream()
                        .limit(3).map(EvidenceItem::title).filter(title -> title != null && !title.isBlank())
                        .distinct().toList();
        features.add(new UniqueFeature(
                "Evidence-calibrated decision display",
                "Present verified source findings, AI-style interpretations, and unresolved assumptions in separate, traceable blocks.",
                "Reduces unsupported conclusions and makes each report claim reviewable.",
                gapContext,
                "Makes uncertainty visible while preserving the practical value of the analysis.",
                "Attach source references to findings and require an evidence status for every comparison.",
                "Low",
                "Retrieval sources; report data model",
                "Review source links and verify each finding against the original page.",
                "SPECULATIVE_FALLBACK"));
        features.add(new UniqueFeature(
                "Human-confirmed safety workflow",
                "Require explicit review before any high-impact or emergency action.",
                "Reduces the consequences of false positives and unreliable automated decisions.",
                gapContext,
                "Adds a practical human-safety boundary around uncertain automation.",
                "Use explicit confirmation states, audit logs, fallbacks, and authorization checks.",
                "Medium",
                "Validation protocol; role-based access; notification or integration adapters",
                "Test false-positive, offline, and delayed-response scenarios.",
                "SPECULATIVE_FALLBACK"));
        features.add(new UniqueFeature(
                "Controlled evaluation console",
                "Run representative cases and record false positives, false negatives, latency, and operating conditions.",
                "Produces evidence for feasibility rather than relying only on qualitative claims.",
                gapContext,
                "Supports repeatable validation and evidence-based iteration.",
                "Build labeled test sets, scenario runners, metrics, and exportable reports.",
                "Medium",
                "Lawful datasets; test protocol; mobile or sensor infrastructure",
                "Compare controlled baseline behavior with the proposed implementation.",
                "SPECULATIVE_FALLBACK"));
        String evidenceNote = state.evidence.isEmpty()
                ? "Insufficient evidence was retrieved. Configured AI providers are unavailable, so no generative unsupported conclusions were added."
                : "Configured AI providers are unavailable. This section uses selected retrieved records and transparent, source-linked deterministic analysis. AI substitution was not performed.";
        return new GeminiAnalysis(
                sourceSummary + " " + state.ideaDna.coreSolution()
                        + " is compared with the selected records; differences and limitations remain hypotheses until the official sources are reviewed.",
                state.ideaDna.problem(),
                "The available records are compared only at the level supported by their titles and excerpts. Exact mechanisms, measured advantages, and documented limitations require source review.",
                "The excerpts do not establish an end-to-end implementation, measured performance, or absence of alternatives.",
                "Differentiate the proposed project by evidence-grounded validation, human oversight, traceability, and a clearly scoped operating domain.",
                List.copyOf(features),
                state.resourceBridge.skillsRequired(),
                state.realityCheck.integrationChallenges(),
                evidenceNote);
    }

    static String validateIdea(String rawIdea) {
        String idea = rawIdea == null ? "" : rawIdea.trim();
        if (idea.length() < 12) {
            throw new IllegalArgumentException("Describe the idea in at least 12 characters.");
        }
        if (idea.length() > 2000) {
            throw new IllegalArgumentException("Keep the idea under 2,000 characters.");
        }
        return idea;
    }

    private static final int CREATIVE_CONCEPT_COUNT = 5;

    private static Dependencies defaultDependencies() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        AiProviderRouter aiProviders = new AiProviderRouter(List.of(
                new GroqClient(http, GroqConfig.load()),
                new GeminiClient(http, GeminiConfig.load())));
        return new Dependencies(new RetrievalRouter(List.of(
                        new TavilySearchTool(http, TavilyConfig.load()),
                        new TavilySearchTool(http, TavilyConfig.load(), true),
                        new JinaSearchTool(http, JinaConfig.load()))),
                new OpenAlexTool(http), new CrossrefTool(http), new GooglePatentsTool(http), aiProviders);
    }

    private static String safeErrorMessage(Exception exception, String fallback) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? fallback
                : message.length() > 400 ? message.substring(0, 400) : message;
    }

    private static int configuredMaxIterations() {
        return configuredMaxIterations(System.getenv());
    }

    static int configuredMaxIterations(Map<String, String> environment) {
        String configured = environment.getOrDefault("RESEARCH_MAX_ITERATIONS",
                Integer.toString(DEFAULT_MAX_RESEARCH_ITERATIONS));
        try {
            int iterations = Integer.parseInt(configured.trim());
            if (iterations < 1 || iterations > MAX_ALLOWED_RESEARCH_ITERATIONS) {
                throw new IllegalArgumentException("RESEARCH_MAX_ITERATIONS must be between 1 and "
                        + MAX_ALLOWED_RESEARCH_ITERATIONS + ".");
            }
            return iterations;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("RESEARCH_MAX_ITERATIONS must be a whole number.", exception);
        }
    }

    private <T> T stage(
            ResearchWorkflowState state,
            String stage,
            int iteration,
            String description,
            CheckedSupplier<T> action
    ) throws IOException, InterruptedException {
        state.emit(iteration, stage, "stage_started", "", "", state.evidence.size(),
                description, "", "started");
        try {
            T result = action.get();
            state.emit(iteration, stage, "stage_completed", "", "", state.evidence.size(),
                    description, "", "completed");
            return result;
        } catch (IOException | InterruptedException exception) {
            state.emit(iteration, stage, "stage_failed", "", "", state.evidence.size(),
                    "Stage failed: " + exception.getMessage(), "", "failed");
            throw exception;
        } catch (RuntimeException exception) {
            state.emit(iteration, stage, "stage_failed", "", "", state.evidence.size(),
                    "Stage failed: " + exception.getMessage(), "", "failed");
            throw exception;
        }
    }

    private static String normalizeQuery(String query) {
        return query == null ? "" : query.trim().replaceAll("\\s+", " ");
    }

    @FunctionalInterface
    private interface CheckedSupplier<T> {
        T get() throws IOException, InterruptedException;
    }

    private record Dependencies(
            RetrievalProvider webRetrieval,
            OpenAlexTool openAlex,
            CrossrefTool crossref,
            GooglePatentsTool googlePatents,
            AiProviderRouter aiProviders
    ) {}

    private static final class ResearchWorkflowState {
        private final Consumer<WorkflowEvent> eventConsumer;
        private final List<WorkflowEvent> events = new ArrayList<>();
        private final List<ToolExecution> toolExecutions = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();
        private List<EvidenceItem> evidence = new ArrayList<>();
        private List<ExcludedEvidence> excludedEvidence = List.of();
        private int rawRetrievedCount;
        private List<EvidenceItem> resourceEvidence = List.of();
        private IdeaDna ideaDna;
        private PriorArtAnalysis priorArtAnalysis;
        private List<InnovationGap> gapAnalysis;
        private RealityCheck realityCheck;
        private ResourceBridgeOutput resourceBridge;
        private InnovationBlueprint blueprint;
        private GeminiAnalysis geminiAnalysis;
        private InnovationOutcome innovation = InnovationOutcome.empty("The divergent innovation stage did not run.");
        private boolean aiSuccessful;
        private String activeAiProvider = "";
        private int iterations;

        private ResearchWorkflowState(Consumer<WorkflowEvent> eventConsumer) {
            this.eventConsumer = eventConsumer;
        }

        private void emit(
                int iteration, String stage, String action, String tool, String query, int resultsReceived,
                String observation, String repeatReason, String status
        ) {
            WorkflowEvent event = new WorkflowEvent(events.size() + 1L, Instant.now().toString(),
                    iteration, stage, action, tool, query, resultsReceived, observation, repeatReason, status);
            events.add(event);
            eventConsumer.accept(event);
        }

        private ResearchReport toReport() {
            List<String> gaps = gapAnalysis.stream().map(InnovationGap::description).toList();
            List<String> risks = realityCheck.implementationRisks().stream()
                    .map(EngineeringRisk::description).toList();
            List<ResourceSuggestion> legacyResources = resourceBridge.resources().stream()
                    .map(resource -> new ResourceSuggestion(resource.name(), resource.purpose(), resource.category()))
                    .toList();
            List<RoadmapStep> roadmap = blueprint.phases().stream()
                    .map(phase -> new RoadmapStep(phase.title(), phase.milestone(),
                            String.join("; ", phase.testingStrategy()))).toList();
            List<AgentStep> trace = events.stream()
                    .map(event -> new AgentStep(event.iteration(), event.stage(),
                            event.action() + ": " + event.observation(), event.resultsReceived()))
                    .toList();
            return new ResearchReport(ideaDna, evidence, gaps, realityCheck.feasibilityRationale(), risks,
                    legacyResources, roadmap, COST_NOT_ESTIMATED, COST_BASIS, trace, warnings,
                    aiSuccessful
                            ? activeAiProvider + " AI analysis with source retrieval"
                            : "Deterministic heuristics with Jina Search retrieval",
                    priorArtAnalysis, gapAnalysis,
                    realityCheck, resourceBridge, blueprint, toolExecutions, events, iterations,
                    new EvidenceClassification(
                            "Titles, source URLs, returned snippets, and publication dates in priorArt are retrieved data.",
                            "AI interpretation is separate from retrieved evidence; deterministic comparisons remain available.",
                            "Gap entries are low-confidence research hypotheses based on retrieved context, not proof of novelty.",
                            "Feasibility ratings are qualitative rules-based estimates, not test results.",
                            "Resource and blueprint sections are recommendations; prices, availability, and external API access are unverified."),
                    geminiAnalysis, innovation, List.copyOf(excludedEvidence), buildQualityMetrics());
        }

        private QualityMetrics buildQualityMetrics() {
            int total = Math.max(rawRetrievedCount, evidence.size() + excludedEvidence.size());
            String relevance = total == 0
                    ? "0/0 (no records retrieved)"
                    : evidence.size() + "/" + total + " relevant (" + (evidence.size() * 100 / total) + "%)";
            long patentCount = evidence.stream().filter(e -> "Patent".equalsIgnoreCase(e.sourceType())).count();
            String patents = patentCount > 0
                    ? patentCount + " patent(s) retrieved"
                    : "0 patents retrieved (scholarly/web only)";
            List<String> sources = evidence.stream().map(EvidenceItem::source)
                    .filter(s -> s != null && !s.isBlank()).distinct().toList();
            String diversity = sources.isEmpty() ? "0 sources"
                    : sources.size() + " source(s): " + String.join(", ", sources);
            boolean genSuccess = innovation != null && !innovation.generated().isEmpty();
            String plausibility = "Not evaluated";
            String criticConf = "LOW";
            if (innovation != null && !innovation.critiques().isEmpty()) {
                double avgMech = innovation.critiques().stream().mapToInt(ConceptCritique::mechanismScore).average().orElse(0);
                double avgFeas = innovation.critiques().stream().mapToInt(ConceptCritique::feasibilityScore).average().orElse(0);
                long accepted = innovation.critiques().stream().filter(ConceptCritique::accepted).count();
                plausibility = String.format(java.util.Locale.ROOT,
                        "Avg mechanism %.1f/5, feasibility %.1f/5 (%d ACCEPT, %d REJECT)",
                        avgMech, avgFeas, accepted,
                        innovation.critiques().stream().filter(ConceptCritique::rejected).count());
                criticConf = patentCount > 0 && accepted > 0 ? "MEDIUM" : "LOW";
            }
            String differentiation = "Not screened";
            if (innovation != null && !innovation.screenings().isEmpty()) {
                long lowOverlap = innovation.screenings().stream()
                        .filter(s -> "LOW".equals(s.similarityLevel()) || "NO_SIMILARITY".equals(s.similarityLevel()))
                        .count();
                differentiation = lowOverlap + "/" + innovation.screenings().size() + " low/no prior-art overlap";
            }
            String feasEvidence = realityCheck != null && !realityCheck.implementationRisks().isEmpty()
                    ? "Qualitative engineering rules + sourced references"
                    : "Qualitative estimate only";
            return new QualityMetrics(
                    relevance, patents, diversity, plausibility, differentiation, criticConf, feasEvidence, genSuccess,
                    "Relevance = core problem/mechanism term matches; Plausibility = critic mechanism/feasibility 1-5 scores; Confidence = MEDIUM only when patent records and critic evaluations exist, never legal novelty.");
        }
    }
}
