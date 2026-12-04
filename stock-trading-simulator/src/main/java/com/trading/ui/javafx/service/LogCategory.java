package com.trading.ui.javafx.service;

/**
 * Log source category shown in the GUI filter.
 */
public enum LogCategory {

    MARKET("行情"),
    TRADE("交易委托"),
    LLM("LLM交互"),
    ERROR("报错"),
    SYSTEM("系统");

    private final String label;

    LogCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
