package com.trading.llm;

import com.trading.model.Account;
import com.trading.model.DepthLevel;
import com.trading.model.MarketDepth;
import com.trading.model.PriceBand;
import com.trading.strategy.ActiveOrderView;
import com.trading.strategy.StrategyContext;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Builds the minimal plain-text prompt for an LLM trader.
 *
 * <p>Token budget is the primary design constraint. The prompt contains only:</p>
 * <ul>
 *   <li>one account line (cash, equity, return);</li>
 *   <li>positions and the agent's own resting orders, one line each;</li>
 *   <li>at most {@code llm.prompt.max.symbols} symbols: held and quoted symbols
 *       first, then the largest 1-minute movers;</li>
 *   <li>one market line and one indicator line per selected symbol;</li>
 *   <li>the JSON output protocol.</li>
 * </ul>
 *
 * <p>Multi-level depth, the full universe and long bar histories are omitted on
 * purpose: they were the dominant prompt cost and added little decision value.</p>
 */
public final class LlmPromptBuilder {

    private LlmPromptBuilder() {
    }

    /**
     * @param context  immutable market/account snapshot for this agent
     * @param settings resolved per-agent LLM settings
     * @param bars     tick-fed bar aggregator owned by the strategy
     * @return system and user prompts
     */
    public static LlmPrompt build(StrategyContext context, LlmSettings settings,
                                  LlmBarAggregator bars) {
        Account account = context.getAccount();
        Map<String, Double> prices = context.getLastPrices();
        double equity = account.getEquity(prices);
        double initial = account.getInitialCash();
        double returnPercent = initial > 0 ? (equity - initial) / initial * 100.0 : 0.0;

        StringBuilder user = new StringBuilder(1_024);
        user.append(String.format(Locale.US, "T=%d CASH=%.2f EQ=%.2f RET=%+.2f%%%n",
                context.getTick(), account.getTotalCash(), equity, returnPercent));

        appendPositions(user, context);
        appendOrders(user, context);

        List<String> symbols = selectSymbols(context, settings.getMaxSymbols());
        appendMarket(user, context, symbols);
        appendIndicators(user, context, bars, symbols, settings.getMaxBars());

        user.append("RULE IMB>=3且SPR<=1.0 -> BUY价格=a(+1tick); "
                + "IMB<=0.33且SPR<=1.0 -> SELL价格=b(-1tick); 否则WAIT; "
                + "b=-不能SELL, a=-不能BUY; lot=100 T+1%n");
        user.append("OUT {\"action\":\"WAIT\"} | "
                + "{\"action\":\"BUY\",\"symbol\":\"000158\",\"price\":24.40,\"quantity\":100} | "
                + "{\"action\":\"SELL\",\"symbol\":\"000158\",\"price\":24.40,\"quantity\":100} | "
                + "{\"action\":\"CANCEL\",\"orderId\":12}%n");
        user.append("只输出一行 JSON，不要解释。symbol 必填且只能取自 MKT。%n");

        String system = settings.getSystemPrompt()
                + " 当前交易员: " + settings.getAgentId() + "。只输出一行 JSON。";
        return new LlmPrompt(system, user.toString());
    }

    private static void appendPositions(StringBuilder user, StrategyContext context) {
        Map<String, Double> prices = context.getLastPrices();
        Account account = context.getAccount();
        StringBuilder line = new StringBuilder("POS ");
        int count = 0;
        for (String symbol : prices.keySet()) {
            int quantity = account.getTotalShares(symbol);
            if (quantity <= 0) {
                continue;
            }
            double last = prices.getOrDefault(symbol, 0.0);
            double cost = account.getAverageCost(symbol);
            double pnl = cost > 0 ? (last - cost) / cost * 100.0 : 0.0;
            line.append(String.format(Locale.US, "%s %d(avail %d)@%.2f(%+.1f%%) ",
                    symbol, quantity, account.getAvailableShares(symbol), cost, pnl));
            count++;
        }
        if (count == 0) {
            line.append("none");
        }
        user.append(line.toString().trim()).append('\n');
    }

    private static void appendOrders(StringBuilder user, StrategyContext context) {
        StringBuilder line = new StringBuilder("ORD ");
        List<ActiveOrderView> orders = context.getActiveOrders();
        if (orders.isEmpty()) {
            line.append("none");
        } else {
            for (ActiveOrderView order : orders) {
                line.append(String.format(Locale.US, "#%d %s %s %.2f x%d ",
                        order.getOrderId(), order.getSide(), order.getSymbol(),
                        order.getPrice(), order.getRemainingQuantity()));
            }
        }
        user.append(line.toString().trim()).append('\n');
    }

