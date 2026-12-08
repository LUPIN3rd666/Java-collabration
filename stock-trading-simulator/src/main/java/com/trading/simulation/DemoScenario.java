package com.trading.simulation;

import com.trading.config.AppConfig;
import com.trading.engine.MatchingEngine;
import com.trading.engine.TradingException;
import com.trading.model.Account;
import com.trading.model.AgentType;
import com.trading.model.DepthLevel;
import com.trading.model.FeeSchedule;
import com.trading.model.MarketDepth;
import com.trading.model.Order;
import com.trading.model.PriceBand;
import com.trading.model.Side;
import com.trading.model.Trade;
import com.trading.model.TradingRules;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Scripted walkthrough of the matching engine on a fresh market.
 *
 * <p>The demo is deterministic and does not touch the interactive session's
 * order books, so it can be run at any time. It shows the A-share rules that
 * are easiest to get wrong:</p>
 * <ol>
 *   <li>two orders at the same price are executed in arrival order
 *       (time priority);</li>
 *   <li>a trade prints at the resting order's price, so an aggressive order
 *       receives price improvement;</li>
 *   <li>a buy order is a whole 100-share lot, and a partly filled order leaves
 *       its remainder resting;</li>
 *   <li>shares bought today are T+1 locked and cannot be sold until the next
 *       day;</li>
 *   <li>commission and transfer fee are charged to both sides, stamp tax to the
 *       seller only.</li>
 * </ol>
 */
public final class DemoScenario {

    private static final int LEVELS = 5;
    private static final int LOT = TradingRules.BUY_LOT_SIZE;

    private DemoScenario() {
    }

    /**
     * Runs the demo and prints a narrative.
     */
    public static void run(AppConfig config, PrintStream out) {
        SimulationMarket market = MarketBootstrap.create(config);
        MatchingEngine engine = market.getEngine();

        List<String> humans = agentsOfType(market, AgentType.HUMAN);
        List<String> ais = agentsOfType(market, AgentType.AI);
        if (humans.size() < 2 || ais.size() < 2) {
            out.println("The demo needs at least 2 human and 2 AI agents; "
                    + "check agent.human.count / agent.ai.count in config.properties.");
            return;
        }

        String human1 = humans.get(0);
        String human2 = humans.get(1);
        String ai1 = ais.get(0);
        String ai2 = ais.get(1);

        String symbol = market.getSymbols().get(0);
        double last = engine.getLastPrice(symbol);
        PriceBand band = engine.getPriceBand(symbol);
        double askPrice = roundToCent(last - 0.50);
        double bidPrice = roundToCent(last + 0.50);
        double aggressivePrice = roundToCent(last + 1.00);

        out.println();
        out.println("================ GUIDED DEMO ================");
        out.println("A fresh market is used; the interactive session is not modified.");
        out.println("Symbol " + symbol + " opens at " + money(last) + '.');
        out.printf(Locale.US, "Price band: %s - %s (preClose %s, %s, limit %.0f%%).%n",
                money(band.getLimitDown()), money(band.getLimitUp()),
                money(band.getPreClose()), band.isSt() ? "ST" : "normal",
                band.getLimitPercent());
        printFeeRates(engine.getFeeSchedule(), out);
        out.println();

        out.println("Step 1 - two sell orders of one lot rest at the same price ("
                + money(askPrice) + "):");
        submit(engine, out, human1, symbol, Side.SELL, askPrice, LOT);
        submit(engine, out, ai1, symbol, Side.SELL, askPrice, LOT);
        out.println("   " + human1 + " arrived first, so it has time priority at "
                + money(askPrice) + '.');
        out.println();

        out.println("Step 2 - a buyer takes one lot at " + money(askPrice) + ":");
        submit(engine, out, human2, symbol, Side.BUY, askPrice, LOT);
        out.println("   The trade went to " + human1 + ", proving price-time priority.");
        out.println("   " + human2 + " now holds " + LOT
                + " T+1 shares that cannot be sold today.");
        out.println();

        out.println("Step 3 - a second buyer takes the other lot:");
        submit(engine, out, ai2, symbol, Side.BUY, askPrice, LOT);
        out.println("   The ask side is now empty.");
        out.println();

        out.println("Step 4 - " + human2 + " offers one lot at " + money(bidPrice)
                + "; " + ai1 + " bids " + money(aggressivePrice) + " for two lots:");
        submit(engine, out, human2, symbol, Side.SELL, bidPrice, LOT);
        submit(engine, out, ai1, symbol, Side.BUY, aggressivePrice, LOT * 2);
        out.println("   The trade printed at the resting price " + money(bidPrice)
                + ", not at the aggressive " + money(aggressivePrice) + '.');
        out.println("   One lot of the buy order remains resting at " + money(aggressivePrice)
                + " (partial fill).");
        out.println();

        printBook(engine, symbol, out);
        out.println();
        printAccounts(engine, out);
        out.println("Demo finished. T+1 shares are locked until the next day rollover;");
        out.println("resting orders keep their cash/shares frozen until filled or cancelled.");
    }

