package com.patentpulse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

final class PriorArtIntelligence {
    private final RetrievalProvider webRetrieval;
    private final OpenAlexTool openAlex;
    private final CrossrefTool crossref;
    private final GooglePatentsTool googlePatents;

    PriorArtIntelligence(RetrievalProvider webRetrieval, OpenAlexTool openAlex, GooglePatentsTool googlePatents) {
        this(webRetrieval, openAlex, null, googlePatents);
    }

    PriorArtIntelligence(
            RetrievalProvider webRetrieval,
            OpenAlexTool openAlex,
            CrossrefTool crossref,
            GooglePatentsTool googlePatents
    ) {
        this.webRetrieval = webRetrieval;
        this.openAlex = openAlex;
        this.crossref = crossref;
        this.googlePatents = googlePatents;
    }

    SearchBatch search(String query) {
        CompletableFuture<ToolResult> web = CompletableFuture.supplyAsync(() -> webRetrieval.search(query));
        CompletableFuture<ToolResult> papers = CompletableFuture.supplyAsync(() -> openAlex.search(query));
        CompletableFuture<ToolResult> patents = CompletableFuture.supplyAsync(() -> googlePatents.search(query));
        List<ToolResult> results = new ArrayList<>(List.of(web.join(), papers.join()));
        if (crossref != null) {
            results.add(crossref.search(query));
        }
        results.add(patents.join());
        ToolResult patentResult = results.get(results.size() - 1);
        boolean hasPatents = patentResult.error() == null && !patentResult.evidence().isEmpty();
        if (!hasPatents && (webRetrieval instanceof RetrievalRouter || webRetrieval instanceof TavilySearchTool)
                && webRetrieval.configured()) {
            String patentFallbackQuery = "site:patents.google.com/patent " + query;
            ToolResult tavilyPatents = webRetrieval.search(patentFallbackQuery);
            if (tavilyPatents.error() == null) {
                results.add(tavilyPatents);
            }
        }
        List<ToolExecution> executions = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<EvidenceItem> evidence = new ArrayList<>();
        for (ToolResult result : results) {
            boolean failed = result.error() != null && !result.error().isBlank();
            executions.add(new ToolExecution(result.tool(), query, result.evidence().size(),
                    failed ? "failed" : "completed", result.error()));
            if (failed) {
                warnings.add(result.error());
            } else {
                evidence.addAll(result.evidence());
            }
        }
        List<EvidenceItem> filtered = filterRelevant(deduplicate(evidence), query);
        return new SearchBatch(filtered, executions, warnings);
    }

    RepeatDecision decideRepeat(IdeaDna idea, List<EvidenceItem> evidence, int iteration, int maxIterations) {
        if (iteration >= maxIterations) {
            return new RepeatDecision(false, "", "Configured iteration limit reached.");
        }
        if (evidence.size() >= 5) {
            return new RepeatDecision(false, "", "Heuristic sufficiency threshold reached; more searching is not justified by this rule.");
        }
        String concepts = String.join(" ", idea.searchableTechnicalConcepts().stream().limit(5).toList());
        String suffix = iteration == 1 ? "field validation reliability" : "deployment safety evaluation";
        String query = (concepts.isBlank() ? idea.problem() : concepts) + " " + suffix;
        return new RepeatDecision(true, query,
                "Deterministic heuristic: fewer than five unique records were retrieved; run one narrower follow-up search.");
    }

    static List<EvidenceItem> filterRelevant(List<EvidenceItem> evidence, String query) {
        if (evidence.isEmpty()) {
            return evidence;
        }
        List<String> terms = technicalTerms(query);
        List<EvidenceItem> relevant = new ArrayList<>();
        for (EvidenceItem item : evidence) {
            if (!isUsableSource(item)) continue;
            String haystack = (safe(item.title()) + " " + safe(item.description()))
                    .toLowerCase(Locale.ROOT);
            long matches = terms.stream().filter(haystack::contains).count();
            if (terms.isEmpty() || matches >= 1) {
                relevant.add(item);
            }
            if (relevant.size() >= 12) {
                break;
            }
        }
        return List.copyOf(relevant);
    }

