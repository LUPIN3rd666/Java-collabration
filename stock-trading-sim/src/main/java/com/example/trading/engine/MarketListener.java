package com.example.trading.engine;

import com.example.trading.model.Order;
import com.example.trading.model.Trade;

/**
 * 引擎事件回调接口。
 */
public interface MarketListener {
    void onTrade(Trade trade);
    void onReject(String traderId, String reason);
    default void onOrderExpired(Order order) {}
}
