package com.graduation.smartwebtest.casework;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import org.junit.jupiter.api.Test;

class CaseGenerationParserTest {
    private final CaseGenerationParser parser = new CaseGenerationParser(new ObjectMapper());

    @Test
    void acceptsOnlyTheDeclaredEnvelopeAndFields() {
        String valid = """
            {"cases":[{"title":"登录失败","pagePath":"/login","steps":[
              {"action":"goto","targetElementId":null,"params":{"path":"/login"},
               "expected":{"kind":"urlContains","value":"/login"}}
            ]}]}
            """;
        assertEquals(1, parser.parse(valid, 1).size());
        assertThrows(ApiException.class, () -> parser.parse(valid.replace("\"cases\":", "\"extra\":1,\"cases\":"), 1));
        assertThrows(ApiException.class, () -> parser.parse(valid.replace("\"action\":\"goto\"", "\"action\":\"shell\""), 1));
        assertThrows(ApiException.class, () -> parser.parse(valid + "{}", 1));
    }

    @Test
    void rejectsDuplicateJsonKeys() {
        String duplicate = """
            {"cases":[],"cases":[{"title":"x","pagePath":"/login","steps":[]}]}
            """;
        assertThrows(ApiException.class, () -> parser.parse(duplicate, 1));
    }
}
