package com.trading.engine;

import com.trading.model.Account;
import com.trading.model.FeeSchedule;
import com.trading.model.Order;
import com.trading.model.OrderStatus;
import com.trading.model.PriceBand;
import com.trading.model.Side;
import com.trading.model.Trade;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Behaviour of the matching core with A-share rules: executions, price-time
 * priority, frozen resources, price limits, the 100-share buy lot, T+1,
 * day rollover and transaction costs.
 */
class MatchingEngineTest {

    private MatchingEngine engine;

    @BeforeEach
    void setUp() {
        engine = new MatchingEngine(Map.of("AAPL", 100.0));
    }

    @Test
    @DisplayName("a crossing pair executes at the resting order's price")
    void fullyMatchesAtRestingPrice() {
        engine.addAccount("buyer", 10_000);
        engine.addAccount("seller", 10_000);
        engine.endowShares("seller", "AAPL", 100, 100.0);

        Order buy = engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        assertEquals(OrderStatus.NEW, buy.getStatus());
        assertEquals(0, engine.getTradeCount());

        Order sell = engine.submitLimitOrder("seller", "AAPL", Side.SELL, 99.00, 100);
        assertEquals(OrderStatus.FILLED, sell.getStatus());
        assertEquals(1, engine.getTradeCount());

        Trade trade = engine.getTrades().get(0);
        assertEquals(100.00, trade.getPrice(), 1e-9);
        assertEquals(100, trade.getQuantity());
        assertEquals("buyer", trade.getBuyerId());
        assertEquals("seller", trade.getSellerId());

        Account buyer = engine.getAccount("buyer");
        assertEquals(0.00, buyer.getAvailableCash(), 1e-6);
        assertEquals(0.00, buyer.getFrozenCash(), 1e-6);
        assertEquals(0, buyer.getAvailableShares("AAPL"));
        assertEquals(100, buyer.getTodayBoughtShares("AAPL"));
        assertEquals(100, buyer.getTotalShares("AAPL"));

        Account seller = engine.getAccount("seller");
        assertEquals(10_000.00, seller.getAvailableCash(), 1e-6);
        assertEquals(0, seller.getTotalShares("AAPL"));

        assertEquals(0, engine.getOpenQuantity("AAPL", Side.BUY));
        assertEquals(0, engine.getOpenQuantity("AAPL", Side.SELL));
        assertEquals(100.00, engine.getLastPrice("AAPL"), 1e-9);
    }

    @Test
    @DisplayName("fills record an average cost for the risk layer, including buyer fees")
    void averageCostIsRecordedOnFills() {
        engine.addAccount("buyer", 20_000);
        engine.addAccount("seller", 20_000);
        engine.endowShares("seller", "AAPL", 100, 100.0);

        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 100);

        assertEquals(100.00, engine.getAccount("buyer").getAverageCost("AAPL"), 1e-9);
        // The seller is flat again, so its cost entry is gone.
        assertEquals(0.00, engine.getAccount("seller").getAverageCost("AAPL"), 1e-9);

