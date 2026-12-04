package com.patentpulse;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

class GeminiClient {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(45);
    private static final int MAX_ATTEMPTS_PER_KEY = 2;
    private static final Gson GSON = new Gson();
    private final HttpClient http;
    protected final GeminiConfig config;
    private final URI endpoint;

    GeminiClient(HttpClient http, GeminiConfig config) {
        this(http, config, null);
    }

    GeminiClient(HttpClient http, GeminiConfig config, URI endpoint) {
        this.http = Objects.requireNonNull(http);
        this.config = Objects.requireNonNull(config);
        this.endpoint = endpoint;
    }

    boolean configured() {
        return config.configured();
    }

    String providerName() {
        return "Gemini";
    }

    ProviderStatus checkProviderAvailability() {
        GeminiStatus status = checkAvailability();
        return new ProviderStatus(providerName(), configured(), status.available(), status.message(),
                status.primaryKeyConfigured(), status.secondaryKeyConfigured());
    }

    GeminiStatus checkAvailability() {
        if (!config.configurationError().isBlank()) {
            return status(false, config.configurationError());
        }
        if (!configured()) {
            String missingKeyMessage = providerName().equals("Gemini")
                    ? "GEMINI_API_KEY is missing. Configure it or GEMINI_API_KEY_2 in the root .env file or environment and restart PatentPulse."
                    : providerName() + " API key is missing. Configure it in the root .env file or environment and restart PatentPulse.";
            return status(false, missingKeyMessage);
        }
        try {
            String response = generateJson("Respond with valid JSON only: {\"status\":\"ok\"}",
                    "API availability check");
            JsonObject json = JsonParser.parseString(response).getAsJsonObject();
            if (json.has("status") || json.has("candidates")) {
                return status(true, providerName() + " API is reachable.");
            }
            return status(true, providerName() + " API is reachable.");
        } catch (IOException | InterruptedException | RuntimeException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return status(false, safeClientError(exception));
        }
    }

    private GeminiStatus status(boolean available, String message) {
        return new GeminiStatus(configured(), available, config.primaryConfigured(),
                config.secondaryConfigured(), message);
    }

    IdeaDna analyzeIdeaDna(String ideaText) throws IOException, InterruptedException {
        if (!configured()) {
            throw new IOException(providerName() + " API key is missing.");
        }
        String prompt = """
                Semantically understand the complete user idea below. Do not rely only on keyword matching.
                Infer the real-world problem, likely users, technical mechanism, core solution,
                meaningful components, intended outcome, and value proposition.
                Distinguish explicitly stated, reasonably inferred, and needs clarification.
                Mark an important detail as needs clarification only if it cannot responsibly be inferred.
                Do not fabricate specific platforms, algorithms, data sources, partners, performance,
                standards, or implementation details that are not stated or reasonably supported.

                Return valid JSON only with exactly these keys:
                {
                  "problem_definition": "",
                  "target_users": [],
                  "technical_mechanism": "",
                  "core_solution": "",
                  "key_components": [],
                  "value_proposition": "",
                  "existing_alternatives": [],
                  "innovation_claims": [],
                  "searchable_technical_concepts": [],
                  "research_queries": [],
                  "problem_context": "",
                  "explicit_information": [],
                  "inferred_information": [],
                  "clarification_needed": [],
                  "field_classifications": {
                    "problem_definition": {"classification":"Explicitly stated|AI-inferred|Needs clarification","rationale":""},
                    "target_users": {"classification":"Explicitly stated|AI-inferred|Needs clarification","rationale":""},
                    "technical_mechanism": {"classification":"Explicitly stated|AI-inferred|Needs clarification","rationale":""},
                    "core_solution": {"classification":"Explicitly stated|AI-inferred|Needs clarification","rationale":""},
                    "key_components": {"classification":"Explicitly stated|AI-inferred|Needs clarification","rationale":""},
                    "value_proposition": {"classification":"Explicitly stated|AI-inferred|Needs clarification","rationale":""}
                  }
                }

                User idea:
                """ + ideaText;
        String response = generateJson(prompt, "Idea DNA semantic analysis");
        JsonObject json = JsonParser.parseString(response).getAsJsonObject();

        String problem = stringValue(json, "problem_definition");
        String mechanism = stringValue(json, "technical_mechanism");
        String core = stringValue(json, "core_solution");
        String value = stringValue(json, "value_proposition");
        List<String> users = stringList(json, "target_users");
        List<String> components = stringList(json, "key_components");
        List<String> explicit = stringList(json, "explicit_information");
        List<String> inferred = stringList(json, "inferred_information");
        List<String> clarification = stringList(json, "clarification_needed");
        List<IdeaDnaField> classifications = parseIdeaDnaFields(json);
        List<String> existingAlternatives = stringList(json, "existing_alternatives");
        List<String> innovationClaims = stringList(json, "innovation_claims");
        List<String> concepts = stringList(json, "searchable_technical_concepts");
        List<String> queries = stringList(json, "research_queries");
        if (existingAlternatives.isEmpty()) {
            existingAlternatives = List.of("Existing alternatives must be established by source retrieval.");
        }
        if (innovationClaims.isEmpty()) {
            innovationClaims = List.of("The proposal combines " + String.join(", ", components)
                    + "; this is an interpretation to investigate, not a verified novelty claim.");
        }

        if (problem.isBlank() && mechanism.isBlank() && core.isBlank() && users.isEmpty()) {
            throw new IOException(providerName() + " returned incomplete Idea DNA information.");
        }
        if (problem.isBlank()) problem = "The central problem can be clarified from the submitted idea.";
        if (mechanism.isBlank()) mechanism = "The technical mechanism is not sufficiently clear.";
        if (core.isBlank()) core = "The core solution needs clarification.";
        if (users.isEmpty()) users = List.of("The primary target users need clarification.");
        if (components.isEmpty()) components = List.of("Technical components need clarification.");
        if (value.isBlank()) value = "The intended value proposition needs clarification.";

        if (concepts.isEmpty()) {
            concepts = ResearchText.distinctNonBlank(
                    ResearchText.concepts(problem + " " + mechanism + " " + String.join(" ", components)));
        }
        if (queries.isEmpty()) {
            queries = buildIdeaDnaQueries(ideaText, concepts);
        } else {
            queries = queries.stream()
                    .map(query -> query.trim().replaceAll("\\s+", " "))
                    .filter(query -> !query.isBlank())
                    .distinct()
                    .limit(4)
                    .toList();
        }
        String summary = "AI semantic interpretation of the submitted idea: "
                + ResearchText.compact(ideaText, 400);
        return new IdeaDna(summary, problem, String.join("; ", users),
                mechanism, queries, existingAlternatives,
                components, innovationClaims,
                concepts, value, core, explicit, inferred, clarification, classifications);
    }