    private static final java.util.Set<String> GENERIC_CONTEXT_TERMS = java.util.Set.of(
            "system", "method", "device", "sensor", "sensors", "monitoring", "monitor",
            "detect", "detection", "affordable", "small", "elderly", "rural", "local",
            "people", "living", "limited", "internet", "continuous", "early", "solution",
            "solutions", "smart", "based", "using", "control", "management", "analysis",
            "platform", "data", "mobile", "wearable", "research", "patents", "patent",
            "approach", "automated", "automatic", "real", "time", "improve", "reduce",
            "reducing", "identifying", "identify", "low", "cost", "high", "novel", "tool"
    );

    static List<EvidenceItem> selectTopSources(IdeaDna idea, List<EvidenceItem> evidence) {
        return selectRelevantWithAudit(idea, evidence).selected();
    }

    static PriorArtSelection selectRelevantWithAudit(IdeaDna idea, List<EvidenceItem> evidence) {
        if (evidence == null || evidence.isEmpty()) {
            return new PriorArtSelection(List.of(), List.of());
        }
        List<String> allTerms = technicalTerms(
                idea.problem() + " " + idea.coreMechanism() + " "
                        + String.join(" ", idea.searchableTechnicalConcepts()));
        List<String> extractedCore = allTerms.stream()
                .filter(term -> !GENERIC_CONTEXT_TERMS.contains(term))
                .toList();
        List<String> coreTerms = extractedCore.isEmpty() ? allTerms : extractedCore;

        List<ScoredEvidence> scoredList = new ArrayList<>();
        List<ExcludedEvidence> excluded = new ArrayList<>();
        for (EvidenceItem item : evidence) {
            if (!isUsableSource(item)) {
                if (item != null) {
                    excluded.add(new ExcludedEvidence(reference(item), safe(item.title()), safe(item.source()),
                            safe(item.url()), safe(item.sourceType()), 0,
                            "Excluded: missing valid HTTP URL or blocked/placeholder page."));
                }
                continue;
            }
            String haystack = (safe(item.title()) + " " + safe(item.description())
                    + " " + safe(item.technicalMechanism())).toLowerCase(Locale.ROOT);
            List<String> matchedCore = coreTerms.stream().filter(haystack::contains).toList();
            List<String> matchedContext = allTerms.stream()
                    .filter(term -> !coreTerms.contains(term) && haystack.contains(term))
                    .toList();

            if (matchedCore.isEmpty()) {
                String reason = matchedContext.isEmpty()
                        ? "Excluded: no technical overlap with the submitted problem or mechanism."
                        : "Excluded: matches only generic/population terms (" + String.join(", ", matchedContext)
                                + ") without addressing the core problem or mechanism.";
                excluded.add(new ExcludedEvidence(reference(item), safe(item.title()), safe(item.source()),
                        safe(item.url()), safe(item.sourceType()), matchedContext.size(), reason));
                continue;
            }
            int score = matchedCore.size() * 6 + matchedContext.size();
            if ("Patent".equalsIgnoreCase(item.sourceType())) score += 6;
            if ("Google Patents".equals(item.source())) score += 3;
            if ("OpenAlex".equals(item.source()) && !safe(item.description()).isBlank()) score += 2;
            scoredList.add(new ScoredEvidence(item, score, matchedCore));
        }

        scoredList.sort((first, second) -> Integer.compare(second.score(), first.score()));
        List<EvidenceItem> selected = new ArrayList<>();
        for (int i = 0; i < scoredList.size(); i++) {
            ScoredEvidence entry = scoredList.get(i);
            if (selected.size() < 6) {
                selected.add(entry.item());
            } else {
                excluded.add(new ExcludedEvidence(reference(entry.item()), safe(entry.item().title()),
                        safe(entry.item().source()), safe(entry.item().url()), safe(entry.item().sourceType()),
                        entry.score(), "Excluded from top-6 selection: lower relevance score (" + entry.score()
                                + ") than higher-ranked matches."));
            }
        }
        return new PriorArtSelection(List.copyOf(selected), List.copyOf(excluded));
    }