        MatchingEngine feeEngine = new MatchingEngine(Map.of("AAPL", 100.0),
                Set.of(), new FeeSchedule(0.001, 0.0, 0.0));
        feeEngine.addAccount("buyer", 20_000);
        feeEngine.addAccount("seller", 20_000);
        feeEngine.endowShares("seller", "AAPL", 100, 100.0);
        feeEngine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        feeEngine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 100);

        assertEquals(100.10, feeEngine.getAccount("buyer").getAverageCost("AAPL"), 1e-9);
    }

    @Test
    @DisplayName("a partial fill leaves the remainder resting and frozen")
    void partialFillLeavesRemainderInBook() {
        engine.addAccount("buyer", 10_000);
        engine.addAccount("seller", 10_000);
        engine.endowShares("seller", "AAPL", 40, 100.0);

        Order buy = engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 40);

        assertEquals(40, buy.getFilledQuantity());
        assertEquals(60, buy.getRemainingQuantity());
        assertTrue(engine.isActive(buy.getId()));
        assertEquals(60, engine.getOpenQuantity("AAPL", Side.BUY));
        assertEquals(0, engine.getOpenQuantity("AAPL", Side.SELL));

        Account buyer = engine.getAccount("buyer");
        assertEquals(0.00, buyer.getAvailableCash(), 1e-6);
        assertEquals(6_000.00, buyer.getFrozenCash(), 1e-6);
        assertEquals(0, buyer.getAvailableShares("AAPL"));
        assertEquals(40, buyer.getTodayBoughtShares("AAPL"));
        assertEquals(10_000.00, buyer.getAvailableCash() + buyer.getFrozenCash()
                + 40 * 100.0, 1e-6);
    }

    @Test
    @DisplayName("better price wins over earlier time; equal price is FIFO")
    void priceThenTimePriority() {
        engine.addAccount("seller1", 10_000);
        engine.addAccount("seller2", 10_000);
        engine.addAccount("seller3", 10_000);
        engine.addAccount("buyer", 100_000);
        engine.endowShares("seller1", "AAPL", 100, 100.0);
        engine.endowShares("seller2", "AAPL", 100, 100.0);
        engine.endowShares("seller3", "AAPL", 100, 100.0);

        engine.submitLimitOrder("seller1", "AAPL", Side.SELL, 100.00, 100);
        engine.submitLimitOrder("seller2", "AAPL", Side.SELL, 100.00, 100);
        engine.submitLimitOrder("seller3", "AAPL", Side.SELL, 99.00, 100);

        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        assertEquals("seller3", engine.getTrades().get(0).getSellerId(),
                "the 99.00 ask must be matched before the 100.00 asks");

        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        assertEquals("seller1", engine.getTrades().get(1).getSellerId(),
                "at an equal price the earlier order must be matched first");

        // 300 shares were offered, only 200 were bought, so seller2 is still resting.
        assertEquals(100, engine.getOpenQuantity("AAPL", Side.SELL));
        assertEquals("seller2", engine.getOrders("AAPL", Side.SELL, 5).get(0).getTraderId());
    }

    @Test
    @DisplayName("an unaffordable order is rejected without touching the book")
    void insufficientCashRejected() {
        engine.addAccount("buyer", 500);

        TradingException ex = assertThrows(TradingException.class,
                () -> engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100));

        assertEquals(TradingException.Reason.INSUFFICIENT_CASH, ex.getReason());
        assertEquals(0, engine.getTradeCount());
        assertEquals(500.00, engine.getAccount("buyer").getAvailableCash(), 1e-6);
        assertEquals(0, engine.getOpenQuantity("AAPL", Side.BUY));
    }

    @Test
    @DisplayName("selling more than the holding is rejected")
    void insufficientSharesRejected() {
        engine.addAccount("seller", 50_000);
        engine.endowShares("seller", "AAPL", 300, 100.0);

        TradingException ex = assertThrows(TradingException.class,
                () -> engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 400));

        assertEquals(TradingException.Reason.INSUFFICIENT_SHARES, ex.getReason());
        assertEquals(0, engine.getOpenQuantity("AAPL", Side.SELL));
    }

    @Test
    @DisplayName("frozen cash cannot be used twice and is released by cancel")
    void frozenCashPreventsOverCommitment() {
        engine.addAccount("buyer", 10_000);

        Order first = engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        Account account = engine.getAccount("buyer");
        assertEquals(0.00, account.getAvailableCash(), 1e-6);
        assertEquals(10_000.00, account.getFrozenCash(), 1e-6);

        TradingException ex = assertThrows(TradingException.class,
                () -> engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100));
        assertEquals(TradingException.Reason.INSUFFICIENT_CASH, ex.getReason());

        assertTrue(engine.cancelOrder(first.getId(), "buyer"));
        assertEquals(10_000.00, account.getAvailableCash(), 1e-6);
        assertEquals(0.00, account.getFrozenCash(), 1e-6);
        assertFalse(engine.isActive(first.getId()));
        assertEquals(OrderStatus.CANCELLED, first.getStatus());
    }

    @Test
    @DisplayName("self-trading is allowed, as on the exchange")
    void selfTradeIsAllowed() {
        engine.addAccount("trader", 20_000);
        engine.endowShares("trader", "AAPL", 100, 100.0);

        engine.submitLimitOrder("trader", "AAPL", Side.SELL, 100.00, 100);
        Order buy = engine.submitLimitOrder("trader", "AAPL", Side.BUY, 100.00, 100);

        assertEquals(1, engine.getTradeCount());
        Trade trade = engine.getTrades().get(0);
        assertEquals("trader", trade.getBuyerId());
        assertEquals("trader", trade.getSellerId());
        assertEquals(OrderStatus.FILLED, buy.getStatus());

        Account trader = engine.getAccount("trader");
        assertEquals(10_000.00, trader.getAvailableCash(), 1e-6);
        assertEquals(0, trader.getAvailableShares("AAPL"));
        assertEquals(100, trader.getTodayBoughtShares("AAPL"));
        assertEquals(0, trader.getFrozenShares("AAPL"));
        assertEquals(0, engine.getOpenQuantity("AAPL", Side.BUY));
        assertEquals(0, engine.getOpenQuantity("AAPL", Side.SELL));
    }

    @Test
    @DisplayName("each symbol has an independent book")
    void booksAreIndependentPerSymbol() {
        engine = new MatchingEngine(Map.of("AAPL", 100.0, "GOOGL", 200.0));
        engine.addAccount("buyer", 10_000);

        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);

        assertEquals(100, engine.getOpenQuantity("AAPL", Side.BUY));
        assertEquals(0, engine.getOpenQuantity("GOOGL", Side.BUY));
        assertEquals(200.00, engine.getLastPrice("GOOGL"), 1e-9);
        assertTrue(engine.getMarketDepth("GOOGL", 5).getBids().isEmpty());
        assertFalse(engine.getMarketDepth("AAPL", 5).getBids().isEmpty());
    }

    @Test
    @DisplayName("aggregated depth sums the remaining quantity per price")
    void depthAggregatesPriceLevels() {
        engine.addAccount("buyer1", 20_000);
        engine.addAccount("buyer2", 20_000);

        engine.submitLimitOrder("buyer1", "AAPL", Side.BUY, 99.50, 100);
        engine.submitLimitOrder("buyer2", "AAPL", Side.BUY, 99.50, 100);
        engine.submitLimitOrder("buyer1", "AAPL", Side.BUY, 99.00, 100);

        var bids = engine.getMarketDepth("AAPL", 5).getBids();
        assertEquals(2, bids.size());
        assertEquals(99.50, bids.get(0).getPrice(), 1e-9);
        assertEquals(200, bids.get(0).getQuantity());
        assertEquals(2, bids.get(0).getOrderCount());
        assertEquals(100, bids.get(1).getQuantity());
    }

    @Test
    @DisplayName("invalid price, quantity, symbol and trader are rejected")
    void validationRejectsBadInput() {
        engine.addAccount("buyer", 10_000);

        assertEquals(TradingException.Reason.INVALID_PRICE,
                assertThrows(TradingException.class,
                        () -> engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 0.0, 100))
                        .getReason());
        assertEquals(TradingException.Reason.INVALID_PRICE,
                assertThrows(TradingException.class,
                        () -> engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.005, 100))
                        .getReason());
        assertEquals(TradingException.Reason.INVALID_QUANTITY,
                assertThrows(TradingException.class,
                        () -> engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 0))
                        .getReason());
        assertEquals(TradingException.Reason.INVALID_QUANTITY,
                assertThrows(TradingException.class,
                        () -> engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 150))
                        .getReason());
        assertEquals(TradingException.Reason.UNKNOWN_SYMBOL,
                assertThrows(TradingException.class,
                        () -> engine.submitLimitOrder("buyer", "MSFT", Side.BUY, 100.00, 100))
                        .getReason());
        assertEquals(TradingException.Reason.UNKNOWN_TRADER,
                assertThrows(TradingException.class,
                        () -> engine.submitLimitOrder("nobody", "AAPL", Side.BUY, 100.00, 100))
                        .getReason());
    }

    @Test
    @DisplayName("buy orders must be whole 100-share lots; odd-lot selling is allowed")
    void buyLotIsEnforcedButOddLotSellIsAllowed() {
        engine.addAccount("buyer", 20_000);
        assertEquals(TradingException.Reason.INVALID_QUANTITY,
                assertThrows(TradingException.class,
                        () -> engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 150))
                        .getReason());

        engine.addAccount("seller", 20_000);
        engine.endowShares("seller", "AAPL", 150, 100.0);
        Order sell = engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 150);

        assertEquals(150, sell.getQuantity());
        assertEquals(150, engine.getOpenQuantity("AAPL", Side.SELL));
    }

    @Test
    @DisplayName("normal stock rejects prices outside the +/-10% band")
    void priceLimitRejectsOrdersOutsideBand() {
        engine.addAccount("buyer", 20_000);

        Order atLimitUp = engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 110.00, 100);
        assertEquals(OrderStatus.NEW, atLimitUp.getStatus());

        TradingException up = assertThrows(TradingException.class,
                () -> engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 110.01, 100));
        assertEquals(TradingException.Reason.PRICE_LIMIT_EXCEEDED, up.getReason());

        TradingException down = assertThrows(TradingException.class,
                () -> engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 89.99, 100));
        assertEquals(TradingException.Reason.PRICE_LIMIT_EXCEEDED, down.getReason());

        MatchingEngine sellEngine = new MatchingEngine(Map.of("AAPL", 100.0));
        sellEngine.addAccount("seller", 20_000);
        sellEngine.endowShares("seller", "AAPL", 100, 100.0);
        Order atLimitDown = sellEngine.submitLimitOrder(
                "seller", "AAPL", Side.SELL, 90.00, 100);
        assertEquals(OrderStatus.NEW, atLimitDown.getStatus());
        assertEquals(TradingException.Reason.PRICE_LIMIT_EXCEEDED,
                assertThrows(TradingException.class,
                        () -> sellEngine.submitLimitOrder(
                                "seller", "AAPL", Side.SELL, 89.99, 100))
                        .getReason());
    }

    @Test
    @DisplayName("an ST stock uses a +/-5% band")
    void stStockUsesFivePercentBand() {
        MatchingEngine stEngine = new MatchingEngine(
                Map.of("STOCK", 100.0), Set.of("STOCK"), FeeSchedule.ZERO);
        stEngine.addAccount("buyer", 20_000);

        PriceBand band = stEngine.getPriceBand("STOCK");
        assertTrue(band.isSt());
        assertEquals(105.00, band.getLimitUp(), 1e-9);
        assertEquals(95.00, band.getLimitDown(), 1e-9);

        Order atLimitUp = stEngine.submitLimitOrder("buyer", "STOCK", Side.BUY, 105.00, 100);
        assertEquals(OrderStatus.NEW, atLimitUp.getStatus());
        assertEquals(TradingException.Reason.PRICE_LIMIT_EXCEEDED,
                assertThrows(TradingException.class,
                        () -> stEngine.submitLimitOrder(
                                "buyer", "STOCK", Side.BUY, 105.01, 100))
                        .getReason());
    }

    @Test
    @DisplayName("the band of the next day is derived from the last traded price")
    void priceBandFollowsPreviousCloseAfterRollover() {
        engine.addAccount("buyer", 20_000);
        engine.addAccount("seller", 20_000);
        engine.endowShares("seller", "AAPL", 100, 100.0);

        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 105.00, 100);
        engine.submitLimitOrder("seller", "AAPL", Side.SELL, 105.00, 100);
        assertEquals(105.00, engine.getLastPrice("AAPL"), 1e-9);

        engine.rolloverDay();

        assertEquals(105.00, engine.getPreClosePrice("AAPL"), 1e-9);
        PriceBand band = engine.getPriceBand("AAPL");
        assertEquals(115.50, band.getLimitUp(), 1e-9);
        assertEquals(94.50, band.getLimitDown(), 1e-9);
    }

    @Test
    @DisplayName("day rollover cancels resting orders and releases frozen cash")
    void rolloverCancelsRestingOrdersAndReleasesCash() {
        engine.addAccount("buyer", 10_000);
        Order order = engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 99.00, 100);
        assertEquals(100.00, engine.getAccount("buyer").getAvailableCash(), 1e-6);

        int cancelled = engine.rolloverDay();

        assertEquals(1, cancelled);
        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(10_000.00, engine.getAccount("buyer").getAvailableCash(), 1e-6);
        assertEquals(0.00, engine.getAccount("buyer").getFrozenCash(), 1e-6);
        assertEquals(0, engine.getOpenQuantity("AAPL", Side.BUY));
        assertFalse(engine.isActive(order.getId()));
    }

    @Test
    @DisplayName("T+1 shares bought today cannot be sold before the rollover")
    void t1SharesCannotBeSoldUntilRollover() {
        engine.addAccount("buyer", 20_000);
        engine.addAccount("seller", 20_000);
        engine.endowShares("seller", "AAPL", 100, 100.0);

        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 100);

        Account buyer = engine.getAccount("buyer");
        assertEquals(100, buyer.getTodayBoughtShares("AAPL"));
        assertEquals(0, buyer.getAvailableShares("AAPL"));

        TradingException ex = assertThrows(TradingException.class,
                () -> engine.submitLimitOrder("buyer", "AAPL", Side.SELL, 100.00, 100));
        assertEquals(TradingException.Reason.INSUFFICIENT_SHARES, ex.getReason());

        engine.rolloverDay();

        assertEquals(0, buyer.getTodayBoughtShares("AAPL"));
        assertEquals(100, buyer.getAvailableShares("AAPL"));
        Order sell = engine.submitLimitOrder("buyer", "AAPL", Side.SELL, 100.00, 100);
        assertEquals(OrderStatus.NEW, sell.getStatus());
    }

    @Test
    @DisplayName("day rollover releases fee-inclusive buy reservations and frozen sell shares")
    void rolloverReleasesBothSides() {
        FeeSchedule fees = new FeeSchedule(0.0003, 0.0005, 0.00001);
        MatchingEngine feeEngine = new MatchingEngine(
                Map.of("AAPL", 100.0), Set.of(), fees);
        feeEngine.addAccount("buyer", 20_000);
        feeEngine.addAccount("seller", 20_000);
        feeEngine.endowShares("seller", "AAPL", 100, 100.0);

        feeEngine.submitLimitOrder("buyer", "AAPL", Side.BUY, 99.00, 100);
        feeEngine.submitLimitOrder("seller", "AAPL", Side.SELL, 101.00, 100);

        Account buyer = feeEngine.getAccount("buyer");
        assertEquals(20_000 - 9_900 * 1.00031, buyer.getAvailableCash(), 1e-6);
        assertEquals(9_900 * 1.00031, buyer.getFrozenCash(), 1e-6);

        feeEngine.rolloverDay();

        assertEquals(20_000.00, buyer.getAvailableCash(), 1e-6);
        assertEquals(0.00, buyer.getFrozenCash(), 1e-6);
        assertEquals(100, feeEngine.getAccount("seller").getAvailableShares("AAPL"));
        assertEquals(0, feeEngine.getAccount("seller").getFrozenShares("AAPL"));
    }

    @Test
    @DisplayName("price improvement refunds the difference between limit and trade price, including fees")
    void priceImprovementRefundsFeeInclusiveReserve() {
        FeeSchedule fees = new FeeSchedule(0.0003, 0.0005, 0.00001);
        MatchingEngine feeEngine = new MatchingEngine(
                Map.of("AAPL", 100.0), Set.of(), fees);
        feeEngine.addAccount("buyer", 20_000);
        feeEngine.addAccount("seller", 20_000);
        feeEngine.endowShares("seller", "AAPL", 100, 100.0);

        feeEngine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 100);
        feeEngine.submitLimitOrder("buyer", "AAPL", Side.BUY, 101.00, 100);

        Trade trade = feeEngine.getTrades().get(0);
        assertEquals(100.00, trade.getPrice(), 1e-9);

        Account buyer = feeEngine.getAccount("buyer");
        assertEquals(9_996.90, buyer.getAvailableCash(), 1e-6,
                "buyer should pay the trade price plus fees, not the limit price");
        assertEquals(0.00, buyer.getFrozenCash(), 1e-6);
        assertEquals(19_991.90, feeEngine.getAccount("seller").getAvailableCash(), 1e-6);
    }

    @Test
    @DisplayName("commission and transfer fee hit both sides, stamp tax only the seller")
    void feesAreChargedToBothSides() {
        FeeSchedule fees = new FeeSchedule(0.0003, 0.0005, 0.00001);
        MatchingEngine feeEngine = new MatchingEngine(
                Map.of("AAPL", 100.0), Set.of(), fees);
        feeEngine.addAccount("buyer", 20_000);
        feeEngine.addAccount("seller", 20_000);
        feeEngine.endowShares("seller", "AAPL", 100, 100.0);

        feeEngine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);

        Account buyer = feeEngine.getAccount("buyer");
        assertEquals(9_996.90, buyer.getAvailableCash(), 1e-6);
        assertEquals(10_003.10, buyer.getFrozenCash(), 1e-6);

        feeEngine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 100);

        Trade trade = feeEngine.getTrades().get(0);
        assertEquals(6.00, trade.getCommission(), 1e-9);
        assertEquals(5.00, trade.getStampTax(), 1e-9);
        assertEquals(0.20, trade.getTransferFee(), 1e-9);
        assertEquals(3.00, trade.getBuyerCommission(), 1e-9);
        assertEquals(3.00, trade.getSellerCommission(), 1e-9);
        assertEquals(0.10, trade.getBuyerTransferFee(), 1e-9);
        assertEquals(0.10, trade.getSellerTransferFee(), 1e-9);
        assertEquals(5.00, trade.getSellerStampTax(), 1e-9);
        assertEquals(3.10, trade.getBuyerFees(), 1e-9);
        assertEquals(8.10, trade.getSellerFees(), 1e-9);
        assertEquals(11.20, trade.getTotalFees(), 1e-9);

        assertEquals(9_996.90, buyer.getAvailableCash(), 1e-6);
        assertEquals(0.00, buyer.getFrozenCash(), 1e-6);
        assertEquals(100, buyer.getTodayBoughtShares("AAPL"));
        assertEquals(19_991.90, feeEngine.getAccount("seller").getAvailableCash(), 1e-6);
        assertEquals(11.20, feeEngine.getTotalFees(), 1e-9);
    }

    @Test
    @DisplayName("cancelling someone else's order is refused")
    void cancelRequiresOwnership() {
        engine.addAccount("owner", 10_000);
        engine.addAccount("intruder", 10_000);
        Order order = engine.submitLimitOrder("owner", "AAPL", Side.BUY, 100.00, 100);

        TradingException ex = assertThrows(TradingException.class,
                () -> engine.cancelOrder(order.getId(), "intruder"));
        assertEquals(TradingException.Reason.ORDER_NOT_OWNED, ex.getReason());

        TradingException missing = assertThrows(TradingException.class,
                () -> engine.cancelOrder(9_999, "owner"));
        assertEquals(TradingException.Reason.ORDER_NOT_FOUND, missing.getReason());
    }

    @Test
    @DisplayName("traders receive their orders and trades through listeners")
    void listenersReceiveEvents() {
        engine.addAccount("buyer", 10_000);
        engine.addAccount("seller", 10_000);
        engine.endowShares("seller", "AAPL", 100, 100.0);

        var accepted = new java.util.ArrayList<Order>();
        var trades = new java.util.ArrayList<Trade>();
        engine.addListener(new MatchingEngineListener() {
            @Override
            public void onOrderAccepted(Order order) {
                accepted.add(order);
            }

            @Override
            public void onTrade(Trade trade) {
                trades.add(trade);
            }
        });

        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 100);

        List<Order> acceptedOrders = accepted;
        assertEquals(2, acceptedOrders.size());
        assertEquals(1, trades.size());
        assertEquals(acceptedOrders.get(1).getId(), trades.get(0).getSellOrderId());
    }
}
