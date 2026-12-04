package com.patentpulse;

/**
 * A web retrieval source. Implementations must never invent results: a failed
 * request returns an error and an empty evidence list.
 */
interface RetrievalProvider {
    String name();

    boolean configured();

    ToolResult search(String query);

    ProviderStatus checkProviderAvailability();
}
