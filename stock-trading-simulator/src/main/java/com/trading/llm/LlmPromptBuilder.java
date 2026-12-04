package com.trading.llm;

import com.google.gson.Gson;
import com.trading.strategy.StrategyContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the compact, prompt-ready view for an LLM trader.
 *
 * <p>Only business-relevant fields are included: account, positions with cost
 * and unrealized PnL, the agent's own active orders, its latest executions,
 * price bands, A-share rules and one quote per symbol. Multi-level order-book
 * depth is deliberately dropped; recent prices, MA5/10/20 and 5m/15m OHLC bars
 * carry the technical picture with far fewer tokens.</p>
 */
public final class LlmPromptBuilder {

    private static final Gson GSON = new Gson();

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
        Map<String, Object> snapshot = context.toLlmSnapshot();
        Map<String, Object> market = asMap(snapshot.get("market"));

        Map<String, Object> indicators = new LinkedHashMap<>();
        for (String symbol : market.keySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("ma5", valueOrNull(bars.movingAverage(symbol, 5)));
            row.put("ma10", valueOrNull(bars.movingAverage(symbol, 10)));
            row.put("ma20", valueOrNull(bars.movingAverage(symbol, 20)));
            row.put("bars5m", barsOf(bars.bars(symbol, LlmBarAggregator.PERIOD_5M,
                    Math.min(settings.getMaxBars(), 10))));
            row.put("bars15m", barsOf(bars.bars(symbol, LlmBarAggregator.PERIOD_15M,
                    Math.min(settings.getMaxBars(), 8))));
            indicators.put(symbol, row);
        }

        String snapshotJson = GSON.toJson(snapshot);
        String indicatorJson = GSON.toJson(indicators);

        String user = "当前模拟 tick: " + context.getTick()
                + "\n\n【市场交易规则】\n"
                + "- 限价单；买入数量必须是 100 股的整数倍；卖出可为零股。\n"
                + "- A 股 T+1：当日买入的股份当日不能卖出；可用数量见 holdings.available。\n"
                + "- 涨跌停：报价必须位于 limitDown 与 limitUp 之间。\n"
                + "- 费用：佣金、过户费买卖双边收取，印花税仅卖方收取。\n"
                + "- 只能撤销 activeOrders 中属于你自己的 orderId。\n"
                + "- BUY/SELL 的 symbol 必填，且必须是下方 market 的 key；没有默认标的。\n"
                + "\n【账户 / 持仓 / 活跃挂单 / 最近成交 / 行情】\n"
                + snapshotJson
                + "\n\n【技术指标：MA5/10/20（tick 收盘）与 5m/15m K线（含成交量 v）】\n"
                + indicatorJson
                + "\n\n【决策】\n"
                + "你可以选择：BUY 限价买入、SELL 限价卖出、CANCEL 撤销自己的挂单、WAIT 观望。\n"
                + "不要求每轮交易；没有把握时选择 WAIT。\n"
                + "只输出一个 JSON 对象，不要输出 markdown 代码块、解释、前后缀文字。\n"
                + "协议（symbol 必填，且只能取 market 中的标的）：\n"
                + "WAIT   {\"action\":\"WAIT\"}\n"
                + "BUY    {\"action\":\"BUY\",\"symbol\":\"AAPL\",\"price\":175.50,\"quantity\":100,\"reason\":\"...\"}\n"
                + "SELL   {\"action\":\"SELL\",\"symbol\":\"AAPL\",\"price\":175.50,\"quantity\":100,\"reason\":\"...\"}\n"
                + "CANCEL {\"action\":\"CANCEL\",\"orderId\":\"12\",\"reason\":\"...\"}\n";

        String system = settings.getSystemPrompt()
                + "\n你只能输出 JSON，不要输出任何其他内容。当前交易员: " + settings.getAgentId() + "。";
        return new LlmPrompt(system, user);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

    private static Object valueOrNull(double value) {
        return Double.isFinite(value) ? round(value) : null;
    }

    private static List<Map<String, Object>> barsOf(List<LlmBar> bars) {
        List<Map<String, Object>> result = new ArrayList<>(bars.size());
        for (LlmBar bar : bars) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("t", bar.getStartTick());
            row.put("o", round(bar.getOpen()));
            row.put("h", round(bar.getHigh()));
            row.put("l", round(bar.getLow()));
            row.put("c", round(bar.getClose()));
            row.put("v", bar.getVolume());
            result.add(row);
        }
        return result;
    }

    private static double round(double value) {
        return Math.rint(value * 100.0) / 100.0;
    }

    /**
     * @return prompt length in characters, useful for token-budget assertions
     */
    public static int promptLength(LlmPrompt prompt) {
        return prompt.length();
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "LlmPromptBuilder[maxBars]");
    }
}
