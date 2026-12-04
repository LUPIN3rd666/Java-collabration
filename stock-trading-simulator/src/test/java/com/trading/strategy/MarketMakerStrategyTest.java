package com.trading.strategy;

import com.trading.model.Account;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Passive market-maker quoting, passive-price guard, requote hook and cancel
 * compatibility.
 */
class MarketMakerStrategyTest {

    private static final String SYMBOL = StrategyTestSupport.SYMBOL;

    @Test
    @DisplayName("the first decision quotes a passive bid and ask around the reference")
    void quotesBothSides() {
        MarketMakerStrategy maker = new MarketMakerStrategy(100, 0.4, 3);
        Account account = StrategyTestSupport.account(100_000.0);
        account.addShares(SYMBOL, 100, 100.0);

        assertTrue(maker.shouldCancelOwnOrders(1));
        List<OrderIntent> intents = maker.decideAll(StrategyTestSupport.context(
                100.0, List.of(100.0), account, 1));

        assertEquals(2, intents.size());
        OrderIntent buy = intents.get(0);
        OrderIntent sell = intents.get(1);
        assertEquals(Action.BUY, buy.getAction());
        assertEquals(99.80, buy.getPrice(), 1e-9);
        assertEquals(100, buy.getQuantity());
        assertEquals(Action.SELL, sell.getAction());
        assertEquals(100.20, sell.getPrice(), 1e-9);
        assertEquals(100, sell.getQuantity());
        assertTrue(buy.getRationale().contains("market-maker"));
    }

    @Test
    @DisplayName("no new pair is placed while a quote is resting")
    void doesNotQuoteWhileOrdersRest() {
        MarketMakerStrategy maker = new MarketMakerStrategy(100, 0.4, 3);
        Account account = StrategyTestSupport.account(100_000.0);
        account.addShares(SYMBOL, 100, 100.0);

        List<OrderIntent> intents = maker.decideAll(StrategyTestSupport.context(
                100.0, List.of(100.0), account, 2, Set.of(SYMBOL)));

        assertEquals(1, intents.size());
        assertFalse(intents.get(0).isOrder());
        assertTrue(intents.get(0).getRationale().contains("quotes already resting"));
    }

    @Test
    @DisplayName("the requote hook fires at the configured tick interval")
    void requoteHookUsesTheInterval() {
        MarketMakerStrategy maker = new MarketMakerStrategy(100, 0.4, 3);

        assertTrue(maker.shouldCancelOwnOrders(1));
        assertFalse(maker.shouldCancelOwnOrders(2));
        assertFalse(maker.shouldCancelOwnOrders(3));
        assertTrue(maker.shouldCancelOwnOrders(4));
    }

    @Test
    @DisplayName("when the global cancel switch leaves no active orders, the maker quotes again")
    void quotesAfterGlobalCancelEvenWithoutRequoteTick() {
        MarketMakerStrategy maker = new MarketMakerStrategy(100, 0.4, 100);
        Account account = StrategyTestSupport.account(100_000.0);
        account.addShares(SYMBOL, 100, 100.0);

        // The runner may cancel every decision because of strategy.cancel.before.decide;
        // here the context simply has no active orders even though the interval is far away.
        List<OrderIntent> intents = maker.decideAll(StrategyTestSupport.context(
                100.0, List.of(100.0), account, 2, Set.of()));

        assertEquals(2, intents.size());
    }

    @Test
    @DisplayName("the bid is pulled below a low best ask, so it stays passive")
    void bidStaysBelowBestAsk() {
        MarketMakerStrategy maker = new MarketMakerStrategy(100, 0.4, 3);
        Account account = StrategyTestSupport.account(100_000.0);

        List<OrderIntent> intents = maker.decideAll(StrategyTestSupport.context(
                100.0, List.of(100.0), account, 1, Set.of(), 99.60, 99.70));

        OrderIntent buy = intents.get(0);
        assertEquals(Action.BUY, buy.getAction());
        assertEquals(99.69, buy.getPrice(), 1e-9);
        assertTrue(buy.getPrice() < 99.70);
    }

    @Test
    @DisplayName("without inventory the maker only bids; without cash it only asks")
    void oneSidedQuotesWhenResourcesAreMissing() {
        MarketMakerStrategy maker = new MarketMakerStrategy(100, 0.4, 3);

        List<OrderIntent> noInventory = maker.decideAll(StrategyTestSupport.context(
                100.0, List.of(100.0), StrategyTestSupport.account(100_000.0), 1));
        assertEquals(1, noInventory.size());
        assertEquals(Action.BUY, noInventory.get(0).getAction());

        Account noCash = StrategyTestSupport.account(0.0);
        noCash.addShares(SYMBOL, 100, 100.0);
        List<OrderIntent> noCashIntents = maker.decideAll(StrategyTestSupport.context(
                100.0, List.of(100.0), noCash, 2, Set.of()));
        assertEquals(1, noCashIntents.size());
        assertEquals(Action.SELL, noCashIntents.get(0).getAction());
    }
}
