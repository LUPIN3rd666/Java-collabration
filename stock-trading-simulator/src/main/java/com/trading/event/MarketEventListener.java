package com.trading.event;

/**
 * Listener for exogenous market events.
 *
 * <p>The console attaches a printer and the CSV recorder attaches a writer; a
 * future JavaFX window can attach a controller without changing the market
 * API.</p>
 */
@FunctionalInterface
public interface MarketEventListener {

    void onEvent(MarketEvent event);
}
