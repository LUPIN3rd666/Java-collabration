package com.trading.engine;

import com.trading.model.Side;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Per-symbol tick volume used by the LLM K-line prompt.
 */
class TickVolumeTest {

    @Test
    @DisplayName("volume is aggregated per symbol and reset by the runner")
    void aggregatesAndResets() {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0, "GOOGL", 200.0));
        engine.addAccount("buyer", 100_000);
        engine.addAccount("seller", 100_000);
        engine.endowShares("seller", "AAPL", 100, 100.0);

        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 60);
        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 40);

        assertEquals(100, engine.getTickVolume("AAPL"));
        assertEquals(0, engine.getTickVolume("GOOGL"));
        assertEquals(100L, engine.getTickVolumes().get("AAPL"));

        engine.resetTickVolume();

        assertEquals(0, engine.getTickVolume("AAPL"));
        assertEquals(Map.of(), engine.getTickVolumes());
    }
}
