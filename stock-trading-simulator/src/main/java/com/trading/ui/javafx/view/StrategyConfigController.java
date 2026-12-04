package com.trading.ui.javafx.view;

import com.trading.config.AgentConfig;
import com.trading.model.TraderKind;
import com.trading.ui.javafx.AppContext;
import com.trading.ui.javafx.data.MarketUiSnapshot;
import com.trading.ui.javafx.model.StrategyParameterForm;
import com.trading.ui.javafx.model.TradingPolicy;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;

/**
 * Strategy parameter editor, visible only for a selected STRATEGY desk.
 *
 * <p>Values are written as property overrides for the <em>next</em> run; the
 * backend config loader rebuilds the strategy, so there is no live mutation of
 * iteration 1-4 objects.</p>
 */
public final class StrategyConfigController {

    @FXML
    private VBox root;
    @FXML
    private Label titleLabel;
    @FXML
    private Label hintLabel;
    @FXML
    private TextField stepField;
    @FXML
    private TextField quantityField;
    @FXML
    private TextField maxLevelsField;
    @FXML
    private TextField lowerField;
    @FXML
    private TextField upperField;
    @FXML
    private TextField cooldownField;
    @FXML
    private TextField initialCashField;
    @FXML
    private Label rangeLabel;
    @FXML
    private Label validationLabel;
    @FXML
    private Button applyButton;

    private AppContext context;

    public void setContext(AppContext context) {
        this.context = context;
        context.selectedTraderIdProperty().addListener(
                (observable, oldValue, newValue) -> refresh());
        refresh();
    }

    public void update(MarketUiSnapshot snapshot) {
        if (!root.isVisible()) {
            return;
        }        String symbol = context.getSymbols().isEmpty() ? null : context.getSymbols().get(0);
        if (symbol == null) {
            return;
        }
        double base = snapshot.lastPrice(symbol);
        if (base > 0) {
            double lower = base * (1.0 + parse(lowerField, 0.0) / 100.0);
            double upper = base * (1.0 + parse(upperField, 0.0) / 100.0);
            rangeLabel.setText(String.format(Locale.US,
                    "参考 %s 当前价 %.2f：区间约 [%.2f, %.2f]（实际以运行后首个价格为基准）",
                    symbol, base, lower, upper));
        }
    }

    @FXML
    private void onApply() {
        AgentConfig config = context.getSelectedAgentConfig();
        if (config == null) {
            validationLabel.setText("未选择交易员");
            return;
        }

        Double step = parseOrNull(stepField);
        Integer quantity = parseIntOrNull(quantityField);
        Integer levels = parseIntOrNull(maxLevelsField);
        Double lower = parseOrNull(lowerField);
        Double upper = parseOrNull(upperField);
        Integer cooldown = parseIntOrNull(cooldownField);
        Double initialCash = parseOrNull(initialCashField);

        if (step == null || quantity == null || levels == null || lower == null
                || upper == null || cooldown == null || initialCash == null) {
            validationLabel.setText("所有参数都必须是合法数字");
            return;
        }

        StrategyParameterForm form = new StrategyParameterForm(
                step, quantity, levels, lower, upper, cooldown, initialCash);
        List<String> errors = form.validate();
        if (!errors.isEmpty()) {
            validationLabel.setText(String.join("；", errors));
            return;
        }

        try {
            context.setRunSettings(context.getRunSettings()
                    .withOverrides(form.toOverrides(config.getType())));
        } catch (IllegalStateException e) {
            validationLabel.setText(e.getMessage());
            return;
        }

        validationLabel.setText("已保存，下一次 Run 生效");
        context.getLogService().info("策略参数已更新: " + form.rangeDescription()
                + ", cooldown=" + cooldown + ", initialCash=" + initialCash);
        updateRangeFromLastPrice();
    }

    /**
     * @return whether the strategy panel is currently shown for the selected
     *         STRATEGY trader
     */
    public boolean isVisible() {
        return root.isVisible();
    }

    private void refresh() {
        AgentConfig config = context == null ? null : context.getSelectedAgentConfig();
        TraderKind kind = context == null ? null : context.getSelectedKind();
        boolean visible = config != null && TradingPolicy.canConfigureStrategy(kind);
        root.setVisible(visible);
        root.setManaged(visible);
        if (!visible) {
            return;
        }

        StrategyParameterForm form = StrategyParameterForm.from(config);
        stepField.setText(format(form.getStepPercent()));
        quantityField.setText(String.valueOf(form.getQuantity()));
        maxLevelsField.setText(String.valueOf(form.getMaxLevels()));
        lowerField.setText(format(form.getLowerPercent()));
        upperField.setText(format(form.getUpperPercent()));
        cooldownField.setText(String.valueOf(form.getCooldownTicks()));
        initialCashField.setText(format(form.getInitialCash()));

        boolean grid = "grid".equalsIgnoreCase(config.getStrategyName());
        stepField.setDisable(!grid);
        quantityField.setDisable(!grid);
        maxLevelsField.setDisable(!grid);
        lowerField.setDisable(!grid);
        upperField.setDisable(!grid);

        hintLabel.setText(grid
                ? "仅 STRATEGY 可见；网格区间相对首个成交价"
                : "当前策略不是 grid：网格字段只读，冷却/初始资金仍可调整");
        rangeLabel.setText(form.rangeDescription());
        validationLabel.setText("");
        applyButton.setDisable(false);
        updateRangeFromLastPrice();
    }

    private void updateRangeFromLastPrice() {
        MarketUiSnapshot snapshot = context.currentSnapshot();
        if (snapshot != null) {
            update(snapshot);
        }
    }

    private static String format(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    private static double parse(TextField field, double fallback) {
        Double value = parseOrNull(field);
        return value == null ? fallback : value;
    }

    private static Double parseOrNull(TextField field) {
        try {
            return Double.parseDouble(field.getText().trim());
        } catch (NumberFormatException | NullPointerException e) {
            return null;
        }
    }

    private static Integer parseIntOrNull(TextField field) {
        try {
            return Integer.parseInt(field.getText().trim());
        } catch (NumberFormatException | NullPointerException e) {
            return null;
        }
    }
}
