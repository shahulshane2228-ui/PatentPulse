package com.patentpulse;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OpenAlexToolTest {
    @Test
    void reconstructsAbstractWordsInTheirOriginalPositions() {
        JsonObject invertedIndex = JsonParser.parseString("""
                {"Sensors":[2],"Wearable":[0],"device":[1],"for":[3],"workers.":[4]}
                """).getAsJsonObject();

        assertEquals("Wearable device Sensors for workers.", OpenAlexTool.reconstructAbstract(invertedIndex));
    }

    @Test
    void parsesAuthorsPublicationDateAndDoiFromWorks() {
        String response = """
                {
                  "results": [{
                    "id": "https://openalex.org/W123",
                    "title": "Predictive irrigation",
                    "publication_year": 2025,
                    "publication_date": "2025-04-02",
                    "doi": "https://doi.org/10.1234/irrigation",
                    "authorships": [
                      {"author":{"display_name":"Alex Researcher"}},
                      {"author":{"display_name":"Morgan Scientist"}}
                    ],
                    "primary_location":{"source":{"display_name":"Agricultural Systems"}},
                    "abstract_inverted_index":{"Soil":[0],"moisture":[1],"forecasting":[2]}
                  }]
                }
                """;

        EvidenceItem paper = OpenAlexTool.parseWorks(response).get(0);

        assertEquals("Alex Researcher, Morgan Scientist", String.join(", ", paper.authors()));
        assertEquals("Agricultural Systems", paper.organization());
        assertEquals("https://doi.org/10.1234/irrigation", paper.doi());
        assertEquals("2025-04-02", paper.publicationDate());
    }
}