    private static void printFeeRates(FeeSchedule fees, PrintStream out) {
        out.printf(Locale.US,
                "Fees: commission %.4f%% both sides, stamp tax %.4f%% seller, "
                        + "transfer %.4f%% both sides.%n",
                fees.getCommissionRate() * 100.0,
                fees.getStampTaxRate() * 100.0,
                fees.getTransferFeeRate() * 100.0);
    }

    private static void submit(MatchingEngine engine, PrintStream out, String trader,
                               String symbol, Side side, double price, int quantity) {
        int tradesBefore = engine.getTradeCount();
        try {
            Order order = engine.submitLimitOrder(trader, symbol, side, price, quantity);
            out.printf(Locale.US, "   %-8s %s %d @ %s -> order #%d %s%n",
                    trader, side, quantity, money(price), order.getId(), order.getStatus());
            for (Trade trade : engine.getTradesSince(tradesBefore)) {
                out.printf(Locale.US,
                        "      TRADE %d shares @ %s (buyer %s, seller %s, fees %.2f)%n",
                        trade.getQuantity(), money(trade.getPrice()),
                        trade.getBuyerId(), trade.getSellerId(), trade.getTotalFees());
            }
        } catch (TradingException ex) {
            out.printf(Locale.US, "   %-8s %s %d @ %s -> rejected: %s%n",
                    trader, side, quantity, money(price), ex.getMessage());
        }
    }

    private static List<String> agentsOfType(SimulationMarket market, AgentType type) {
        List<String> result = new ArrayList<>();
        for (Map.Entry<String, AgentType> entry : market.getAgentTypes().entrySet()) {
            if (entry.getValue() == type) {
                result.add(entry.getKey());
            }
        }
        return result;
    }

    private static void printBook(MatchingEngine engine, String symbol, PrintStream out) {
        MarketDepth depth = engine.getMarketDepth(symbol, LEVELS);
        out.println("Order book for " + symbol + " (last " + money(depth.getLastPrice()) + ")");

        List<DepthLevel> asks = depth.getAsks();
        if (asks.isEmpty()) {
            out.println("   ASKS: (empty)");
        } else {
            out.println("   ASKS (best last):");
            for (int i = asks.size() - 1; i >= 0; i--) {
                printLevel(out, asks.get(i));
            }
        }

        out.println("   ---------------- spread " + spreadText(depth) + " ----------------");

        List<DepthLevel> bids = depth.getBids();
        if (bids.isEmpty()) {
            out.println("   BIDS: (empty)");
        } else {
            out.println("   BIDS (best first):");
            for (DepthLevel level : bids) {
                printLevel(out, level);
            }
        }
    }

    private static void printLevel(PrintStream out, DepthLevel level) {
        out.printf(Locale.US, "      %8s  x %5d shares  (%d %s)%n",
                money(level.getPrice()), level.getQuantity(), level.getOrderCount(),
                level.getOrderCount() == 1 ? "order" : "orders");
    }

    private static void printAccounts(MatchingEngine engine, PrintStream out) {
        Map<String, Double> prices = engine.getLastPrices();
        out.printf(Locale.US, "   %-10s %12s %12s %12s %10s%n",
                "AGENT", "CASH", "FROZEN", "EQUITY", "RETURN");
        for (Account account : engine.getAccounts()) {
            out.printf(Locale.US, "   %-10s %12s %12s %12s %9.2f%%%n",
                    account.getTraderId(),
                    money(account.getAvailableCash()),
                    money(account.getFrozenCash()),
                    money(account.getEquity(prices)),
                    account.getReturnRate(prices));
            out.println("      holdings: " + formatHoldings(account));
        }
        out.println("   FROZEN is cash reserved by open buy orders; frozen shares appear as"
                + " SYMBOL(frozen)=n; shares bought today appear as SYMBOL(T+1)=n.");
    }

    private static String formatHoldings(Account account) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, Integer> entry : account.getAvailableHoldings().entrySet()) {
            builder.append(entry.getKey()).append('=').append(entry.getValue()).append(' ');
        }
        Map<String, Integer> frozen = account.getFrozenHoldings();
        for (Map.Entry<String, Integer> entry : frozen.entrySet()) {
            if (entry.getValue() > 0) {
                builder.append(entry.getKey()).append("(frozen)=")
                        .append(entry.getValue()).append(' ');
            }
        }
        Map<String, Integer> t1 = account.getTodayBoughtHoldings();
        for (Map.Entry<String, Integer> entry : t1.entrySet()) {
            if (entry.getValue() > 0) {
                builder.append(entry.getKey()).append("(T+1)=")
                        .append(entry.getValue()).append(' ');
            }
        }
        return builder.isEmpty() ? "(none)" : builder.toString().trim();
    }

    private static String spreadText(MarketDepth depth) {
        return depth.hasBestBid() && depth.hasBestAsk()
                ? money(depth.getSpread())
                : "n/a";
    }

    private static String money(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    private static double roundToCent(double value) {
        return TradingRules.roundToCent(value);
    }
}
