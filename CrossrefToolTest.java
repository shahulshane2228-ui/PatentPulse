package com.patentpulse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CrossrefToolTest {
    @Test
    void extractsAcademicMetadataAndOriginalSourceLink() {
        String response = """
                {
                  "message": {
                    "items": [{
                      "DOI": "10.1234/irrigation.2025",
                      "title": ["Predictive irrigation from soil moisture and weather"],
                      "author": [
                        {"given": "Alex", "family": "Researcher"},
                        {"name": "Open Agriculture Lab"}
                      ],
                      "publisher": "Example University Press",
                      "URL": "https://doi.org/10.1234/irrigation.2025",
                      "abstract": "<jats:p>Soil sensors support predictive water management.</jats:p>",
                      "published-online": {"date-parts": [[2025, 3, 12]]}
                    }]
                  }
                }
                """;

        List<EvidenceItem> evidence = CrossrefTool.parseWorks(response);

        assertEquals(1, evidence.size());
        EvidenceItem paper = evidence.get(0);
        assertEquals("Predictive irrigation from soil moisture and weather", paper.title());
        assertEquals(List.of("Alex Researcher", "Open Agriculture Lab"), paper.authors());
        assertEquals("Example University Press", paper.organization());
        assertEquals("10.1234/irrigation.2025", paper.doi());
        assertEquals("2025-3-12", paper.publicationDate());
        assertEquals("2025", paper.year());
        assertEquals("Soil sensors support predictive water management.", paper.description());
        assertEquals("https://doi.org/10.1234/irrigation.2025", paper.url());
    }
}
