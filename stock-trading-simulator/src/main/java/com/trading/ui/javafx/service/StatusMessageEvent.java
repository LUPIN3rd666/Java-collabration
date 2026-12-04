package com.trading.ui.javafx.service;

/**
 * Presentation event for the main status bar.
 *
 * <p>Trading controllers publish this after a manual order/cancel is accepted
 * or rejected, so a {@code TradingException} is visible in both the log and the
 * status bar, as required by iteration 7.</p>
 */
public final class StatusMessageEvent {

    private final String message;
    private final boolean error;

    public StatusMessageEvent(String message, boolean error) {
        this.message = message == null ? "" : message;
        this.error = error;
    }

    public String getMessage() {
        return message;
    }

    public boolean isError() {
        return error;
    }
}