    private record ScoredEvidence(EvidenceItem item, int score, List<String> matchedCore) {}

    record PriorArtSelection(List<EvidenceItem> selected, List<ExcludedEvidence> excluded) {}

    private static boolean isUsableSource(EvidenceItem item) {
        if (item == null || !safe(item.url()).matches("(?i)^https?://.+")) return false;
        String text = (safe(item.title()) + " " + safe(item.description())).toLowerCase(Locale.ROOT);
        return !text.contains("captcha")
                && !text.contains("cloudflare")
                && !text.contains("search result")
                && !text.contains("javascript is required")
                && !text.contains("checking your browser")
                && !text.contains("blocked");
    }

    private static List<String> technicalTerms(String text) {
        return ResearchText.concepts(safe(text)).stream()
                .flatMap(value -> java.util.Arrays.stream(value.split("\\s+")))
                .map(value -> value.toLowerCase(Locale.ROOT))
                .filter(value -> value.length() >= 4)
                .distinct()
                .limit(40)
                .toList();
    }

    PriorArtAnalysis analyze(IdeaDna idea, List<EvidenceItem> evidence) {
        if (evidence.isEmpty()) {
            return new PriorArtAnalysis(List.of(),
                    "No retrieved records are available for comparison; no prior-art conclusion can be drawn.");
        }
        List<PriorArtEntry> approaches = evidence.stream().limit(6).map(item -> {
            List<String> matched = ResearchText.matchingConcepts(
                    item.title() + " " + item.description(), idea.searchableTechnicalConcepts());
            String sourceFinding = item.description().isBlank()
                    ? "The source page provides a title but no usable abstract or excerpt; its technical claims cannot be expanded safely."
                    : "Available excerpt: " + ResearchText.compact(item.description(), 420);
            String similarity = matched.isEmpty()
                    ? "Source-level similarity cannot be confirmed from the currently available title and excerpt. It should be checked against the full source."
                    : "This source discusses " + String.join(", ", matched)
                            + ", which overlaps with the proposed technical scope.";
            String difference = "The proposed mechanism is " + idea.coreMechanism()
                    + " This source must be opened before concluding whether it uses the same sensing, processing, user workflow, or integration approach.";
            String limitation = item.description().isBlank()
                    ? "No abstract or technical excerpt is available. Documented limitations are not established."
                    : "The excerpt supports only a limited comparison. It does not establish measured accuracy, deployment performance, cost, or end-to-end validation.";
            return new PriorArtEntry(reference(item), item.title(), similarity, difference, limitation);
        }).toList();
        return new PriorArtAnalysis(approaches,
                "Source comparisons below use only titles and excerpts actually retrieved. Similarities are overlapping concepts; differences and limitations require full-source review.");
    }

    static List<EvidenceItem> deduplicate(List<EvidenceItem> items) {
        Map<String, EvidenceItem> unique = new LinkedHashMap<>();
        for (EvidenceItem item : items) {
            if (item == null) {
                continue;
            }
            String url = safe(item.url()).trim();
            String id = safe(item.id()).trim();
            String key = canonicalUrl(url);
            if (key.isBlank()) {
                key = safe(item.source()).trim() + ":" + id;
            }
            if (!key.equals(":") && !key.endsWith(":")) {
                EvidenceItem normalized = new EvidenceItem(id, ResearchText.cleanText(safe(item.title())).trim(),
                        ResearchText.cleanText(safe(item.source())).trim(),
                        url, safe(item.year()).trim(), ResearchText.compact(item.description(), 1600),
                        safe(item.sourceType()).trim(), safe(item.organization()).trim(),
                        safe(item.technicalMechanism()).trim(), item.authors(),
                        safe(item.doi()).trim(), safe(item.publicationDate()).trim(),
                        safe(item.filingDate()).trim());
                unique.merge(key, normalized, PriorArtIntelligence::mergeMetadata);
            }
        }
        return new ArrayList<>(unique.values());
    }

