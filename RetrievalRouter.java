package com.patentpulse;

import java.util.ArrayList;
import java.util.List;

/**
 * Web retrieval failover. The backup provider is used only when the primary
 * returns an error (authentication, quota, timeout, server failure). A valid
 * empty result set is a real answer and never triggers failover.
 */
final class RetrievalRouter implements RetrievalProvider {
    private final List<RetrievalProvider> providers;

    RetrievalRouter(List<RetrievalProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    @Override
    public String name() {
        return providers.isEmpty() ? "No web retrieval provider" : providers.get(0).name();
    }

    @Override
    public boolean configured() {
        return providers.stream().anyMatch(RetrievalProvider::configured);
    }

    @Override
    public ToolResult search(String query) {
        List<String> failures = new ArrayList<>();
        boolean foundConfiguredProvider = false;
        for (RetrievalProvider provider : providers) {
            if (!provider.configured()) {
                continue;
            }
            foundConfiguredProvider = true;
            ToolResult result = provider.search(query);
            if (result.error() == null || result.error().isBlank()) {
                return result;
            }
            failures.add(result.error());
        }
        if (!foundConfiguredProvider) {
            return ToolResult.failure(name(),
                    "No web retrieval provider is configured. Add TAVILY_API_KEY to the root .env file or environment.");
        }
        return ToolResult.failure(name(), String.join("; ", failures));
    }

    @Override
    public ProviderStatus checkProviderAvailability() {
        List<ProviderStatus> statuses = providers.stream()
                .filter(RetrievalProvider::configured)
                .map(RetrievalProvider::checkProviderAvailability)
                .toList();
        if (statuses.isEmpty()) {
            return new ProviderStatus(name(), false, false,
                    "No web retrieval provider is configured. Add TAVILY_API_KEY.", false, false);
        }
        ProviderStatus available = statuses.stream().filter(ProviderStatus::available).findFirst().orElse(null);
        if (available != null) {
            return available;
        }
        return statuses.get(0);
    }
}
