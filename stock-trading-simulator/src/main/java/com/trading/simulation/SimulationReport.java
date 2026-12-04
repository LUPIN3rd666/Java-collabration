package com.trading.simulation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Summary of a finished simulation run.
 */
public final class SimulationReport {

    private final int stepsCompleted;
    private final int stepsRequested;
    private final int tradeCount;
    private final long volume;
    private final long elapsedMillis;
    private final Map<String, Double> finalPrices;

    public SimulationReport(int stepsCompleted, int stepsRequested, int tradeCount,
                            long volume, long elapsedMillis, Map<String, Double> finalPrices) {
        this.stepsCompleted = stepsCompleted;
        this.stepsRequested = stepsRequested;
        this.tradeCount = tradeCount;
        this.volume = volume;
        this.elapsedMillis = elapsedMillis;
        this.finalPrices = Collections.unmodifiableMap(new LinkedHashMap<>(finalPrices));
    }

    public int getStepsCompleted() {
        return stepsCompleted;
    }

    public int getStepsRequested() {
        return stepsRequested;
    }

    public int getTradeCount() {
        return tradeCount;
    }

    public long getVolume() {
        return volume;
    }

    public long getElapsedMillis() {
        return elapsedMillis;
    }

    public Map<String, Double> getFinalPrices() {
        return finalPrices;
    }

    public boolean isComplete() {
        return stepsCompleted == stepsRequested;
    }

    @Override
    public String toString() {
        return "SimulationReport[steps=" + stepsCompleted + '/' + stepsRequested
                + ", trades=" + tradeCount + ", volume=" + volume
                + ", elapsed=" + elapsedMillis + "ms, finalPrices=" + finalPrices + ']';
    }
}