    /**
     * Held and quoted symbols first, then the largest absolute 1-minute moves.
     * The result is capped at {@code maxSymbols} to keep the prompt flat.
     */
    private static List<String> selectSymbols(StrategyContext context, int maxSymbols) {
        Set<String> selected = new LinkedHashSet<>();
        for (String symbol : context.getLastPrices().keySet()) {
            if (context.getAccount().getTotalShares(symbol) > 0) {
                selected.add(symbol);
            }
        }
        selected.addAll(context.getActiveOrderSymbols());

        List<String> movers = new ArrayList<>(context.getLastPrices().keySet());
        movers.sort((left, right) -> Double.compare(
                Math.abs(changePercent(context, right)), Math.abs(changePercent(context, left))));
        for (String symbol : movers) {
            if (selected.size() >= maxSymbols) {
                break;
            }
            selected.add(symbol);
        }
        List<String> result = new ArrayList<>(selected);
        if (result.size() > maxSymbols) {
            result = new ArrayList<>(result.subList(0, maxSymbols));
        }
        return result;
    }

    private static void appendMarket(StringBuilder user, StrategyContext context,
                                     List<String> symbols) {
        user.append("MKT ");
        if (symbols.isEmpty()) {
            user.append("none");
        }
        for (String symbol : symbols) {
            double last = context.getLastPrices().getOrDefault(symbol, 0.0);
            double change = changePercent(context, symbol);
            MarketDepth depth = context.getDepths().get(symbol);
            long bidQty = depth == null ? 0L : topQuantity(depth.getBids());
            long askQty = depth == null ? 0L : topQuantity(depth.getAsks());
            String imbalance = askQty == 0
                    ? (bidQty == 0 ? "0.00" : "INF")
                    : String.format(Locale.US, "%.2f", (double) bidQty / askQty);
            String spread = depth != null && depth.hasBestBid() && depth.hasBestAsk()
                    ? String.format(Locale.US, "%.2f%%", spreadPercent(depth))
                    : "-";
            String bid = depth != null && depth.hasBestBid()
                    ? String.format(Locale.US, "%.2fx%d", depth.getBestBid(),
                    quantity(depth.getBids().get(0)))
                    : "-";
            String ask = depth != null && depth.hasBestAsk()
                    ? String.format(Locale.US, "%.2fx%d", depth.getBestAsk(),
                    quantity(depth.getAsks().get(0)))
                    : "-";
            PriceBand band = context.getPriceBands().get(symbol);
            String limits = band == null ? "-" : String.format(Locale.US, "[%.2f,%.2f]",
                    band.getLimitDown(), band.getLimitUp());
            long volume = context.getTickVolumes().getOrDefault(symbol, 0L);
            user.append(String.format(Locale.US,
                    "%s %.2f %+.2f%% IMB=%s SPR=%s BQ=%d AQ=%d b%s a%s lim%s v%d | ",
                    symbol, last, change, imbalance, spread, bidQty, askQty,
                    bid, ask, limits, volume));
        }
        user.append('\n');
    }

    /**
     * @return total quantity of the best five levels on one side
     */
    private static long topQuantity(List<DepthLevel> levels) {
        if (levels == null) {
            return 0L;
        }
        long total = 0L;
        int limit = Math.min(5, levels.size());
        for (int i = 0; i < limit; i++) {
            DepthLevel level = levels.get(i);
            if (level != null) {
                total += Math.max(0, level.getQuantity());
            }
        }
        return total;
    }

    private static double spreadPercent(MarketDepth depth) {
        double mid = (depth.getBestBid() + depth.getBestAsk()) / 2.0;
        return mid > 0 ? (depth.getBestAsk() - depth.getBestBid()) / mid * 100.0 : 0.0;
    }

    private static void appendIndicators(StringBuilder user, StrategyContext context,
                                         LlmBarAggregator bars, List<String> symbols,
                                         int maxBars) {
        int barCount = Math.max(1, Math.min(maxBars, 2));
        StringBuilder line = new StringBuilder("IND ");
        for (String symbol : symbols) {
            double ma5 = bars.movingAverage(symbol, 5);
            double ma20 = bars.movingAverage(symbol, 20);
            line.append(symbol)
                    .append(" ma5=").append(number(ma5))
                    .append(" ma20=").append(number(ma20))
                    .append(" 5m=");
            List<LlmBar> history = bars.bars(symbol, LlmBarAggregator.PERIOD_5M, barCount);
            if (history.isEmpty()) {
                line.append("- ");
                continue;
            }
            for (LlmBar bar : history) {
                line.append(String.format(Locale.US, "%.2f/%.2f/%.2f/%.2f/%d ",
                        bar.getOpen(), bar.getHigh(), bar.getLow(), bar.getClose(),
                        bar.getVolume()));
            }
            line.append("| ");
        }
        user.append(line.toString().trim()).append('\n');
    }

    private static double changePercent(StrategyContext context, String symbol) {
        List<Double> history = context.getPriceHistory().get(symbol);
        if (history == null || history.size() < 2) {
            return 0.0;
        }
        double previous = history.get(history.size() - 2);
        double last = history.get(history.size() - 1);
        return previous > 0 ? (last - previous) / previous * 100.0 : 0.0;
    }

    private static int quantity(DepthLevel level) {
        return level == null ? 0 : level.getQuantity();
    }

    private static String number(double value) {
        return Double.isFinite(value) ? String.format(Locale.US, "%.2f", value) : "-";
    }

    /**
     * @return prompt length in characters, useful for token-budget assertions
     */
    public static int promptLength(LlmPrompt prompt) {
        return prompt.length();
    }
}
