package com.trading.ui.javafx.model;

import com.trading.model.TraderKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Switching the selected trader must update permissions, labels and the
 * equity-series key together.
 */
class TraderSwitchTest {

    private static TraderSwitchModel model() {
        return new TraderSwitchModel(List.of(
                new TraderOption("Human_1", TraderKind.MANUAL, "random"),
                new TraderOption("AI_1", TraderKind.STRATEGY, "grid"),
                new TraderOption("AI_2", TraderKind.LLM, "random")));
    }

    @Test
    @DisplayName("selecting MANUAL enables trading and hides strategy config")
    void manualSelection() {
        TraderSwitchModel model = model();
        model.select("Human_1");

        assertTrue(model.canTrade());
        assertFalse(model.canConfigureStrategy());
        assertEquals("Human_1", model.equitySeriesKey());
        assertEquals("Human_1 [人工]", model.getSelected().getLabel());
    }

    @Test
    @DisplayName("selecting STRATEGY disables trading and shows its strategy label")
    void strategySelection() {
        TraderSwitchModel model = model();
        model.select("AI_1");

        assertFalse(model.canTrade());
        assertTrue(model.canConfigureStrategy());
        assertEquals("AI_1 [网格策略]", model.getSelected().getLabel());
        assertEquals("AI_1", model.equitySeriesKey());
    }

    @Test
    @DisplayName("selecting LLM is read-only")
    void llmSelection() {
        TraderSwitchModel model = model();
        model.select("AI_2");

        assertFalse(model.canTrade());
        assertFalse(model.canConfigureStrategy());
        assertEquals("AI_2 [LLM]", model.getSelected().getLabel());
    }

    @Test
    @DisplayName("unknown trader is rejected and clear resets the selection")
    void invalidAndClear() {
        TraderSwitchModel model = model();
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> model.select("missing"));

        model.clearSelection();
        assertNull(model.getSelected());
        assertFalse(model.canTrade());
    }
}
