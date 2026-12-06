package com.trading.simulation;

/**
 * Receives one aggregate equity-curve point per tick, after matching and
 * valuation.
 */
@FunctionalInterface
public interface EquityCurveListener {

    void onEquityCurve(EquityCurveEvent event);
}
