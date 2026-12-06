package com.trading.engine;

import com.trading.model.ClosedTrade;
import com.trading.model.FeeSchedule;
import com.trading.model.Side;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A sell execution records realized P&L against the seller's average cost.
 */
class ClosedTradeTest {

    @Test
    @DisplayName("a profitable sell creates one closed trade with net realized P&L")
    void sellCreatesClosedTrade() {
        MatchingEngine engine = new MatchingEngine(
                Map.of("AAPL", 100.0), Set.of(), FeeSchedule.ZERO);
        engine.addAccount("seller", 100_000.0);
        engine.addAccount("buyer", 100_000.0);
        engine.endowShares("seller", "AAPL", 100, 100.0);

        engine.submitLimitOrder("seller", "AAPL", Side.SELL, 110.00, 100);
        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 110.00, 100);

        List<ClosedTrade> closed = engine.getClosedTrades("seller");
        assertEquals(1, closed.size());
        ClosedTrade trade = closed.get(0);
        assertEquals("seller", trade.getAgentId());
        assertEquals(100, trade.getQuantity());
        assertEquals(100.0, trade.getEntryPrice(), 1e-9);
        assertEquals(110.0, trade.getExitPrice(), 1e-9);
        assertEquals(1_000.0, trade.getRealizedPnl(), 1e-9);
        assertTrue(trade.isWinner());
        assertTrue(engine.getClosedTrades("buyer").isEmpty());
    }
}
