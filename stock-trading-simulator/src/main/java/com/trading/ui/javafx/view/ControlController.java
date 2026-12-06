package com.trading.ui.javafx.view;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.config.LocalConfigStore;
import com.trading.event.MarketEvent;
import com.trading.llm.LlmConfig;
import com.trading.llm.LlmPromptTemplates;
import com.trading.model.TraderKind;
import com.trading.model.TraderType;
import com.trading.simulation.SimulationMarket;
import com.trading.ui.javafx.AppContext;
import com.trading.ui.javafx.data.MarketUiSnapshot;
import com.trading.ui.javafx.model.RunSettings;
import com.trading.ui.javafx.service.Dialogs;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * God-view controls: black swan, macro shock and run-parameter dialog.
 */
public final class ControlController {

    @FXML
    private ComboBox<String> symbolCombo;
    @FXML
    private TextField blackSwanPercentField;
    @FXML
    private Button blackSwanButton;
    @FXML
    private Slider macroSlider;
    @FXML
    private Label macroValueLabel;
    @FXML
    private Button macroButton;
    @FXML
    private Button runParamsButton;
    @FXML
    private Button poolSettingsButton;
    @FXML
    private Button llmProfileButton;
    @FXML
    private Label infoLabel;

    private AppContext context;

    public void setContext(AppContext context) {
        this.context = context;
        symbolCombo.getItems().add("ALL");
        symbolCombo.getItems().addAll(context.getSymbols());
        symbolCombo.getSelectionModel().selectFirst();

        blackSwanPercentField.setText("-8.0");
        macroSlider.setMin(-10);
        macroSlider.setMax(10);
        macroSlider.setValue(0);
        macroSlider.setBlockIncrement(0.5);
        macroValueLabel.setText("0.0%");
        macroSlider.valueProperty().addListener((observable, oldValue, newValue) ->
                macroValueLabel.setText(String.format(Locale.US, "%+.1f%%", newValue.doubleValue())));

        updateControls();
    }

    public void update(MarketUiSnapshot snapshot) {
        String symbol = symbolCombo.getValue();
        if (symbol != null && !"ALL".equals(symbol)) {
            infoLabel.setText(String.format(Locale.US,
                    "tick %d  %s 最新 %.2f", snapshot.getTick(), symbol,
                    snapshot.lastPrice(symbol)));
        } else {
            infoLabel.setText("tick " + snapshot.getTick()
                    + "  事件将作用于全部标的");
        }
        updateControls();
    }

    @FXML
    private void onBlackSwan() {
        SimulationMarket market = market();
        if (market == null) {
            Dialogs.warn(window(), "黑天鹅", "Market 尚未就绪");
            return;
        }
        String raw = blackSwanPercentField.getText();
        double percent;
        try {
            percent = Double.parseDouble(raw.trim());
        } catch (NumberFormatException | NullPointerException e) {
            Dialogs.warn(window(), "黑天鹅", "冲击幅度必须是数字，例如 -8.0");
            return;
        }
        if (!Double.isFinite(percent) || percent <= -100 || percent == 0) {
            Dialogs.warn(window(), "黑天鹅", "冲击幅度必须在 (-100, 0) 或 (0, +∞) 内且不为 0");
            return;
        }

        String symbol = symbolCombo.getValue();
        String target = "ALL".equals(symbol) ? null : symbol;
        if (!Dialogs.confirm(window(), "注入黑天鹅",
                "对 " + (target == null ? "全部标的" : target)
                        + " 注入 " + String.format(Locale.US, "%+.2f%%", percent)
                        + " 的价格冲击？")) {
            return;
        }

        context.getTasks().submit("black-swan",
                () -> market.triggerBlackSwan(target, percent),
                event -> {
                    context.getLogService().info("黑天鹅已注入: " + describe(event));
                    infoLabel.setText("黑天鹅已注入");
                },
                error -> {
                    context.getLogService().error("黑天鹅注入失败", error);
                    Dialogs.error(window(), "黑天鹅", error.getMessage());
                });
    }

    @FXML
    private void onMacro() {
        SimulationMarket market = market();
        if (market == null) {
            return;
        }
        double percent = macroSlider.getValue();
        if (Math.abs(percent) < 1e-9) {
            Dialogs.warn(window(), "宏观冲击", "请先把滑块移到非零位置");
            return;
        }
        context.getTasks().submit("macro-shock",
                () -> market.applyMacroShock(percent),
                event -> {
                    context.getLogService().info("宏观冲击已应用: " + describe(event));
                    infoLabel.setText(String.format(Locale.US,
                            "宏观冲击 %+.2f%% 已应用", percent));
                },
                error -> {
                    context.getLogService().error("宏观冲击失败", error);
                    Dialogs.error(window(), "宏观冲击", error.getMessage());
                });
    }