    AgentReflection reflectOnResearch(
            IdeaDna idea,
            List<EvidenceItem> evidence,
            int iteration,
            int maxIterations
    ) throws IOException, InterruptedException {
        if (!configured()) {
            throw new IOException(providerName() + " API key is missing.");
        }
        String prompt = """
                Review the actual retrieved records and decide whether one more bounded research search is justified.
                Do not invent sources, facts, or citations. Continue only to fill a specific evidence gap.
                Return valid JSON only with these keys:
                {"continue_research":false,"followup_query":"","reasoning":""}

                Search iteration: %d of %d
                Idea problem: %s
                Technical mechanism: %s
                Searchable concepts: %s
                Retrieved records:
                %s
                """.formatted(iteration, maxIterations, idea.problem(), idea.coreMechanism(),
                String.join(", ", idea.searchableTechnicalConcepts()),
                PriorArtIntelligence.evidenceForPrompt(evidence, 8, 300));
        JsonObject json = JsonParser.parseString(generateJson(prompt, "research evidence reflection"))
                .getAsJsonObject();
        boolean repeat = json.has("continue_research")
                && json.get("continue_research").isJsonPrimitive()
                && json.getAsJsonPrimitive("continue_research").isBoolean()
                && json.get("continue_research").getAsBoolean();
        String query = stringValue(json, "followup_query").trim().replaceAll("\\s+", " ");
        if (query.length() > 200) query = query.substring(0, 200).trim();
        String reasoning = ResearchText.compact(stringValue(json, "reasoning"), 400);
        if (iteration >= maxIterations || (repeat && query.isBlank())) {
            repeat = false;
        }
        return new AgentReflection(repeat, repeat ? query : "",
                reasoning.isBlank() ? providerName() + " reviewed retrieved evidence coverage." : reasoning);
    }

    private static List<IdeaDnaField> parseIdeaDnaFields(JsonObject json) {
        if (!json.has("field_classifications") || !json.get("field_classifications").isJsonObject()) {
            return List.of();
        }
        JsonObject fields = json.getAsJsonObject("field_classifications");
        List<IdeaDnaField> result = new ArrayList<>();
        for (String field : List.of("problem_definition", "target_users", "technical_mechanism",
                "core_solution", "key_components", "value_proposition")) {
            if (!fields.has(field) || !fields.get(field).isJsonObject()) {
                continue;
            }
            JsonObject item = fields.getAsJsonObject(field);
            String classification = normalizeClassification(stringValue(item, "classification"));
            String rationale = stringValue(item, "rationale");
            result.add(new IdeaDnaField(field, classification,
                    fieldContent(json, field), rationale));
        }
        return List.copyOf(result);
    }

    private static String fieldContent(JsonObject json, String field) {
        return switch (field) {
            case "problem_definition" -> stringValue(json, "problem_definition");
            case "target_users" -> String.join("; ", stringList(json, "target_users"));
            case "technical_mechanism" -> stringValue(json, "technical_mechanism");
            case "core_solution" -> stringValue(json, "core_solution");
            case "key_components" -> String.join("; ", stringList(json, "key_components"));
            case "value_proposition" -> stringValue(json, "value_proposition");
            default -> "";
        };
    }

