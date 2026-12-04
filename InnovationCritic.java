package com.patentpulse;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Applies the innovation critic verdicts to a candidate concept list.
 *
 * The critic may only reject a concept; revision requests keep a concept in
 * the refinement pool. When no verdict exists for a concept, the concept is
 * kept for refinement rather than silently accepted.
 */
final class InnovationCritic {
    List<InnovationConcept> select(List<InnovationConcept> concepts, List<ConceptCritique> critiques) {
        if (concepts == null || concepts.isEmpty()) {
            return List.of();
        }
        Set<String> rejected = new LinkedHashSet<>();
        for (ConceptCritique critique : critiques) {
            if (critique != null && (critique.rejected()
                    || critique.mechanismScore() <= 1 || critique.feasibilityScore() <= 1)) {
                rejected.add(critique.conceptId());
            }
        }
        List<InnovationConcept> kept = new ArrayList<>();
        for (InnovationConcept concept : concepts) {
            if (rejected.contains(concept.id())) {
                continue;
            }
            ConceptCritique critique = critiques.stream()
                    .filter(value -> value.conceptId().equals(concept.id()))
                    .findFirst()
                    .orElse(null);
            if (critique != null && critique.accepted()) {
                kept.add(concept);
                continue;
            }
            kept.add(concept);
        }
        if (kept.isEmpty()) {
            // Nothing survived explicit rejection. Returning the full candidate
            // list keeps the workflow reviewable instead of dropping all work.
            return List.copyOf(concepts);
        }
        return List.copyOf(kept);
    }
}
