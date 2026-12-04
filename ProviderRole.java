package com.patentpulse;

/** Selects which configured provider should be preferred for a task. */
enum ProviderRole {
    /** Structured interpretation, planning, reflection, synthesis. */
    REASONING,
    /** Divergent concept generation and refinement. */
    CREATIVE,
    /** Adversarial review of generated concepts. */
    CRITIC
}
