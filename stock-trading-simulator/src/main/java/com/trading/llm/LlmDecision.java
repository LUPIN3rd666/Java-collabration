package com.trading.llm;

import java.util.Locale;

/**
 * One decision parsed from the model response.
 *
 * <p>BUY and SELL <strong>must</strong> carry a symbol. The symbol must be one
 * of the symbols currently loaded into the market (hot list + fallback list);
 * there is no focus-symbol fallback anymore.</p>
 */
public final class LlmDecision {

    /** Actions allowed by the prompt protocol. */
    public enum Kind {
        BUY,
        SELL,
        CANCEL,
        WAIT
    }

    private final Kind kind;
    private final String symbol;
    private final double price;
    private final int quantity;
    private final long orderId;
    private final String reason;

    private LlmDecision(Kind kind, String symbol, double price, int quantity,
                        long orderId, String reason) {
        this.kind = kind;
        this.symbol = symbol;
        this.price = price;
        this.quantity = quantity;
        this.orderId = orderId;
        this.reason = reason == null ? "" : reason;
    }

    public static LlmDecision buy(String symbol, double price, int quantity, String reason) {
        return new LlmDecision(Kind.BUY, normalize(symbol), price, quantity, 0L, reason);
    }

    public static LlmDecision sell(String symbol, double price, int quantity, String reason) {
        return new LlmDecision(Kind.SELL, normalize(symbol), price, quantity, 0L, reason);
    }

    public static LlmDecision cancel(long orderId, String reason) {
        return new LlmDecision(Kind.CANCEL, null, 0.0, 0, orderId, reason);
    }

    public static LlmDecision wait(String reason) {
        return new LlmDecision(Kind.WAIT, null, 0.0, 0, 0L, reason);
    }

    private static String normalize(String symbol) {
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("BUY/SELL decision requires a symbol");
        }
        return symbol.trim().toUpperCase(Locale.ROOT);
    }

    public Kind getKind() {
        return kind;
    }

    /**
     * @return explicit symbol; never {@code null} for BUY/SELL
     */
    public String getSymbol() {
        return symbol;
    }

    public double getPrice() {
        return price;
    }

    public int getQuantity() {
        return quantity;
    }

    public long getOrderId() {
        return orderId;
    }

    public String getReason() {
        return reason;
    }

    @Override
    public String toString() {
        return switch (kind) {
            case WAIT -> "WAIT" + (reason.isEmpty() ? "" : " (" + reason + ')');
            case CANCEL -> String.format(Locale.US, "CANCEL #%d (%s)", orderId, reason);
            case BUY, SELL -> String.format(Locale.US, "%s %s %d @ %.2f (%s)",
                    kind, symbol, quantity, price, reason);
        };
    }
}
