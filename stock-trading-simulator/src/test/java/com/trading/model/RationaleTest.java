package com.trading.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Structured rationale formatting and parsing.
 */
class RationaleTest {

    @Test
    @DisplayName("separators, commas and line breaks survive a format/parse round-trip")
    void roundTripsSpecialCharacters() {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("strategy", "momentum");
        attributes.put("detail", "a;b=c\\d, line two\nline three");

        String formatted = Rationale.format(attributes);

        assertTrue(formatted.contains("line two\nline three"),
                "commas and line breaks must stay raw for the CSV layer");
        assertEquals(attributes, Rationale.parse(formatted));
    }

    @Test
    @DisplayName("a rationale is truncated at 500 characters")
    void truncatesAtLimit() {
        String value = "x".repeat(600);
        String result = Rationale.format(Map.of("detail", value));

        assertEquals(Rationale.MAX_LENGTH, result.length());
    }

    @Test
    @DisplayName("appending a rejection reason never drops that reason")
    void appendKeepsTheSuffix() {
        String base = "detail=" + "x".repeat(600);
        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("status", "REJECTED");
        extra.put("reason", "INSUFFICIENT_CASH");
        String result = Rationale.append(base, extra);

        assertTrue(result.length() <= Rationale.MAX_LENGTH);
        assertTrue(result.endsWith("status=REJECTED;reason=INSUFFICIENT_CASH"), result);
        assertEquals("REJECTED", Rationale.parse(result).get("status"));
        assertEquals("INSUFFICIENT_CASH", Rationale.parse(result).get("reason"));
    }
}
