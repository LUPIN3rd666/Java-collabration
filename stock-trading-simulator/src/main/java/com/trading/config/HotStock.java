package com.trading.config;

/**
 * One A-share symbol from the startup hot list.
 */
public final class HotStock {

    private final String symbol;
    private final String name;
    private final double price;

    public HotStock(String symbol, String name, double price) {
        this.symbol = symbol;
        this.name = name;
        this.price = price;
    }

    public String getSymbol() {
        return symbol;
    }

    public String getName() {
        return name;
    }

    public double getPrice() {
        return price;
    }

    @Override
    public String toString() {
        return symbol + "(" + name + ")@" + price;
    }
}
