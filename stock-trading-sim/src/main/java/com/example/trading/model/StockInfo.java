package com.example.trading.model;

/**
 * 股票元信息（不可变 record）。
 */
public record StockInfo(
        String symbol,
        String name,
        String market,
        String sector,
        double initialPrice
) {}