package com.example.trading.model;

import java.util.Locale;

/**
 * 成交记录（不可变）。
 */
public class Trade {
    public final String symbol;
    public final double price;
    public final int quantity;
    public final String buyer;
    public final String seller;
    public final long timestamp = System.currentTimeMillis();

    public Trade(String symbol, double price, int qty, String buyer, String seller) {
        this.symbol = symbol;
        this.price = price;
        this.quantity = qty;
        this.buyer = buyer;
        this.seller = seller;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "TRADE %s %.2f x %d (buy=%s sell=%s)",
                symbol, price, quantity, buyer, seller);
    }
}