    @FXML
    private void onLlmProfiles() {
        List<String> ids = context.getTraderOptions().stream()
                .filter(option -> option.getKind() == TraderKind.LLM)
                .map(option -> option.getAgentId())
                .toList();
        if (ids.isEmpty()) {
            Dialogs.warn(window(), "LLM 个体配置", "当前交易员池没有 LLM 交易员");
            return;
        }
        AppConfig base = context.getBaseConfig();
        LlmConfig global = base.getLlmConfig();

        ComboBox<String> agentCombo = new ComboBox<>(
                javafx.collections.FXCollections.observableArrayList(ids));
        agentCombo.getSelectionModel().selectFirst();

        ComboBox<String> templateCombo = new ComboBox<>();
        templateCombo.getItems().add("(custom only)");
        templateCombo.getItems().addAll(LlmPromptTemplates.available());

        TextArea customArea = new TextArea();
        customArea.setPrefRowCount(3);
        customArea.setPrefColumnCount(34);
        customArea.setWrapText(true);

        ComboBox<String> triggerCombo = new ComboBox<>(
                javafx.collections.FXCollections.observableArrayList(
                        "EVENT", "TICK", "KLINE"));
        ComboBox<Integer> klineCombo = new ComboBox<>(
                javafx.collections.FXCollections.observableArrayList(5, 15));
        TextField modelField = new TextField();
        modelField.setPrefWidth(160);
        TextField intervalField = new TextField();
        intervalField.setPrefWidth(70);
        TextField failuresField = new TextField();
        failuresField.setPrefWidth(70);

        Runnable load = () -> {
            AgentConfig agent = context.findAgentConfig(agentCombo.getValue());
            if (agent == null) {
                return;
            }
            String template = agent.getStringParam("llm.prompt.template", "");
            templateCombo.setValue(template == null || template.isBlank()
                    ? "(custom only)" : template);
            customArea.setText(agent.getStringParam("llm.system.prompt", ""));
            triggerCombo.setValue(agent.getStringParam("llm.trigger",
                    global.getTrigger().name()));
            klineCombo.setValue(agent.getIntParam("llm.kline.minutes",
                    global.getKlineMinutes()));
            modelField.setText(agent.getStringParam("llm.model", global.getModel()));
            intervalField.setText(String.valueOf(agent.getIntParam(
                    "llm.min.interval.ticks", global.getMinIntervalTicks())));
            failuresField.setText(String.valueOf(agent.getIntParam(
                    "llm.max.consecutive.failures", global.getMaxConsecutiveFailures())));
        };
        agentCombo.valueProperty().addListener((o, a, b) -> load.run());
        load.run();

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(8);
        grid.addRow(0, new Label("LLM 交易员"), agentCombo);
        grid.addRow(1, new Label("提示词模板"), templateCombo);
        grid.addRow(2, new Label("自定义补充"), customArea);
        GridPane.setColumnSpan(customArea, 3);
        grid.addRow(3, new Label("触发方式"), triggerCombo,
                new Label("K线周期(分钟)"), klineCombo);
        grid.addRow(4, new Label("模型"), modelField,
                new Label("最小间隔(tick)"), intervalField);
        grid.addRow(5, new Label("连续失败阈值"), failuresField);
        Label hint = new Label("共享 llm.endpoint / llm.api.key；每个 LLM 的模板、触发、"
                + "K线、间隔、阈值、模型独立保存。模板：steady=稳健，short-term=短线，"
                + "aggressive=激进，risk-conservative=风控保守，reversal=反转套利。");
        hint.setWrapText(true);
        hint.setMaxWidth(420);
        hint.setStyle("-fx-text-fill: #9aa4b2;");
        grid.add(hint, 0, 6, 4, 1);

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(window());
        dialog.setTitle("LLM 个体配置");
        dialog.setHeaderText("每个 LLM 独立配置；Key/地址共用。下一次 Run 生效。");
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        Optional<ButtonType> result = dialog.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) {
            return;
        }
        try {
            String agentId = agentCombo.getValue();
            int interval = Integer.parseInt(intervalField.getText().trim());
            int failures = Integer.parseInt(failuresField.getText().trim());
            if (interval < 1 || failures < 1) {
                throw new NumberFormatException("interval/failures must be >= 1");
            }
            String model = modelField.getText() == null ? "" : modelField.getText().trim();
            if (model.isEmpty()) {
                throw new IllegalArgumentException("模型名称不能为空");
            }
            String template = "(custom only)".equals(templateCombo.getValue())
                    ? "" : templateCombo.getValue();
            String prompt = customArea.getText() == null ? "" : customArea.getText().trim();

            String prefix = "agent." + agentId + ".strategy.llm.";
            Map<String, String> overrides = new LinkedHashMap<>();
            overrides.put(prefix + "prompt.template", template);
            overrides.put(prefix + "system.prompt", prompt);
            overrides.put(prefix + "trigger", triggerCombo.getValue());
            overrides.put(prefix + "kline.minutes", String.valueOf(klineCombo.getValue()));
            overrides.put(prefix + "min.interval.ticks", String.valueOf(interval));
            overrides.put(prefix + "max.consecutive.failures", String.valueOf(failures));
            overrides.put(prefix + "model", model);

            LocalConfigStore.save(LocalConfigStore.DEFAULT_FILE, overrides);
            Map<String, String> merged = new LinkedHashMap<>(
                    context.getRunSettings().getOverrides());
            merged.putAll(overrides);
            context.setRunSettings(context.getRunSettings().withOverrides(merged));

            context.getLogService().info("LLM 个体配置已更新: " + agentId
                    + ", template=" + (template.isEmpty() ? "custom" : template)
                    + ", trigger=" + triggerCombo.getValue()
                    + ", model=" + model);
            infoLabel.setText("已保存 " + agentId + "；下一次 Run 生效");
        } catch (NumberFormatException ex) {
            Dialogs.warn(window(), "LLM 个体配置", "间隔和失败阈值必须是 >= 1 的整数");
        } catch (IllegalArgumentException ex) {
            Dialogs.warn(window(), "LLM 个体配置", ex.getMessage());
        }
    }

    @FXML
    private void onPoolSettings() {
        AppConfig base = context.getBaseConfig();
        Map<TraderType, Integer> counts = new EnumMap<>(TraderType.class);
        for (TraderType type : TraderType.values()) {
            counts.put(type, 0);
        }
        for (AgentConfig agent : base.getAgents()) {
            counts.merge(TraderType.from(agent.getTraderKind(), agent.getStrategyName()),
                    1, Integer::sum);
        }
        LlmConfig llm = base.getLlmConfig();
        String storedKey = LocalConfigStore.readApiKey();
        if (storedKey.isBlank()) {
            storedKey = llm.getApiKey();
        }

        TextField manualField = countField(counts.get(TraderType.MANUAL));
        TextField randomField = countField(counts.get(TraderType.RANDOM));
        TextField momentumField = countField(counts.get(TraderType.MOMENTUM));
        TextField meanRevField = countField(counts.get(TraderType.MEAN_REVERSION));
        TextField gridField = countField(counts.get(TraderType.GRID));
        TextField rsiField = countField(counts.get(TraderType.RSI));
        TextField llmField = countField(counts.get(TraderType.LLM));

        TextField endpointField = new TextField(llm.getEndpoint());
        endpointField.setPrefWidth(360);
        TextField modelField = new TextField(llm.getModel());
        modelField.setPrefWidth(200);

        TextArea promptArea = new TextArea(llm.getSystemPrompt());
        promptArea.setPrefRowCount(3);
        promptArea.setPrefColumnCount(36);
        promptArea.setWrapText(true);

        ComboBox<String> triggerCombo = new ComboBox<>(
                javafx.collections.FXCollections.observableArrayList(
                        "EVENT", "TICK", "KLINE"));
        triggerCombo.setValue(llm.getTrigger().name());
        ComboBox<Integer> klineCombo = new ComboBox<>(
                javafx.collections.FXCollections.observableArrayList(5, 15));
        klineCombo.setValue(llm.getKlineMinutes());

        TextField intervalField = new TextField(String.valueOf(llm.getMinIntervalTicks()));
        intervalField.setPrefWidth(80);
        TextField failuresField = new TextField(
                String.valueOf(llm.getMaxConsecutiveFailures()));
        failuresField.setPrefWidth(80);
        TextField barsField = new TextField(String.valueOf(llm.getMaxBars()));
        barsField.setPrefWidth(80);
        CheckBox logPayload = new CheckBox("记录 prompt / 原始输出");
        logPayload.setSelected(llm.isLogPayload());

        PasswordField keyField = new PasswordField();
        keyField.setPromptText("留空保持现有 Key（当前 " + LocalConfigStore.maskedKey(storedKey) + "）");
        keyField.setPrefWidth(360);

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(8);
        grid.addRow(0, new Label("MANUAL"), manualField,
                new Label("RANDOM"), randomField);
        grid.addRow(1, new Label("MOMENTUM"), momentumField,
                new Label("MEAN_REVERSION"), meanRevField);
        grid.addRow(2, new Label("GRID"), gridField,
                new Label("RSI"), rsiField);
        grid.addRow(3, new Label("LLM"), llmField);

        grid.addRow(4, new Label("API 地址"), endpointField);
        GridPane.setColumnSpan(endpointField, 3);
        grid.addRow(5, new Label("模型"), modelField);
        GridPane.setColumnSpan(modelField, 3);
        grid.addRow(6, new Label("系统提示词"), promptArea);
        GridPane.setColumnSpan(promptArea, 3);
        grid.addRow(7, new Label("触发方式"), triggerCombo,
                new Label("K线周期(分钟)"), klineCombo);
        grid.addRow(8, new Label("最小间隔(tick)"), intervalField,
                new Label("连续失败阈值"), failuresField);
        grid.addRow(9, new Label("最多K线数"), barsField, new Label("日志"), logPayload);
        grid.addRow(10, new Label("API Key"), keyField);
        GridPane.setColumnSpan(keyField, 3);
        grid.addRow(11, new Label(""));
        Label hint = new Label("Key 仅写入本地 config.properties（已 gitignore），日志只显示掩码。"
                + "  每交易日 tick 请在顶部工具栏配置。");
        hint.setStyle("-fx-text-fill: #9aa4b2;");
        grid.add(hint, 1, 11);
        GridPane.setColumnSpan(hint, 3);

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(window());
        dialog.setTitle("交易员池 / LLM 设置");
        dialog.setHeaderText("修改交易员数量与 LLM 参数；数量变更在下次 Run 生效。");
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        Optional<ButtonType> result = dialog.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) {
            return;
        }

        try {
            int manual = parseCount(manualField, "MANUAL");
            int random = parseCount(randomField, "RANDOM");
            int momentum = parseCount(momentumField, "MOMENTUM");
            int meanRev = parseCount(meanRevField, "MEAN_REVERSION");
            int gridCount = parseCount(gridField, "GRID");
            int rsi = parseCount(rsiField, "RSI");
            int llmCount = parseCount(llmField, "LLM");
            int interval = Integer.parseInt(intervalField.getText().trim());
            int failures = Integer.parseInt(failuresField.getText().trim());
            int bars = Integer.parseInt(barsField.getText().trim());
            if (interval < 1 || failures < 1 || bars < 1) {
                throw new NumberFormatException("interval/failures/bars must be >= 1");
            }
            if (endpointField.getText().isBlank() || modelField.getText().isBlank()
                    || promptArea.getText().isBlank()) {
                throw new IllegalArgumentException("API 地址、模型、系统提示词不能为空");
            }

            Map<String, String> overrides = new LinkedHashMap<>();
            overrides.put("trader.manual.count", String.valueOf(manual));
            overrides.put("trader.random.count", String.valueOf(random));
            overrides.put("trader.momentum.count", String.valueOf(momentum));
            overrides.put("trader.mean.reversion.count", String.valueOf(meanRev));
            overrides.put("trader.grid.count", String.valueOf(gridCount));
            overrides.put("trader.rsi.count", String.valueOf(rsi));
            overrides.put("trader.llm.count", String.valueOf(llmCount));
            overrides.put("llm.endpoint", endpointField.getText().trim());
            overrides.put("llm.model", modelField.getText().trim());
            overrides.put("llm.system.prompt", promptArea.getText().trim());
            overrides.put("llm.trigger", triggerCombo.getValue());
            overrides.put("llm.kline.minutes", String.valueOf(klineCombo.getValue()));
            overrides.put("llm.min.interval.ticks", String.valueOf(interval));
            overrides.put("llm.max.consecutive.failures", String.valueOf(failures));
            overrides.put("llm.max.bars", String.valueOf(bars));
            overrides.put("llm.log.payload", String.valueOf(logPayload.isSelected()));

            String newKey = keyField.getText() == null ? "" : keyField.getText().trim();
            if (!newKey.isEmpty()) {
                LocalConfigStore.saveApiKey(newKey);
            }

            // Persist non-secret settings in the local overlay; the key is
            // written separately and never enters the run overrides.
            LocalConfigStore.save(LocalConfigStore.DEFAULT_FILE, overrides);

            Map<String, String> merged = new LinkedHashMap<>(
                    context.getRunSettings().getOverrides());
            merged.putAll(overrides);
            context.setRunSettings(context.getRunSettings().withOverrides(merged));

            String masked = LocalConfigStore.maskedKey(
                    newKey.isEmpty() ? storedKey : newKey);
            context.getLogService().info("交易员池 / LLM 配置已更新: MANUAL=" + manual
                    + " RANDOM=" + random + " MOMENTUM=" + momentum
                    + " MEAN_REVERSION=" + meanRev + " GRID=" + gridCount
                    + " RSI=" + rsi + " LLM=" + llmCount
                    + ", endpoint=" + endpointField.getText().trim()
                    + ", model=" + modelField.getText().trim()
                    + ", key=" + masked);
            infoLabel.setText("已保存；下一次 Run 生效（Key 仅本地保存）");
        } catch (NumberFormatException ex) {
            Dialogs.warn(window(), "交易员池 / LLM 设置", "数量必须是整数且 >= 0；间隔/阈值 >= 1");
        } catch (IllegalArgumentException ex) {
            Dialogs.warn(window(), "交易员池 / LLM 设置", ex.getMessage());
        }
    }

    private static TextField countField(Integer value) {
        TextField field = new TextField(String.valueOf(value == null ? 0 : value));
        field.setPrefWidth(70);
        return field;
    }

    private static int parseCount(TextField field, String label) {
        int value = Integer.parseInt(field.getText().trim());
        if (value < 0) {
            throw new NumberFormatException(label + " must be >= 0");
        }
        return value;
    }

    @FXML
    private void onRunParams() {
        RunSettings current = context.getRunSettings();
        Dialog<RunSettings> dialog = new Dialog<>();
        dialog.initOwner(window());
        dialog.setTitle("运行参数");
        dialog.setHeaderText("修改下一次 Run 的步数与每 tick 间隔");

        TextField stepsField = new TextField(String.valueOf(current.getSteps()));
        TextField delayField = new TextField(String.valueOf(current.getDelayMillis()));
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(8);
        grid.addRow(0, new Label("步数"), stepsField);
        grid.addRow(1, new Label("每 tick 间隔(ms)"), delayField);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        dialog.setResultConverter(button -> {
            if (button != ButtonType.OK) {
                return null;
            }
            try {
                int steps = Integer.parseInt(stepsField.getText().trim());
                long delay = Long.parseLong(delayField.getText().trim());
                RunSettings next = current.withSteps(steps).withDelayMillis(delay);
                context.setRunSettings(next);
                context.getLogService().info("运行参数已更新: " + next.describe());
                return next;
            } catch (IllegalArgumentException e) {
                Dialogs.warn(window(), "运行参数", "步数必须 1 - 10000，间隔必须 >= 0");
                return null;
            }
        });

        Optional<RunSettings> result = dialog.showAndWait();
        result.ifPresent(settings -> infoLabel.setText("下次 Run: "
                + settings.getSteps() + " ticks / " + settings.getDelayMillis() + " ms"));
    }

    private void updateControls() {
        boolean ready = market() != null;
        blackSwanButton.setDisable(!ready);
        macroButton.setDisable(!ready);
        runParamsButton.setDisable(!ready);
        if (poolSettingsButton != null) {
            poolSettingsButton.setDisable(context == null);
        }
        if (llmProfileButton != null) {
            llmProfileButton.setDisable(context == null);
        }
    }

    private SimulationMarket market() {
        return context == null ? null : context.getSessions().getMarket();
    }

    private Window window() {
        return symbolCombo.getScene() == null ? null : symbolCombo.getScene().getWindow();
    }

    private static String describe(MarketEvent event) {
        return event == null ? "(无事件)"
                : String.format(Locale.US, "%s %s 请求 %+.2f%% 实际 %+.2f%%",
                event.getType(), event.getSymbol(),
                event.getRequestedPercent(), event.getAppliedPercent());
    }
}
