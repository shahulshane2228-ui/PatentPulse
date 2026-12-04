package com.patentpulse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetrievalRouterTest {
    @Test
    void usesTheFirstConfiguredProviderThatSucceeds() {
        RetrievalRouter router = new RetrievalRouter(List.of(primary(true), backup(true)));

        ToolResult result = router.search("crop disease");

        assertEquals("primary", result.tool());
        assertEquals(1, result.evidence().size());
        assertTrue(result.error() == null || result.error().isBlank());
    }

    @Test
    void failsOverToTheBackupProviderOnlyWhenThePrimaryFails() {
        RetrievalRouter router = new RetrievalRouter(List.of(primary(false), backup(true)));

        ToolResult result = router.search("crop disease");

        assertEquals("backup", result.tool());
        assertEquals(1, result.evidence().size());
        assertTrue(result.error() == null || result.error().isBlank());
    }

    @Test
    void returnsFailureWhenNoProviderIsConfigured() {
        RetrievalRouter router = new RetrievalRouter(List.of());

        ToolResult result = router.search("crop disease");

        assertTrue(result.error() != null && result.error().contains("No web retrieval provider"));
    }

    private static RetrievalProvider primary(boolean available) {
        return new RetrievalProvider() {
            @Override
            public String name() {
                return "primary";
            }

            @Override
            public boolean configured() {
                return true;
            }

            @Override
            public ToolResult search(String query) {
                if (!available) {
                    return ToolResult.failure("primary", "primary authentication failed");
                }
                return ToolResult.success("primary", List.of(
                        new EvidenceItem("https://primary.test/record", "Primary retrieved record",
                                "primary", "https://primary.test/record", "2025",
                                "Retrieved primary excerpt about crop disease detection.")));
            }

            @Override
            public ProviderStatus checkProviderAvailability() {
                return new ProviderStatus(name(), true, available, available ? "available" : "unavailable");
            }
        };
    }

    private static RetrievalProvider backup(boolean available) {
        return new RetrievalProvider() {
            @Override
            public String name() {
                return "backup";
            }

            @Override
            public boolean configured() {
                return true;
            }

            @Override
            public ToolResult search(String query) {
                if (!available) {
                    return ToolResult.failure("backup", "backup rate limit exceeded");
                }
                return ToolResult.success("backup", List.of(
                        new EvidenceItem("https://backup.test/record", "Backup retrieved record",
                                "backup", "https://backup.test/record", "2025",
                                "Retrieved backup excerpt about crop disease detection.")));
            }

            @Override
            public ProviderStatus checkProviderAvailability() {
                return new ProviderStatus(name(), true, available, available ? "available" : "unavailable");
            }
        };
    }
}
