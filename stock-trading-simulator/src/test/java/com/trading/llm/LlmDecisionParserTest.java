package com.trading.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Strict JSON protocol of the LLM trader.
 */
class LlmDecisionParserTest {

    @Test
    @DisplayName("WAIT is accepted and keeps the optional reason")
    void parsesWait() {
        LlmDecision decision = LlmDecisionParser.parse("{\"action\":\"WAIT\",\"reason\":\"no edge\"}");

        assertEquals(LlmDecision.Kind.WAIT, decision.getKind());
        assertEquals("no edge", decision.getReason());
    }

    @Test
    @DisplayName("BUY/SELL carry price, quantity and optional symbol")
    void parsesBuyAndSell() {
        LlmDecision buy = LlmDecisionParser.parse(
                "{\"action\":\"BUY\",\"symbol\":\"aapl\",\"price\":175.5,\"quantity\":100}");
        assertEquals(LlmDecision.Kind.BUY, buy.getKind());
        assertEquals("AAPL", buy.getSymbol());
        assertEquals(175.5, buy.getPrice(), 1e-9);
        assertEquals(100, buy.getQuantity());

        LlmDecision sell = LlmDecisionParser.parse(
                "{\"action\":\"SELL\",\"symbol\":\"AAPL\",\"price\":176.0,"
                        + "\"quantity\":100,\"reason\":\"take profit\"}");
        assertEquals(LlmDecision.Kind.SELL, sell.getKind());
        assertEquals("AAPL", sell.getSymbol());
        assertEquals(176.0, sell.getPrice(), 1e-9);
    }

    @Test
    @DisplayName("BUY/SELL without a symbol are rejected (no focus fallback)")
    void symbolIsMandatory() {
        assertThrows(LlmProtocolException.class,
                () -> LlmDecisionParser.parse(
                        "{\"action\":\"BUY\",\"price\":100.0,\"quantity\":100}"));
        assertThrows(LlmProtocolException.class,
                () -> LlmDecisionParser.parse(
                        "{\"action\":\"SELL\",\"price\":100.0,\"quantity\":100}"));
    }

    @Test
    @DisplayName("CANCEL accepts a numeric or string order id")
    void parsesCancel() {
        LlmDecision numeric = LlmDecisionParser.parse(
                "{\"action\":\"CANCEL\",\"orderId\":12,\"reason\":\"stale\"}");
        assertEquals(LlmDecision.Kind.CANCEL, numeric.getKind());
        assertEquals(12L, numeric.getOrderId());

        LlmDecision string = LlmDecisionParser.parse("{\"action\":\"CANCEL\",\"orderId\":\"42\"}");
        assertEquals(42L, string.getOrderId());
    }

    @Test
    @DisplayName("markdown fences are tolerated")
    void stripsMarkdownFence() {
        LlmDecision decision = LlmDecisionParser.parse(
                "```json\n{\"action\":\"WAIT\"}\n```");
        assertEquals(LlmDecision.Kind.WAIT, decision.getKind());
    }

    @Test
    @DisplayName("invalid JSON, actions and fields are rejected")
    void rejectsInvalidProtocol() {
        assertThrows(LlmProtocolException.class, () -> LlmDecisionParser.parse(""));
        assertThrows(LlmProtocolException.class, () -> LlmDecisionParser.parse("not json"));
        assertThrows(LlmProtocolException.class,
                () -> LlmDecisionParser.parse("{\"action\":\"HOLD\"}"));
        assertThrows(LlmProtocolException.class,
                () -> LlmDecisionParser.parse("{\"action\":\"BUY\",\"quantity\":100}"));
        assertThrows(LlmProtocolException.class,
                () -> LlmDecisionParser.parse(
                        "{\"action\":\"BUY\",\"price\":100,\"quantity\":1.5}"));
        assertThrows(LlmProtocolException.class,
                () -> LlmDecisionParser.parse(
                        "{\"action\":\"CANCEL\",\"orderId\":\"abc\"}"));
        assertThrows(LlmProtocolException.class,
                () -> LlmDecisionParser.parse(
                        "This is my answer: {\"action\":\"WAIT\"}"));
    }

    @Test
    @DisplayName("a reason may be omitted")
    void reasonIsOptional() {
        LlmDecision decision = LlmDecisionParser.parse(
                "{\"action\":\"BUY\",\"symbol\":\"AAPL\",\"price\":1.00,\"quantity\":100}");
        assertTrue(decision.getReason().isEmpty());
    }
}
