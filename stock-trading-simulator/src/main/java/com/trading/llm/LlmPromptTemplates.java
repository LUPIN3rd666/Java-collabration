package com.trading.llm;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Built-in system-prompt templates for the five default LLM desks.
 *
 * <p>Every template keeps the same hard A-share/JSON rules and only changes the
 * trading personality. Users may select a template and append their own custom
 * instructions through {@code llm.system.prompt}.</p>
 */
public final class LlmPromptTemplates {

    public static final String COMMON_RULES =
            "严格遵守A股T+1、限价、买入为100股整数倍、涨跌停、交易费用规则。\n"
                    + "数据含义：IMB=买五总量/卖五总量；SPR=买卖价差百分比；b=买一，a=卖一。\n"
                    + "交易规则：IMB>=3 且 SPR<=1.0% 时 BUY，价格=卖一价（系统可高1tick）；"
                    + "IMB<=0.33 且 SPR<=1.0% 时，有可卖持仓则 SELL，价格=买一价（系统可低1tick）；"
                    + "b=-时不能SELL，a=-时不能BUY；其余情况 WAIT。\n"
                    + "系统因盘口异动唤醒你时，若信号成立且买卖两边都有量，优先给出 BUY/SELL，"
                    + "不要只 WAIT。\n"
                    + "输出只能是一行JSON，action可选：WAIT、BUY、SELL、CANCEL；symbol必填，"
                    + "只能从MKT列表选择。\n"
                    + "格式：{\"action\":\"BUY\",\"symbol\":\"000158\",\"price\":24.40,"
                    + "\"quantity\":100}。禁止解释、markdown，只返回JSON对象。";

    private static final Map<String, String> TEMPLATES = buildTemplates();

    private LlmPromptTemplates() {
    }

    /**
     * @param name template name, case-insensitive
     * @return full system prompt (common rules + personality)
     */
    public static String systemPrompt(String name) {
        String key = normalize(name);
        String personality = TEMPLATES.get(key);
        if (personality == null) {
            throw new IllegalArgumentException("Unknown LLM prompt template '" + name
                    + "'. Available: " + TEMPLATES.keySet());
        }
        return COMMON_RULES + "\n\n" + personality;
    }

    /**
     * @return template names in display order
     */
    public static List<String> available() {
        return List.copyOf(TEMPLATES.keySet());
    }

    /**
     * @return immutable name to personality map
     */
    public static Map<String, String> templates() {
        return TEMPLATES;
    }

    private static String normalize(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    private static Map<String, String> buildTemplates() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("steady", "1. 你是一名稳健型 A 股交易员，优先控制回撤，追求长期稳定收益。");
        map.put("short-term",
                "2. 你是短线波段 A 股交易员，依托短期价格走势、量价信号做波段交易，不长期死拿。");
        map.put("aggressive",
                "3. 你是激进型趋势 A 股交易员，优先跟随强势行情，把握趋势行情博取较高收益。");
        map.put("risk-conservative",
                "4. 你是极度保守风控型 A 股交易员，第一目标是保全本金，只参与确定性极强的机会。");
        map.put("reversal",
                "5. 你是反转套利型 A 股交易员，专注超跌、量价背离后的反弹机会，不追高。");
        return Collections.unmodifiableMap(map);
    }
}
