package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.engine.MatchingEngine;
import com.trading.model.AgentType;
import com.trading.model.FeeSchedule;
import com.trading.model.Side;
import com.trading.strategy.OrderIntent;
import com.trading.strategy.StrategyContext;
import com.trading.strategy.TradingStrategy;
import com.trading.ui.chart.ChartClock;
import com.trading.ui.javafx.data.MarketDataCollector;
import com.trading.ui.javafx.data.TradeRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The post-tick hook sees the complete volume, not the partial volume visible
 * to an agent while it was deciding.
 */
class TickCompleteHookTest {

    @Test
    @DisplayName("onTickComplete receives the full volume for every agent")
    void hookSeesCompleteTickVolume() {
        AgentConfig a = new AgentConfig("A", AgentType.AI, 100_000,
                Map.of(), "test", 1, false);
        AgentConfig b = new AgentConfig("B", AgentType.AI, 100_000,
                Map.of(), "test", 1, false);
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("A", 100_000);
        engine.addAccount("B", 100_000);
        engine.endowShares("B", "AAPL", 100, 100.0);

        CapturingStrategy buy = new CapturingStrategy(Side.BUY);
        CapturingStrategy sell = new CapturingStrategy(Side.SELL);
        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put("A", new Agent(a, buy));
        agents.put("B", new Agent(b, sell));

        AppConfig config = new AppConfig(
                Map.of("AAPL", 100.0), Set.of(), List.of(a, b),
                1, 100, 0, 1.0, 2.0, FeeSchedule.ZERO, false, List.of(), 42,
                Path.of("data-test"), null);
        SimulationMarket market = new SimulationMarket(config, engine, agents);
        new SimulationRunner(market).tick(1);

        assertEquals(100, buy.volume);
        assertEquals(100, sell.volume);
        assertEquals(100.0, buy.price, 1e-9);

        ChartClock clock = new ChartClock(LocalDateTime.of(2026, 12, 4, 9, 30),
                1, 100);
        MarketDataCollector collector = new MarketDataCollector(market, clock);
        collector.onTick(1, engine.getTradesSince(0));
        List<TradeRecord> records = collector.tradeRecords();
        assertEquals(1, records.size());
        assertEquals("AAPL", records.get(0).getSymbol());
        assertEquals(100, records.get(0).getQuantity());
        assertEquals("A", records.get(0).getBuyerId());
        assertEquals("B", records.get(0).getSellerId());
    }

    private static final class CapturingStrategy implements TradingStrategy {
        private final Side side;
        private int volume;
        private double price;

        private CapturingStrategy(Side side) {
            this.side = side;
        }

        @Override
        public String getName() {
            return "capture-" + side;
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            return side == Side.BUY
                    ? OrderIntent.buy("AAPL", 100.0, 100, "test")
                    : OrderIntent.sell("AAPL", 100.0, 100, "test");
        }

        @Override
        public void onTickComplete(int tick, Map<String, Double> prices,
                                   Map<String, Long> volumes) {
            volume = volumes.getOrDefault("AAPL", 0L).intValue();
            price = prices.getOrDefault("AAPL", 0.0);
        }
    }
}
