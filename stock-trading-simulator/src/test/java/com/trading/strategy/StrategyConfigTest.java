package com.trading.strategy;

import com.trading.config.AgentConfig;
import com.trading.config.RiskControlConfig;
import com.trading.config.StrategyParameters;
import com.trading.model.AgentType;
import com.trading.model.TradingRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Parameterisation of the moving-average strategy and the validation that runs
 * when the factory builds it.
 */
class StrategyConfigTest {

    @Test
    @DisplayName("default parameters preserve the old 3/8 crossover and three-lot sizing")
    void defaultMomentumKeepsLegacyBehaviour() {
        MomentumStrategy strategy = (MomentumStrategy) StrategyFactory.create(
                agent("momentum", Map.of(), Map.of()), 1, 2.0);

        OrderIntent intent = strategy.decide(context());

        assertEquals(Action.BUY, intent.getAction());
        assertEquals(3 * TradingRules.BUY_LOT_SIZE, intent.getQuantity());
        assertTrue(intent.getRationale().contains("SMA3"), intent.getRationale());
        assertTrue(intent.getRationale().contains("SMA8"), intent.getRationale());
    }

    @Test
    @DisplayName("ma.short and ma.long are read from the parameter map")
    void configuredWindowsChangeTheSignalAndText() {
        MomentumStrategy strategy = (MomentumStrategy) StrategyFactory.create(
                agent("momentum", Map.of(), Map.of("ma.short", "2", "ma.long", "4")),
                1, 2.0);

        OrderIntent intent = strategy.decide(context());

        assertEquals(Action.BUY, intent.getAction());
        assertTrue(intent.getRationale().contains("SMA2"), intent.getRationale());
        assertTrue(intent.getRationale().contains("SMA4"), intent.getRationale());
    }

    @Test
    @DisplayName("position.fraction scales the affordable lots")
    void positionFractionScalesSizing() {
        MomentumStrategy strategy = (MomentumStrategy) StrategyFactory.create(
                agent("momentum", Map.of(), Map.of("position.fraction", "0.2")),
                1, 2.0);

        OrderIntent intent = strategy.decide(context());

        assertEquals(Action.BUY, intent.getAction());
        assertEquals(TradingRules.BUY_LOT_SIZE, intent.getQuantity());
    }

    @Test
    @DisplayName("configured thresholds can suppress the default signal")
    void configuredThresholdsCanHold() {
        MomentumStrategy strategy = (MomentumStrategy) StrategyFactory.create(
                agent("momentum", Map.of(),
                        Map.of("buy.threshold", "5.0", "sell.threshold", "-5.0")),
                1, 2.0);

        OrderIntent intent = strategy.decide(context());

        assertEquals(Action.HOLD, intent.getAction());
        assertTrue(intent.getRationale().contains("no clear trend"), intent.getRationale());
    }

    @Test
    @DisplayName("position.fraction=0.5 floors affordable lots and keeps whole lots")
    void positionFractionHalfFloorsToWholeLots() {
        MomentumStrategy strategy = (MomentumStrategy) StrategyFactory.create(
                agent("momentum", Map.of(),
                        Map.of("position.fraction", "0.5", "max.buy.lots", "10")),
                1, 2.0);

        OrderIntent intent = strategy.decide(context());

        assertEquals(Action.BUY, intent.getAction());
        // 100,000 / (106.05 * 100) = 9 affordable lots; 9 * 0.5 = 4.5 -> 4 lots.
        assertEquals(4 * TradingRules.BUY_LOT_SIZE, intent.getQuantity());
        assertEquals(0, intent.getQuantity() % TradingRules.BUY_LOT_SIZE);
    }

    @Test
    @DisplayName("insufficient cash for one lot produces HOLD, not a fractional or odd-lot buy")
    void insufficientCashHoldsForWholeLot() {
        MomentumStrategy strategy = (MomentumStrategy) StrategyFactory.create(
                agent("momentum", Map.of(), Map.of("position.fraction", "0.5")),
                1, 2.0);

        OrderIntent intent = strategy.decide(context(100.0));

        assertEquals(Action.HOLD, intent.getAction());
        assertTrue(intent.getRationale().contains("not enough cash"), intent.getRationale());
    }

    @Test
    @DisplayName("invalid windows, thresholds, sizing and fraction fail loudly")
    void invalidMomentumParametersAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> create("momentum",
                Map.of("ma.short", "0")));
        assertThrows(IllegalArgumentException.class, () -> create("momentum",
                Map.of("ma.short", "10", "ma.long", "5")));
        assertThrows(IllegalArgumentException.class, () -> create("momentum",
                Map.of("buy.threshold", "0")));
        assertThrows(IllegalArgumentException.class, () -> create("momentum",
                Map.of("sell.threshold", "0")));
        assertThrows(IllegalArgumentException.class, () -> create("momentum",
                Map.of("position.fraction", "1.5")));
        assertThrows(IllegalArgumentException.class, () -> create("momentum",
                Map.of("max.buy.lots", "0")));
        assertThrows(IllegalArgumentException.class, () -> create("random",
                Map.of("random.max.sell.lots", "0")));
        assertThrows(IllegalArgumentException.class, () -> create("random",
                Map.of("random.no.book.deviation", "0")));
    }

    @Test
    @DisplayName("history requirement follows the configured long window")
    void historyRequirementUsesMomentumWindow() {
        AgentConfig defaultAgent = agent("momentum", Map.of(), Map.of());
        assertEquals(StrategyDefaults.MA_LONG, StrategyFactory.historyRequirement(defaultAgent));

        AgentConfig longAgent = agent("momentum", Map.of(), Map.of("ma.long", "20"));
        assertEquals(20, StrategyFactory.historyRequirement(longAgent));
    }

    private static final List<Double> HISTORY = List.of(100.0, 100.0, 100.0, 101.0,
            102.0, 103.0, 104.0, 105.0, 106.0);

    private static StrategyContext context() {
        return context(100_000.0);
    }

    private static StrategyContext context(double cash) {
        return StrategyTestSupport.context(106.0, HISTORY,
                StrategyTestSupport.account(cash), 10);
    }

    private static TradingStrategy create(String strategy, Map<String, String> params) {
        return StrategyFactory.create(agent(strategy, Map.of(), params), 1, 2.0);
    }

    private static AgentConfig agent(String strategy,
                                     Map<String, String> global,
                                     Map<String, String> local) {
        return new AgentConfig("AI_1", AgentType.AI, 100_000.0, Map.of(),
                strategy, 1, false, RiskControlConfig.disabled(),
                StrategyParameters.defaults(), global, local);
    }
}
