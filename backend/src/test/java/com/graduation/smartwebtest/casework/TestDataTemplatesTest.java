package com.graduation.smartwebtest.casework;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class TestDataTemplatesTest {
    private static final java.util.function.Function<String, String> NO_LAST_RUN = spec -> null;

    @Test
    void resolvesUniqueAndBoundaryValues() {
        String first = TestDataTemplates.resolve("{{randomEmail}}", NO_LAST_RUN);
        String second = TestDataTemplates.resolve("{{randomEmail}}", NO_LAST_RUN);
        assertTrue(first.matches("webtest\\.[a-f0-9]{8}@example\\.com"));
        assertNotEquals(first, second);

        String text = TestDataTemplates.resolve("{{randomString:12}}", NO_LAST_RUN);
        assertEquals(12, text.length());
        assertTrue(text.matches("[A-Za-z0-9]{12}"));

        int number = Integer.parseInt(TestDataTemplates.resolve("{{randomInt:10:10}}", NO_LAST_RUN));
        assertEquals(10, number);
        assertTrue(TestDataTemplates.resolve("{{uuid}}", NO_LAST_RUN).contains("-"));
        assertTrue(TestDataTemplates.resolve("{{timestamp}}", NO_LAST_RUN).matches("\\d{13}"));
    }

    @Test
    void supportsMultipleTemplatesInOneValue() {
        String value = TestDataTemplates.resolve("{{randomString:4}}-{{randomInt:7:7}}", NO_LAST_RUN);
        assertTrue(value.matches("[A-Za-z0-9]{4}-7"));
    }

    @Test
    void resolvesLastRunThroughResolver() {
        AtomicReference<String> requested = new AtomicReference<>();
        String value = TestDataTemplates.resolve("{{lastRun:41:RUN_INPUT_EMAIL}}", spec -> {
            requested.set(spec);
            return "registered@example.com";
        });
        assertEquals("41:RUN_INPUT_EMAIL", requested.get());
        assertEquals("registered@example.com", value);
    }

    @Test
    void rejectsUnknownOrInvalidTemplates() {
        assertThrows(IllegalArgumentException.class,
            () -> TestDataTemplates.resolve("{{unknownToken}}", NO_LAST_RUN));
        assertThrows(IllegalArgumentException.class,
            () -> TestDataTemplates.resolve("{{randomInt:5:1}}", NO_LAST_RUN));
        assertThrows(IllegalArgumentException.class,
            () -> TestDataTemplates.resolve("{{lastRun:abc:RUN_INPUT_X}}", NO_LAST_RUN));
    }
}
