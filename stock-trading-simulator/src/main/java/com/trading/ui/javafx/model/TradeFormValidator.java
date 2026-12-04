package com.trading.ui.javafx.model;

import com.trading.model.Side;
import com.trading.model.TraderKind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure validation of the manual order form, before the order reaches the
 * backend. The backend still validates price band, cash and holdings.
 */
public final class TradeFormValidator {

    public static final int LOT_SIZE = 100;
    private static final double TICK = 0.01;

    private TradeFormValidator() {
    }

    public static ValidationResult validate(TraderKind kind, String symbol, Side side,
                                            String priceText, String quantityText) {
        List<String> errors = new ArrayList<>();

        if (!TradingPolicy.canSubmit(kind)) {
            errors.add("当前交易员不是 MANUAL，禁止手动下单");
        }
        if (symbol == null || symbol.isBlank()) {
            errors.add("请选择标的");
        }
        if (side == null) {
            errors.add("请选择买卖方向");
        }

        double price = 0.0;
        String priceRaw = priceText == null ? "" : priceText.trim();
        if (priceRaw.isEmpty()) {
            errors.add("请输入限价");
        } else {
            try {
                price = Double.parseDouble(priceRaw);
                if (!(price > 0) || !Double.isFinite(price)) {
                    errors.add("限价必须为正数");
                } else {
                    double cents = Math.rint(price * 100.0);
                    if (Math.abs(price * 100.0 - cents) > 1e-6) {
                        errors.add("限价必须是最小变动价位 " + TICK + " 的整数倍");
                    }
                }
            } catch (NumberFormatException e) {
                errors.add("限价不是合法数字");
            }
        }

        int quantity = 0;
        String quantityRaw = quantityText == null ? "" : quantityText.trim();
        if (quantityRaw.isEmpty()) {
            errors.add("请输入数量");
        } else {
            try {
                quantity = Integer.parseInt(quantityRaw);
                if (quantity <= 0) {
                    errors.add("数量必须大于 0");
                } else if (quantity % LOT_SIZE != 0) {
                    errors.add("数量必须是 " + LOT_SIZE + " 的整数倍");
                }
            } catch (NumberFormatException e) {
                errors.add("数量不是合法整数");
            }
        }

        return new ValidationResult(errors.isEmpty(), errors, price, quantity);
    }

    /**
     * Result of one form check; never {@code null}.
     */
    public static final class ValidationResult {

        private final boolean valid;
        private final List<String> errors;
        private final double price;
        private final int quantity;

        private ValidationResult(boolean valid, List<String> errors,
                                 double price, int quantity) {
            this.valid = valid;
            this.errors = Collections.unmodifiableList(errors);
            this.price = price;
            this.quantity = quantity;
        }

        public boolean isValid() {
            return valid;
        }

        public List<String> getErrors() {
            return errors;
        }

        public String getMessage() {
            return String.join("；", errors);
        }

        public double getPrice() {
            return price;
        }

        public int getQuantity() {
            return quantity;
        }
    }
}