    private static EvidenceItem mergeMetadata(EvidenceItem preferred, EvidenceItem additional) {
        List<String> authors = new ArrayList<>(preferred.authors());
        for (String author : additional.authors()) {
            if (!authors.contains(author) && authors.size() < 8) authors.add(author);
        }
        return new EvidenceItem(
                preferred.id(),
                preferred.title().isBlank() ? additional.title() : preferred.title(),
                preferred.source(),
                preferred.url().isBlank() ? additional.url() : preferred.url(),
                preferred.year().isBlank() ? additional.year() : preferred.year(),
                preferred.description().isBlank() ? additional.description() : preferred.description(),
                preferred.sourceType().isBlank() ? additional.sourceType() : preferred.sourceType(),
                preferred.organization().isBlank() ? additional.organization() : preferred.organization(),
                preferred.technicalMechanism().isBlank()
                        ? additional.technicalMechanism() : preferred.technicalMechanism(),
                List.copyOf(authors),
                preferred.doi().isBlank() ? additional.doi() : preferred.doi(),
                preferred.publicationDate().isBlank()
                        ? additional.publicationDate() : preferred.publicationDate(),
                preferred.filingDate().isBlank() ? additional.filingDate() : preferred.filingDate());
    }

    static String reference(EvidenceItem item) {
        return safe(item.source()) + ":" + safe(item.id());
    }

    static String evidenceForPrompt(List<EvidenceItem> evidence) {
        return evidenceForPrompt(evidence, 6, 600);
    }

    /**
     * Bounded evidence rendering. Reflection prompts must stay inside the
     * provider token budget; sending every record caused HTTP 429 responses.
     */
    static String evidenceForPrompt(List<EvidenceItem> evidence, int maxRecords, int maxDescription) {
        if (evidence.isEmpty()) {
            return "No records were retrieved.";
        }
        StringBuilder builder = new StringBuilder();
        for (EvidenceItem item : evidence.stream().limit(Math.max(1, maxRecords)).toList()) {
            builder.append("- reference=").append(reference(item)).append(" | source=").append(item.source())
                    .append(" | title=").append(item.title()).append(" | url=").append(item.url());
            if (!safe(item.sourceType()).isBlank()) {
                builder.append(" | sourceType=").append(item.sourceType());
            }
            if (!safe(item.year()).isBlank()) {
                builder.append(" | year=").append(item.year());
            }
            if (!item.authors().isEmpty()) {
                builder.append(" | authors=").append(String.join(", ", item.authors()));
            }
            if (!safe(item.doi()).isBlank()) {
                builder.append(" | doi=").append(item.doi());
            }
            if (!safe(item.publicationDate()).isBlank()) {
                builder.append(" | publicationDate=").append(item.publicationDate());
            }
            if (!safe(item.filingDate()).isBlank()) {
                builder.append(" | filingDate=").append(item.filingDate());
            }
            if (!safe(item.organization()).isBlank()) {
                builder.append(" | publisherOrAssignee=").append(item.organization());
            }
            if (!safe(item.description()).isBlank()) {
                builder.append(" | description=")
                        .append(item.description(), 0, Math.min(item.description().length(), maxDescription));
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    private static String canonicalUrl(String value) {
        if (value.isBlank()) {
            return "";
        }
        try {
            var uri = java.net.URI.create(value).normalize();
            return new java.net.URI(uri.getScheme(), uri.getAuthority(), uri.getPath(), uri.getQuery(), null)
                    .toASCIIString();
        } catch (java.net.URISyntaxException | IllegalArgumentException exception) {
            return value;
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}

record SearchBatch(List<EvidenceItem> evidence, List<ToolExecution> executions, List<String> warnings) {}

record RepeatDecision(boolean repeat, String query, String reason) {}
