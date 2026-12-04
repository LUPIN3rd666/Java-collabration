package com.trading.ui.javafx.model;

import com.trading.config.AppConfig;
import com.trading.model.AgentType;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable settings for the next run. Overrides are applied to a copy of the
 * bundled properties file by the UI config service; the backend config loader
 * remains the only parser.
 */
public final class RunSettings {

    /** Hard upper bound for a GUI run. */
    public static final int MAX_STEPS = 10_000;

    /** Hard upper bound for one simulated trading day, in ticks. */
    public static final int MAX_TICKS_PER_DAY = 10_000;

    private final int steps;
    private final long delayMillis;
    private final int ticksPerDay;
    private final Map<String, String> overrides;

    public RunSettings(int steps, long delayMillis, Map<String, String> overrides) {
        this(steps, delayMillis, 300, overrides);
    }

    public RunSettings(int steps, long delayMillis, int ticksPerDay,
                       Map<String, String> overrides) {
        if (steps < 1) {
            throw new IllegalArgumentException("steps must be >= 1: " + steps);
        }
        if (steps > MAX_STEPS) {
            throw new IllegalArgumentException("steps must be <= " + MAX_STEPS + ": " + steps);
        }
        if (delayMillis < 0) {
            throw new IllegalArgumentException("delayMillis must be >= 0: " + delayMillis);
        }
        if (ticksPerDay < 1 || ticksPerDay > MAX_TICKS_PER_DAY) {
            throw new IllegalArgumentException("ticksPerDay must be in [1, "
                    + MAX_TICKS_PER_DAY + "]: " + ticksPerDay);
        }
        this.steps = steps;
        this.delayMillis = delayMillis;
        this.ticksPerDay = ticksPerDay;
        this.overrides = Collections.unmodifiableMap(
                new LinkedHashMap<>(overrides == null ? Map.of() : overrides));
    }

    public static RunSettings defaults(AppConfig config) {
        int steps = Math.min(MAX_STEPS, Math.max(1, config.getSimulationSteps()));
        return new RunSettings(steps, config.getTickDelayMillis(),
                Math.max(1, config.getTicksPerDay()), Map.of());
    }

    public RunSettings withSteps(int newSteps) {
        return new RunSettings(newSteps, delayMillis, ticksPerDay, overrides);
    }

    public RunSettings withDelayMillis(long newDelay) {
        return new RunSettings(steps, newDelay, ticksPerDay, overrides);
    }

    public RunSettings withTicksPerDay(int newTicksPerDay) {
        return new RunSettings(steps, delayMillis, newTicksPerDay, overrides);
    }

    public RunSettings withOverrides(Map<String, String> newOverrides) {
        return new RunSettings(steps, delayMillis, ticksPerDay, newOverrides);
    }

    public int getSteps() {
        return steps;
    }

    public long getDelayMillis() {
        return delayMillis;
    }

    public int getTicksPerDay() {
        return ticksPerDay;
    }

    public Map<String, String> getOverrides() {
        return overrides;
    }

    public String describe() {
        return "steps=" + steps + ", delay=" + delayMillis + "ms, ticksPerDay="
                + ticksPerDay + ", overrides="
                + (overrides.isEmpty() ? "none" : overrides);
    }

    /**
     * Utility used by the control panel; keeps the UI from storing NaN or
     * negative values in a settings object.
     */
    public static void requirePositive(double value, String label) {
        if (!(value > 0) || !Double.isFinite(value)) {
            throw new IllegalArgumentException(label + " must be positive: " + value);
        }
    }

    /**
     * @return the backend group key for the initial balance of this agent type
     */
    public static String initialBalanceKey(AgentType type) {
        return type == AgentType.HUMAN
                ? "agent.human.initial.balance" : "agent.ai.initial.balance";
    }
}
