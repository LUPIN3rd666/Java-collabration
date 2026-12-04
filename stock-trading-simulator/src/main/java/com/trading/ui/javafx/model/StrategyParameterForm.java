package com.trading.ui.javafx.model;

import com.trading.config.AgentConfig;
import com.trading.config.RiskControlConfig;
import com.trading.config.StrategyParameters;
import com.trading.model.AgentType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Editable strategy parameters. The form is a pure value object: it validates
 * itself and produces the property overrides consumed by the next run.
 *
 * <p>Grid bounds are percentages of the first observed price, matching the
 * backend {@code strategy.grid.lower.percent} / {@code upper.percent}.</p>
 */
public final class StrategyParameterForm {

    private final double stepPercent;
    private final int quantity;
    private final int maxLevels;
    private final double lowerPercent;
    private final double upperPercent;
    private final int cooldownTicks;
    private final double initialCash;

    public StrategyParameterForm(double stepPercent, int quantity, int maxLevels,
                                 double lowerPercent, double upperPercent,
                                 int cooldownTicks, double initialCash) {
        this.stepPercent = stepPercent;
        this.quantity = quantity;
        this.maxLevels = maxLevels;
        this.lowerPercent = lowerPercent;
        this.upperPercent = upperPercent;
        this.cooldownTicks = cooldownTicks;
        this.initialCash = initialCash;
    }

    public static StrategyParameterForm from(AgentConfig config) {
        StrategyParameters parameters = config.getStrategyParameters();
        RiskControlConfig risk = config.getRiskConfig();
        return new StrategyParameterForm(
                parameters.getGridStepPercent(),
                parameters.getGridQuantity(),
                parameters.getGridMaxLevels(),
                parameters.getGridLowerPercent(),
                parameters.getGridUpperPercent(),
                risk.getCooldownTicks(),
                config.getInitialCash());
    }

    /**
     * @return human-readable validation errors, empty when valid
     */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (!(stepPercent > 0) || stepPercent >= 100 || !Double.isFinite(stepPercent)) {
            errors.add("网格步长必须在 (0, 100) 之间");
        }
        if (quantity < 100 || quantity % 100 != 0) {
            errors.add("每格数量必须是 100 的正整数倍");
        }
        if (maxLevels < 1 || maxLevels > 1000) {
            errors.add("最大层数必须在 [1, 1000] 之间");
        }
        if (!(lowerPercent >= -100) || lowerPercent >= 0 || !Double.isFinite(lowerPercent)) {
            errors.add("网格下限必须在 [-100, 0) 之间");
        }
        if (!(upperPercent > 0) || upperPercent > 100 || !Double.isFinite(upperPercent)) {
            errors.add("网格上限必须在 (0, 100] 之间");
        }
        if (lowerPercent >= upperPercent) {
            errors.add("网格下限必须小于上限");
        }
        if (cooldownTicks < 0) {
            errors.add("风控冷却阈值不能为负");
        }
        if (!(initialCash > 0) || !Double.isFinite(initialCash)) {
            errors.add("初始资金必须为正数");
        }
        return errors;
    }

    /**
     * @param type agent type of the selected desk; the backend only supports a
     *             group-level initial balance (all humans or all AI)
     * @return property overrides for the next run
     */
    public Map<String, String> toOverrides(AgentType type) {
        List<String> errors = validate();
        if (!errors.isEmpty()) {
            throw new IllegalStateException(String.join("；", errors));
        }
        Map<String, String> overrides = new LinkedHashMap<>();
        overrides.put("strategy.grid.step.percent", format(stepPercent));
        overrides.put("strategy.grid.quantity", String.valueOf(quantity));
        overrides.put("strategy.grid.max.levels", String.valueOf(maxLevels));
        overrides.put("strategy.grid.lower.percent", format(lowerPercent));
        overrides.put("strategy.grid.upper.percent", format(upperPercent));
        overrides.put("risk.cooldown.ticks", String.valueOf(cooldownTicks));
        overrides.put(type == AgentType.HUMAN
                        ? "agent.human.initial.balance" : "agent.ai.initial.balance",
                format(initialCash));
        return overrides;
    }

    /**
     * @return read-only explanation of the current range
     */
    public String rangeDescription() {
        return String.format(java.util.Locale.US,
                "相对首个价格：下限 %.2f%%，上限 %.2f%%；步长 %.2f%% × %d 层",
                lowerPercent, upperPercent, stepPercent, maxLevels);
    }

    private static String format(double value) {
        return String.format(java.util.Locale.US, "%.4f", value);
    }

    public double getStepPercent() {
        return stepPercent;
    }

    public int getQuantity() {
        return quantity;
    }

    public int getMaxLevels() {
        return maxLevels;
    }

    public double getLowerPercent() {
        return lowerPercent;
    }

    public double getUpperPercent() {
        return upperPercent;
    }

    public int getCooldownTicks() {
        return cooldownTicks;
    }

    public double getInitialCash() {
        return initialCash;
    }
}
