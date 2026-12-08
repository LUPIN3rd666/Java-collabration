package com.trading.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Experiment-family classification used by the leaderboard type column.
 */
class TraderTypeTest {

    @Test
    @DisplayName("desk role and strategy name map to the seven experiment families")
    void mapsFamilies() {
        assertEquals(TraderType.MANUAL, TraderType.from(TraderKind.MANUAL, "hold"));
        assertEquals(TraderType.RANDOM, TraderType.from(TraderKind.STRATEGY, "random"));
        assertEquals(TraderType.MOMENTUM,
                TraderType.from(TraderKind.STRATEGY, "momentum"));
        assertEquals(TraderType.MEAN_REVERSION,
                TraderType.from(TraderKind.STRATEGY, "mean-reversion"));
        assertEquals(TraderType.GRID, TraderType.from(TraderKind.STRATEGY, "grid"));
        assertEquals(TraderType.RSI, TraderType.from(TraderKind.STRATEGY, "rsi"));
        assertEquals(TraderType.LLM, TraderType.from(TraderKind.LLM, "llm"));
    }

    @Test
    @DisplayName("risk wrappers are unwrapped and unknown strategies are OTHER")
    void unwrapsRiskAndFallsBack() {
        assertEquals(TraderType.MOMENTUM,
                TraderType.from(TraderKind.STRATEGY, "risk(momentum)"));
        assertEquals(TraderType.OTHER,
                TraderType.from(TraderKind.STRATEGY, "market-maker"));
        assertEquals(TraderType.MANUAL,
                TraderType.from(TraderKind.MANUAL, "risk(random)"));
    }
}