    private static String normalizeClassification(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
        if (normalized.contains("explicit")) return "Explicitly stated";
        if (normalized.contains("clarif")) return "Needs clarification";
        if (normalized.contains("infer") || normalized.contains("ai")) return "AI-inferred";
        return "AI-inferred";
    }

    private static List<String> buildIdeaDnaQueries(String idea, List<String> concepts) {
        String core = String.join(" ", concepts.stream().limit(6).toList());
        if (core.isBlank()) {
            return List.of(ResearchText.compact(idea, 140));
        }
        return List.of(core + " patents research",
                core + " scientific evaluation limitations").stream().distinct().limit(2).toList();
    }

    List<String> generateQueries(IdeaDna idea, String ideaText) {
        if (!configured()) {
            return List.of();
        }
        String prompt = """
                Create focused technical research queries for the idea below.
                Return valid JSON only as {"queries":["...", "..."]}.
                Generate 2-4 queries that emphasize measurable technical components,
                relevant scientific literature, patents, limitations, and implementation.
                Do not include generic web-search language. Idea:
                """ + ideaText + "\nComponents: " + String.join(", ", idea.keyTechnicalComponents());
        try {
            JsonObject json = JsonParser.parseString(generateJson(prompt, "query planning")).getAsJsonObject();
            if (!json.has("queries") || !json.get("queries").isJsonArray()) {
                return List.of();
            }
            List<String> queries = new ArrayList<>();
            for (var item : json.getAsJsonArray("queries")) {
                if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                    String query = item.getAsString().trim().replaceAll("\\s+", " ");
                    if (!query.isBlank() && query.length() <= 220) {
                        queries.add(query);
                    }
                }
            }
            return List.copyOf(queries.stream().distinct().limit(4).toList());
        } catch (IOException | InterruptedException | RuntimeException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return List.of();
        }
    }

    GeminiAnalysis analyze(
            String idea,
            IdeaDna ideaDna,
            PriorArtAnalysis priorArt,
            List<EvidenceItem> evidence,
            List<InnovationGap> gaps,
            RealityCheck reality,
            ResourceBridgeOutput resources,
            InnovationBlueprint blueprint
    ) throws IOException, InterruptedException {
        return analyze(idea, ideaDna, priorArt, evidence, gaps, reality, resources, blueprint,
                InnovationOutcome.empty("No divergent concepts were supplied."));
    }

    GeminiAnalysis analyze(
            String idea,
            IdeaDna ideaDna,
            PriorArtAnalysis priorArt,
            List<EvidenceItem> evidence,
            List<InnovationGap> gaps,
            RealityCheck reality,
            ResourceBridgeOutput resources,
            InnovationBlueprint blueprint,
            InnovationOutcome innovation
    ) throws IOException, InterruptedException {
        if (!configured()) {
            throw new IOException(providerName() + " API key is missing.");
        }
        String prompt = """
                You are a rigorous innovation research analyst. Use the submitted idea, the selected
                differentiated concepts, and the retrieved evidence.
                Never invent papers, patents, authors, publication details, URLs, citations, or evidence.
                Clearly separate sourced facts from interpretation.
                If evidence is insufficient, state that explicitly.
                Do not use generic disclaimers instead of analysis.
                For existingSolutionsComparison, explicitly compare the mechanism, workflow, user context,
                advantages, trade-offs, and limitations supported or suggested by each selected record.
                Mark unsupported details as analytical interpretation requiring source review.
                For innovationGapDetails, cite the exact selected source references and explain what
                remains unresolved, why it matters, and how the proposed project could address it.
                The selected concepts are the project's proposed direction. Do not replace them with
                retrieved approaches. For uniqueFeatures, describe the selected concepts and their
                differentiating mechanisms; refine wording and implementation detail only. If no selected
                concepts are supplied, derive features from gaps without claiming novelty.
                For blueprintDetails, produce project-specific components, technology choices, module boundaries,
                implementation phases, validation, risks, and development order that match the selected concepts.
                Every key must be present. Use an empty string only when a value is genuinely not applicable.
                Return valid JSON only with this exact structure:
                {"executiveSummary":"","problemDefinition":"","existingSolutionsComparison":"",
                "limitationsAndDrawbacks":"","innovationOpportunities":"",
                "uniqueFeatures":[{"name":"","description":"","problemSolved":"","gapAddressed":"",
                "improvement":"","implementation":"","complexity":"","dependencies":[]}],
                "innovationGapDetails":[{"title":"","existingApproaches":"","evidence":"","unresolved":"",
                "whyMatters":"","opportunity":"","confidence":"","validation":""}],
                "blueprintDetails":{"architectureComponents":[],"architectureDataFlow":[],"technologyStack":[],
                "modules":[],"roadmap":[],"mvpScope":"","risks":[],"developmentGuidance":[]},
                "technicalRecommendations":[],"risksAndChallenges":[],"evidenceNote":""}
                Dependencies and all arrays must use strings, but uniqueFeatures dependencies must be an array.
                The uniqueFeatures array must contain at least 3 differentiated, practical features
                grounded in identified limitations or research-gap hypotheses.
                Explain trade-offs and distinguish sourced facts from AI interpretation.

                Submitted idea:
                """ + ResearchText.compact(idea, 500)
                + "\n\nProblem: " + ResearchText.compact(ideaDna.problem(), 260)
                + " | Mechanism: " + ResearchText.compact(ideaDna.coreMechanism(), 260)
                + "\n\nRetrieved evidence:\n" + PriorArtIntelligence.evidenceForPrompt(evidence, 6, 220)
                + "\n\nInnovation gaps:\n- " + gaps.stream().limit(3).map(InnovationGap::description).collect(java.util.stream.Collectors.joining("\n- "))
                + "\n\nReality check risks:\n- " + reality.implementationRisks().stream().limit(3).map(EngineeringRisk::description).collect(java.util.stream.Collectors.joining("\n- "))
                + "\n\nResources: " + resources.resources().stream().limit(4).map(ResourceItem::name).collect(java.util.stream.Collectors.joining(", "))
                + "\n\nBlueprint phases: " + blueprint.phases().stream().limit(5).map(BlueprintPhase::title).collect(java.util.stream.Collectors.joining(", "))
                + "\n\nSelected differentiated concepts:\n" + conceptsForPrompt(innovation);

        String text = generateJson(prompt, "structured final analysis");
        JsonObject json = parseJsonElement(text).getAsJsonObject();
        List<UniqueFeature> features = new ArrayList<>();
        if (json.has("uniqueFeatures") && json.get("uniqueFeatures").isJsonArray()) {
            for (var element : json.getAsJsonArray("uniqueFeatures")) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject item = element.getAsJsonObject();
                features.add(new UniqueFeature(
                        stringValue(item, "name"),
                        stringValue(item, "description"),
                        stringValue(item, "problemSolved"),
                        stringValue(item, "gapAddressed"),
                        stringValue(item, "improvement"),
                        stringValue(item, "implementation"),
                        stringValue(item, "complexity"),
                        stringArray(item, "dependencies"),
                        stringValue(item, "validationMethod")));
            }
        }
        List<GeminiGap> gapDetails = new ArrayList<>();
        if (json.has("innovationGapDetails") && json.get("innovationGapDetails").isJsonArray()) {
            for (var element : json.getAsJsonArray("innovationGapDetails")) {
                if (!element.isJsonObject()) continue;
                JsonObject item = element.getAsJsonObject();
                gapDetails.add(new GeminiGap(
                        stringValue(item, "title"), stringValue(item, "existingApproaches"),
                        stringValue(item, "evidence"), stringValue(item, "unresolved"),
                        stringValue(item, "whyMatters"), stringValue(item, "opportunity"),
                        stringValue(item, "confidence"), stringValue(item, "validation")));
            }
        }
        GeminiBlueprint blueprintDetails = new GeminiBlueprint(
                List.of(), List.of(), List.of(), List.of(), List.of(), "", List.of(), List.of());
        if (json.has("blueprintDetails") && json.get("blueprintDetails").isJsonObject()) {
            JsonObject item = json.getAsJsonObject("blueprintDetails");
            blueprintDetails = new GeminiBlueprint(
                    stringList(item, "architectureComponents"),
                    stringList(item, "architectureDataFlow"),
                    stringList(item, "technologyStack"),
                    stringList(item, "modules"),
                    stringList(item, "roadmap"),
                    stringValue(item, "mvpScope"),
                    stringList(item, "risks"),
                    stringList(item, "developmentGuidance"));
        }
        return new GeminiAnalysis(
                stringValue(json, "executiveSummary"),
                stringValue(json, "problemDefinition"),
                stringValue(json, "existingSolutionsComparison"),
                stringValue(json, "limitationsAndDrawbacks"),
                stringValue(json, "innovationOpportunities"),
                List.copyOf(features),
                stringList(json, "technicalRecommendations"),
                stringList(json, "risksAndChallenges"),
                stringValue(json, "evidenceNote"),
                List.copyOf(gapDetails),
                blueprintDetails);
    }

    /**
     * Divergent generation. This call deliberately runs at a higher temperature
     * and is not constrained to paraphrase retrieved records.
     */
    List<InnovationConcept> generateConcepts(
            String idea,
            IdeaDna ideaDna,
            List<InnovationGap> gaps,
            List<EvidenceItem> evidence,
            int requestedCount
    ) throws IOException, InterruptedException {
        if (!configured()) {
            throw new IOException(providerName() + " API key is missing.");
        }
        int count = Math.max(4, Math.min(10, requestedCount));
        StringBuilder prompt = new StringBuilder();
        prompt.append("""
                You are a divergent innovation engineer. Invent genuinely different technical concepts
                for the submitted problem. Do not paraphrase, rename, or lightly recombine the retrieved
                approaches. Use first-principles reasoning, cross-domain inspiration, constraint inversion,
                mechanism substitution, and new system architectures.
                Every concept must describe a concrete technical mechanism, not a marketing label.
                Do not invent papers, patents, products, prices, measured performance, or citations.
                Evidence references may only use the reference ids supplied below.
                Prefer mechanisms that a small team could prototype and test.
                """);
        prompt.append("\nSubmitted problem:\n").append(idea);
        prompt.append("\n\nProblem framing:\n").append(ideaDna.problem());
        prompt.append("\nTechnical context:\n").append(ideaDna.coreMechanism());
        prompt.append("\nTarget users:\n").append(ideaDna.targetUsers());
        if (!ideaDna.keyTechnicalComponents().isEmpty()) {
            prompt.append("\nStated components:\n- ")
                    .append(String.join("\n- ", ideaDna.keyTechnicalComponents()));
        }
        if (!gaps.isEmpty()) {
            prompt.append("\n\nEvidence-linked gaps to address:\n");
            for (InnovationGap gap : gaps.stream().limit(4).toList()) {
                prompt.append("- ").append(gap.description()).append('\n');
            }
        }
        prompt.append("\nRetrieved prior art (already covered; do not rename these):\n")
                .append(PriorArtIntelligence.evidenceForPrompt(evidence, 6, 320));
        prompt.append("\nReturn valid JSON only with this structure:\n");
        prompt.append("""
                {"concepts":[{"name":"","problemAddressed":"","concept":"","mechanism":"",
                "whyExistingInsufficient":"","firstPrinciples":"","crossDomainInspiration":"",
                "constraintsInverted":"","components":[],"feasibility":"","risks":[],
                "evidenceReferences":[],"noveltyClaim":""}]}
                """);
        prompt.append("\nGenerate ").append(count)
                .append(" concepts. At least half must use a mechanism that is not present in the retrieved prior art.");

        String response = generateJson(prompt.toString(), "divergent concept generation", 1.0);
        JsonArray array = extractJsonArray(response, "concepts");
        List<InnovationConcept> concepts = new ArrayList<>();
        if (array != null) {
            int index = 1;
            for (var element : array) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject item = element.getAsJsonObject();
                String name = stringValue(item, "name").trim();
                String mechanism = stringValue(item, "mechanism").trim();
                String conceptText = stringValue(item, "concept").trim();
                if (mechanism.isBlank()) {
                    mechanism = conceptText;
                }
                if (name.isBlank() || mechanism.isBlank()) {
                    continue;
                }
                concepts.add(new InnovationConcept(
                        "C" + index,
                        ResearchText.compact(name, 140),
                        stringValue(item, "problemAddressed"),
                        conceptText,
                        mechanism,
                        stringValue(item, "whyExistingInsufficient"),
                        stringValue(item, "firstPrinciples"),
                        stringValue(item, "crossDomainInspiration"),
                        stringValue(item, "constraintsInverted"),
                        stringList(item, "components"),
                        stringValue(item, "feasibility"),
                        stringList(item, "risks"),
                        stringList(item, "evidenceReferences"),
                        stringValue(item, "noveltyClaim")));
                index++;
                if (concepts.size() >= count) {
                    break;
                }
            }
        }
        if (concepts.isEmpty()) {
            throw new IOException(providerName() + " returned no usable innovation concepts.");
        }
        return List.copyOf(concepts);
    }

    List<ConceptCritique> critiqueConcepts(
            String idea,
            List<InnovationConcept> concepts,
            List<EvidenceItem> evidence
    ) throws IOException, InterruptedException {
        if (!configured()) {
            throw new IOException(providerName() + " API key is missing.");
        }
        if (concepts.isEmpty()) {
            return List.of();
        }
        StringBuilder prompt = new StringBuilder();
        prompt.append("""
                You are a skeptical scientific and engineering innovation critic. Challenge each concept instead of praising it.
                Evaluate scientific plausibility strictly:
                - Does the proposed mechanism have a scientifically plausible physical/biological explanation?
                - Are required components physically available and is the sensing/measurement principle realistic?
                - Are cost and maintenance assumptions reasonable for the target users?
                - What concrete experiments would validate the concept, and what are its main failure modes?
                Score 1-5 on: novelty versus retrieved prior art, mechanism differentiation (scientific plausibility),
                problem significance, feasibility (cost, accessibility, complexity), and testability.
                REJECT any concept that relies on implausible physics/biology, is a renamed existing feature,
                or lacks a concrete testable mechanism. Flag unverified mechanisms as REVISE (speculative) with
                required validation experiments. Do not retain weak concepts to fill a quota. Do not invent evidence.
                """);
        prompt.append("\nSubmitted problem:\n").append(idea);
        prompt.append("\n\nRetrieved prior-art titles (for comparison only):\n");
        for (EvidenceItem item : evidence.stream().limit(6).toList()) {
            prompt.append("- ").append(ResearchText.compact(item.title(), 180)).append('\n');
        }
        prompt.append("\nConcepts to review:\n");
        for (InnovationConcept concept : concepts) {
            prompt.append("\nID: ").append(concept.id())
                    .append("\nName: ").append(concept.name())
                    .append("\nMechanism: ").append(ResearchText.compact(concept.mechanism(), 500))
                    .append("\nClaimed difference: ")
                    .append(ResearchText.compact(concept.whyExistingInsufficient(), 320))
                    .append('\n');
        }
        prompt.append("""
                Return valid JSON only:
                {"critiques":[{"conceptId":"","verdict":"ACCEPT|REVISE|REJECT",
                "noveltyScore":1,"mechanismScore":1,"problemScore":1,
                "feasibilityScore":1,"testabilityScore":1,
                "reasoning":"","improvement":""}]}
                """);
        String response = generateJson(prompt.toString(), "innovation critique", 0.2);
        JsonArray array = extractJsonArray(response, "critiques");
        List<ConceptCritique> critiques = new ArrayList<>();
        if (array != null) {
            for (var element : array) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject item = element.getAsJsonObject();
                String id = stringValue(item, "conceptId").trim();
                if (id.isBlank()) {
                    continue;
                }
                critiques.add(new ConceptCritique(
                        id,
                        normalizeVerdict(stringValue(item, "verdict")),
                        intValue(item, "noveltyScore"),
                        intValue(item, "mechanismScore"),
                        intValue(item, "problemScore"),
                        intValue(item, "feasibilityScore"),
                        intValue(item, "testabilityScore"),
                        stringValue(item, "reasoning"),
                        stringValue(item, "improvement")));
            }
        }
        // A concept without a returned verdict is treated as needing revision,
        // never as automatically accepted.
        for (InnovationConcept concept : concepts) {
            boolean present = critiques.stream().anyMatch(critique -> critique.conceptId().equals(concept.id()));
            if (!present) {
                critiques.add(new ConceptCritique(concept.id(), "REVISE", 3, 3, 3, 3, 3,
                        "The critic did not return a verdict for this concept.", ""));
            }
        }
        return List.copyOf(critiques);
    }

    List<InnovationConcept> refineConcepts(
            String idea,
            List<InnovationConcept> concepts,
            List<ConceptCritique> critiques,
            List<EvidenceItem> evidence
    ) throws IOException, InterruptedException {
        if (!configured()) {
            throw new IOException(providerName() + " API key is missing.");
        }
        if (concepts.isEmpty()) {
            return List.of();
        }
        StringBuilder prompt = new StringBuilder();
        prompt.append("""
                You are refining innovation concepts after an adversarial review.
                Keep the same concept ids. Strengthen the technical mechanism, remove weak claims,
                and state a falsifiable validation test. Do not rename an existing prior-art approach.
                Do not invent evidence or measured performance.
                """);
        prompt.append("\nSubmitted problem:\n").append(idea);
        prompt.append("\nRetrieved prior art:\n")
                .append(PriorArtIntelligence.evidenceForPrompt(evidence, 6, 240));
        prompt.append("\nConcepts and reviewer feedback:\n");
        for (InnovationConcept concept : concepts) {
            ConceptCritique critique = critiques.stream()
                    .filter(value -> value.conceptId().equals(concept.id()))
                    .findFirst().orElse(null);
            prompt.append("\nID: ").append(concept.id())
                    .append("\nName: ").append(concept.name())
                    .append("\nMechanism: ").append(ResearchText.compact(concept.mechanism(), 500));
            if (critique != null) {
                prompt.append("\nVerdict: ").append(critique.verdict())
                        .append("\nReviewer reasoning: ")
                        .append(ResearchText.compact(critique.reasoning(), 400))
                        .append("\nRequested improvement: ")
                        .append(ResearchText.compact(critique.improvement(), 400));
            }
            prompt.append('\n');
        }
        prompt.append("""
                Return valid JSON only with the same concept structure:
                {"concepts":[{"name":"","problemAddressed":"","concept":"","mechanism":"",
                "whyExistingInsufficient":"","firstPrinciples":"","crossDomainInspiration":"",
                "constraintsInverted":"","components":[],"feasibility":"","risks":[],
                "evidenceReferences":[],"noveltyClaim":""}]}
                """);
        String response = generateJson(prompt.toString(), "innovation concept refinement", 1.0);
        JsonArray array = extractJsonArray(response, "concepts");
        List<InnovationConcept> refined = new ArrayList<>();
        if (array != null) {
            int index = 0;
            for (var element : array) {
                if (!element.isJsonObject() || index >= concepts.size()) {
                    continue;
                }
                JsonObject item = element.getAsJsonObject();
                InnovationConcept original = concepts.get(index);
                String mechanism = stringValue(item, "mechanism").trim();
                if (mechanism.isBlank()) {
                    refined.add(original);
                } else {
                    refined.add(new InnovationConcept(
                            original.id(),
                            stringValue(item, "name").isBlank() ? original.name()
                                    : ResearchText.compact(stringValue(item, "name"), 140),
                            stringValue(item, "problemAddressed").isBlank() ? original.problemAddressed()
                                    : stringValue(item, "problemAddressed"),
                            stringValue(item, "concept").isBlank() ? original.concept()
                                    : stringValue(item, "concept"),
                            mechanism,
                            stringValue(item, "whyExistingInsufficient").isBlank()
                                    ? original.whyExistingInsufficient()
                                    : stringValue(item, "whyExistingInsufficient"),
                            stringValue(item, "firstPrinciples").isBlank() ? original.firstPrinciples()
                                    : stringValue(item, "firstPrinciples"),
                            stringValue(item, "crossDomainInspiration").isBlank()
                                    ? original.crossDomainInspiration()
                                    : stringValue(item, "crossDomainInspiration"),
                            stringValue(item, "constraintsInverted").isBlank() ? original.constraintsInverted()
                                    : stringValue(item, "constraintsInverted"),
                            stringList(item, "components").isEmpty() ? original.components()
                                    : stringList(item, "components"),
                            stringValue(item, "feasibility").isBlank() ? original.feasibility()
                                    : stringValue(item, "feasibility"),
                            stringList(item, "risks").isEmpty() ? original.risks()
                                    : stringList(item, "risks"),
                            stringList(item, "evidenceReferences").isEmpty() ? original.evidenceReferences()
                                    : stringList(item, "evidenceReferences"),
                            stringValue(item, "noveltyClaim").isBlank() ? original.noveltyClaim()
                                    : stringValue(item, "noveltyClaim")));
                }
                index++;
            }
        }
        return refined.isEmpty() ? concepts : List.copyOf(refined);
    }

    private static String conceptsForPrompt(InnovationOutcome innovation) {
        if (innovation == null || innovation.selected().isEmpty()) {
            return "None supplied. Do not claim novelty.";
        }
        StringBuilder builder = new StringBuilder();
        for (InnovationConcept concept : innovation.selected()) {
            builder.append("- ").append(concept.id()).append(": ").append(concept.name())
                    .append(" | mechanism=").append(ResearchText.compact(concept.mechanism(), 320))
                    .append(" | differentiator=")
                    .append(ResearchText.compact(concept.whyExistingInsufficient(), 200))
                    .append('\n');
        }
        return builder.toString();
    }

    private static String normalizeVerdict(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT);
        if (normalized.startsWith("ACCEPT")) return "ACCEPT";
        if (normalized.startsWith("REJECT")) return "REJECT";
        return "REVISE";
    }

    private static int intValue(JsonObject object, String property) {
        if (!object.has(property) || !object.get(property).isJsonPrimitive()) {
            return 0;
        }
        try {
            return Math.max(1, Math.min(5, object.get(property).getAsInt()));
        } catch (RuntimeException exception) {
            return 0;
        }
    }

    String generateJson(String prompt, String purpose) throws IOException, InterruptedException {
        return generateJson(prompt, purpose, 0.2);
    }

    String generateJson(String prompt, String purpose, double temperature) throws IOException, InterruptedException {
        URI uri = endpoint == null
                ? URI.create(config.endpoint().replaceAll("/+$", "") + "/" + config.model() + ":generateContent")
                : endpoint;
        List<String> apiKeys = config.apiKeys();
        if (apiKeys.isEmpty()) {
            throw new IOException(providerName() + " API key is missing.");
        }
        JsonObject part = new JsonObject();
        part.addProperty("text", prompt);
        JsonObject content = new JsonObject();
        content.add("parts", GSON.toJsonTree(List.of(part)));
        JsonObject requestJson = new JsonObject();
        requestJson.add("contents", GSON.toJsonTree(List.of(content)));
        JsonObject generation = new JsonObject();
        generation.addProperty("temperature", temperature);
        generation.addProperty("responseMimeType", "application/json");
        generation.addProperty("maxOutputTokens", 8192);
        requestJson.add("generationConfig", generation);

        for (int keyIndex = 0; keyIndex < apiKeys.size(); keyIndex++) {
            String apiKey = apiKeys.get(keyIndex);
            for (int attempt = 1; attempt <= MAX_ATTEMPTS_PER_KEY; attempt++) {
                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(REQUEST_TIMEOUT)
                        .header("x-goog-api-key", apiKey)
                        .header("Accept", "application/json")
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(requestJson.toString()))
                        .build();
                try {
                    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                    int status = response.statusCode();
                    if (status >= 200 && status < 300) {
                        return parseGeneratedText(response.body(), purpose);
                    }
                    boolean hasFallback = keyIndex + 1 < apiKeys.size();
                    if (status == 429 && hasFallback) {
                        break;
                    }
                    if (isTransientServerError(status)) {
                        if (attempt < MAX_ATTEMPTS_PER_KEY) {
                            Thread.sleep(400L * attempt);
                            continue;
                        }
                        if (hasFallback) {
                            break;
                        }
                    } else if ((status == 401 || status == 403 || isInvalidApiKey400(status, response.body())) && hasFallback) {
                        break;
                    }
                    throw new IOException(formatHttpError(status, response.body(), purpose));
                } catch (java.net.http.HttpTimeoutException exception) {
                    if (attempt < MAX_ATTEMPTS_PER_KEY) {
                        Thread.sleep(400L * attempt);
                        continue;
                    }
                    if (keyIndex + 1 < apiKeys.size()) {
                        break;
                    }
                    throw new IOException(providerName() + " request timed out.");
                } catch (java.net.ConnectException exception) {
                    throw new IOException("Cannot connect to " + providerName() + ".");
                }
            }
        }
        throw new IOException(providerName() + " request failed after retries.");
    }

    private String parseGeneratedText(String responseBody, String purpose) throws IOException {
        JsonObject root = JsonParser.parseString(responseBody).getAsJsonObject();
        JsonArray candidates = root.has("candidates") ? root.getAsJsonArray("candidates") : null;
        if (candidates == null || candidates.isEmpty()) {
            throw new IOException(providerName() + " returned no candidates for " + purpose + ".");
        }
        JsonObject candidate = candidates.get(0).getAsJsonObject();
        JsonObject candidateContent = candidate.getAsJsonObject("content");
        JsonArray parts = candidateContent == null ? null : candidateContent.getAsJsonArray("parts");
        if (parts == null || parts.isEmpty()) {
            throw new IOException(providerName() + " returned an empty response for " + purpose + ".");
        }
        StringBuilder text = new StringBuilder();
        for (var item : parts) {
            if (item.isJsonObject() && item.getAsJsonObject().has("text")) {
                text.append(item.getAsJsonObject().get("text").getAsString());
            }
        }
        String result = text.toString().trim();
        if (result.isBlank()) {
            throw new IOException(providerName() + " returned an empty text response.");
        }
        if (result.startsWith("```")) {
            result = result.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
        }
        return result;
    }

    private static com.google.gson.JsonElement parseJsonElement(String response) {
        try {
            return JsonParser.parseString(response);
        } catch (com.google.gson.JsonParseException exception) {
            String sanitized = response.replaceAll("(?<!\\\\)\\\\(?!([\"\\\\/bfnrt]|u[0-9a-fA-F]{4}))", "\\\\\\\\");
            return JsonParser.parseString(sanitized);
        }
    }

    private static JsonArray extractJsonArray(String response, String property) {
        var parsed = parseJsonElement(response);
        if (parsed.isJsonArray()) {
            return parsed.getAsJsonArray();
        }
        if (parsed.isJsonObject()) {
            JsonObject obj = parsed.getAsJsonObject();
            if (obj.has(property) && obj.get(property).isJsonArray()) {
                return obj.getAsJsonArray(property);
            }
        }
        return null;
    }

    private static boolean isInvalidApiKey400(int status, String body) {
        if (status != 400 || body == null) {
            return false;
        }
        return body.contains("API_KEY_INVALID") || body.contains("API key not valid");
    }

    private static boolean isTransientServerError(int status) {
        return status == 500 || status == 502 || status == 503 || status == 504;
    }

    private static List<String> stringList(JsonObject object, String property) {
        if (!object.has(property) || !object.get(property).isJsonArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (var item : object.getAsJsonArray(property)) {
            if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString() && !item.getAsString().isBlank()) {
                values.add(item.getAsString().trim());
            }
        }
        return List.copyOf(values);
    }

    private static String stringArray(JsonObject object, String property) {
        List<String> values = new ArrayList<>();
        if (object.has(property) && object.get(property).isJsonArray()) {
            for (var item : object.getAsJsonArray(property)) {
                if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                    values.add(item.getAsString().trim());
                }
            }
        }
        return String.join("; ", values);
    }

    private static String stringValue(JsonObject object, String property) {
        return object.has(property) && object.get(property).isJsonPrimitive()
                && object.getAsJsonPrimitive(property).isString()
                ? object.get(property).getAsString() : "";
    }

    private String formatHttpError(int status, String responseBody, String purpose) {
        String message = "";
        try {
            JsonObject response = JsonParser.parseString(responseBody).getAsJsonObject();
            if (response.has("error") && response.get("error").isJsonObject()) {
                message = stringValue(response.getAsJsonObject("error"), "message");
            }
        } catch (com.google.gson.JsonParseException | IllegalStateException ignored) {
            // Non-JSON error bodies are reported using the HTTP status only.
        }
        if (message.isBlank()) {
            return providerName() + " returned HTTP " + status + " for " + purpose + ".";
        }
        String safeMessage = message;
        for (String apiKey : config.apiKeys()) {
            safeMessage = safeMessage.replace(apiKey, "[redacted]");
        }
        safeMessage = safeMessage
                .replaceAll("(?i)AIza[0-9A-Za-z_-]{20,}", "[redacted]")
                .replaceAll("[\\r\\n\\t]+", " ")
                .trim();
        if (safeMessage.length() > 400) {
            safeMessage = safeMessage.substring(0, 400);
        }
        return providerName() + " returned HTTP " + status + " for " + purpose + ": " + safeMessage;
    }

    private String safeClientError(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return providerName() + " could not be reached.";
        }
        return message.length() > 300 ? message.substring(0, 300) : message;
    }
}

record GeminiStatus(
        boolean configured,
        boolean available,
        boolean primaryKeyConfigured,
        boolean secondaryKeyConfigured,
        String message
) {}

record ProviderStatus(
        String provider,
        boolean configured,
        boolean available,
        String message,
        boolean primaryKeyConfigured,
        boolean secondaryKeyConfigured
) {
    ProviderStatus(String provider, boolean configured, boolean available, String message) {
        this(provider, configured, available, message, false, false);
    }
}
