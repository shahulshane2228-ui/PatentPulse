package com.patentpulse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

final class AiProviderRouter {
    private static final System.Logger LOGGER = System.getLogger(AiProviderRouter.class.getName());
    private final List<GeminiClient> providers;

    AiProviderRouter(List<GeminiClient> providers) {
        this.providers = List.copyOf(providers);
        if (this.providers.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("AI provider list cannot contain null entries.");
        }
    }

    boolean configured() {
        return providers.stream().anyMatch(GeminiClient::configured);
    }

    List<ProviderStatus> checkAvailability() {
        List<ProviderStatus> statuses = providers.stream()
                .map(GeminiClient::checkProviderAvailability)
                .toList();
        for (ProviderStatus status : statuses) {
            if (status.configured() && !status.available()) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "{0} availability check failed: {1}", status.provider(), status.message());
            }
        }
        return statuses;
    }

    GeminiStatus checkGeminiAvailability() {
        return providers.stream()
                .filter(GeminiClient.class::isInstance)
                .filter(provider -> provider.getClass() == GeminiClient.class)
                .map(GeminiClient::checkAvailability)
                .findFirst()
                .orElse(new GeminiStatus(false, false, false, false, "Gemini is not configured."));
    }

    ProviderResult<IdeaDna> analyzeIdeaDna(String idea) throws IOException, InterruptedException {
        return invoke(ProviderRole.REASONING, "Idea DNA analysis", provider -> provider.analyzeIdeaDna(idea));
    }

    ProviderResult<AgentReflection> reflectOnResearch(
            IdeaDna idea, List<EvidenceItem> evidence, int iteration, int maxIterations
    ) throws IOException, InterruptedException {
        return invoke(ProviderRole.REASONING, "research evidence reflection",
                provider -> provider.reflectOnResearch(idea, evidence, iteration, maxIterations));
    }

    ProviderResult<List<InnovationConcept>> diverge(
            String idea, IdeaDna ideaDna, List<InnovationGap> gaps, List<EvidenceItem> evidence, int count
    ) throws IOException, InterruptedException {
        return invoke(ProviderRole.CREATIVE, "divergent concept generation",
                provider -> provider.generateConcepts(idea, ideaDna, gaps, evidence, count));
    }

    ProviderResult<List<ConceptCritique>> critique(
            String idea, List<InnovationConcept> concepts, List<EvidenceItem> evidence
    ) throws IOException, InterruptedException {
        return invoke(ProviderRole.CRITIC, "innovation critique",
                provider -> provider.critiqueConcepts(idea, concepts, evidence));
    }

    ProviderResult<List<InnovationConcept>> refine(
            String idea, List<InnovationConcept> concepts, List<ConceptCritique> critiques,
            List<EvidenceItem> evidence
    ) throws IOException, InterruptedException {
        return invoke(ProviderRole.CREATIVE, "innovation concept refinement",
                provider -> provider.refineConcepts(idea, concepts, critiques, evidence));
    }

    ProviderResult<GeminiAnalysis> analyze(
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

    ProviderResult<GeminiAnalysis> analyze(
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
        return invoke(ProviderRole.REASONING, "structured final analysis", provider ->
                provider.analyze(idea, ideaDna, priorArt, evidence, gaps, reality, resources, blueprint,
                        innovation));
    }

    private <T> ProviderResult<T> invoke(ProviderRole role, String operation, ProviderCall<T> call)
            throws IOException, InterruptedException {
        List<String> failures = new ArrayList<>();
        boolean foundConfiguredProvider = false;
        for (GeminiClient provider : orderedFor(role)) {
            if (!provider.configured()) {
                continue;
            }
            foundConfiguredProvider = true;
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    T value = call.invoke(provider);
                    return new ProviderResult<>(provider.providerName(), value, List.copyOf(failures));
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw exception;
                } catch (IOException | RuntimeException exception) {
                    String message = safeMessage(exception);
                    if (attempt == 1 && isRetryableFailure(message)) {
                        Thread.sleep(500L);
                        continue;
                    }
                    failures.add(provider.providerName() + ": " + message);
                    LOGGER.log(System.Logger.Level.WARNING,
                            "{0} failed during {1}: {2}", provider.providerName(), operation, message);
                    break;
                }
            }
        }
        if (!foundConfiguredProvider) {
            throw new IOException("No AI provider is configured. Set GROQ_API_KEY or GEMINI_API_KEY.");
        }
        throw new IOException("All configured AI providers failed during " + operation + ". "
                + String.join("; ", failures));
    }

    private List<GeminiClient> orderedFor(ProviderRole role) {
        List<GeminiClient> ordered = new ArrayList<>(providers);
        ordered.sort(Comparator.comparingInt(provider -> preference(provider.providerName(), role)));
        return ordered;
    }

    private static int preference(String providerName, ProviderRole role) {
        boolean gemini = "Gemini".equalsIgnoreCase(providerName);
        boolean groq = "Groq".equalsIgnoreCase(providerName);
        return switch (role) {
            case CREATIVE -> gemini ? 0 : groq ? 1 : 2;
            case REASONING, CRITIC -> groq ? 0 : gemini ? 1 : 2;
        };
    }

    private static boolean isRetryableFailure(String message) {
        String lower = message.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("malformed") || lower.contains("json") || lower.contains("timed out")
                || lower.contains("http 429") || lower.contains("http 503") || lower.contains("http 502");
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return "provider request failed.";
        }
        return message.length() > 400 ? message.substring(0, 400) : message;
    }

    @FunctionalInterface
    private interface ProviderCall<T> {
        T invoke(GeminiClient provider) throws IOException, InterruptedException;
    }
}

record ProviderResult<T>(String provider, T value, List<String> fallbackFailures) {}
