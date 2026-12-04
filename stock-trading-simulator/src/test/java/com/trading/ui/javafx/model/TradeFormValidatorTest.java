package com.trading.ui.javafx.model;

import com.trading.model.Side;
import com.trading.model.TraderKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Form permissions and numeric validation, without any JavaFX toolkit.
 */
class TradeFormValidatorTest {

    @Test
    @DisplayName("MANUAL can submit a valid 100-share order")
    void validManualOrder() {
        TradeFormValidator.ValidationResult result = TradeFormValidator.validate(
                TraderKind.MANUAL, "AAPL", Side.BUY, "175.50", "100");

        assertTrue(result.isValid(), result.getMessage());
        assertEquals(175.50, result.getPrice(), 1e-9);
        assertEquals(100, result.getQuantity());
    }

    @Test
    @DisplayName("STRATEGY and LLM are blocked by the form")
    void onlyManualCanSubmit() {
        assertFalse(TradingPolicy.canSubmit(TraderKind.STRATEGY));
        assertFalse(TradingPolicy.canSubmit(TraderKind.LLM));
        assertFalse(TradeFormValidator.validate(
                TraderKind.STRATEGY, "AAPL", Side.BUY, "100.00", "100").isValid());
        assertFalse(TradeFormValidator.validate(
                TraderKind.LLM, "AAPL", Side.BUY, "100.00", "100").isValid());
    }

    @Test
    @DisplayName("quantity must be a positive 100-share multiple")
    void quantityLotRule() {
        assertFalse(TradeFormValidator.validate(
                TraderKind.MANUAL, "AAPL", Side.BUY, "100.00", "150").isValid());
        assertFalse(TradeFormValidator.validate(
                TraderKind.MANUAL, "AAPL", Side.BUY, "100.00", "0").isValid());
        assertFalse(TradeFormValidator.validate(
                TraderKind.MANUAL, "AAPL", Side.BUY, "100.00", "-100").isValid());
        assertTrue(TradeFormValidator.validate(
                TraderKind.MANUAL, "AAPL", Side.SELL, "100.00", "200").isValid());
    }

    @Test
    @DisplayName("price must be positive and a multiple of the 0.01 tick")
    void priceTickRule() {
        assertFalse(TradeFormValidator.validate(
                TraderKind.MANUAL, "AAPL", Side.BUY, "0", "100").isValid());
        assertFalse(TradeFormValidator.validate(
                TraderKind.MANUAL, "AAPL", Side.BUY, "100.001", "100").isValid());
        assertFalse(TradeFormValidator.validate(
                TraderKind.MANUAL, "AAPL", Side.BUY, "abc", "100").isValid());
        assertTrue(TradeFormValidator.validate(
                TraderKind.MANUAL, "AAPL", Side.BUY, "100.01", "100").isValid());
    }

    @Test
    @DisplayName("missing symbol or side is rejected")
    void requiredFields() {
        assertFalse(TradeFormValidator.validate(
                TraderKind.MANUAL, "", Side.BUY, "100.00", "100").isValid());
        assertFalse(TradeFormValidator.validate(
                TraderKind.MANUAL, "AAPL", null, "100.00", "100").isValid());
    }
}
