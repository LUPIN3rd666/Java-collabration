package com.trading.ui.javafx.model;

import com.trading.model.TraderKind;

/**
 * GUI permissions. The backend remains the source of truth for whether an
 * order is valid; this class only decides what the UI exposes.
 */
public final class TradingPolicy {

    private TradingPolicy() {
    }

    public static boolean canSubmit(TraderKind kind) {
        return kind == TraderKind.MANUAL;
    }

    public static boolean canCancel(TraderKind kind) {
        return kind == TraderKind.MANUAL;
    }

    public static boolean canConfigureStrategy(TraderKind kind) {
        return kind == TraderKind.STRATEGY;
    }

    public static String permissionText(TraderKind kind) {
        return switch (kind) {
            case MANUAL -> "可手动下单 / 撤单";
            case STRATEGY -> "策略自动交易；可编辑策略参数，禁止手动下单";
            case LLM -> "LLM 自动交易；仅能撤销自己的挂单，禁止人工下单";
        };
    }
}
