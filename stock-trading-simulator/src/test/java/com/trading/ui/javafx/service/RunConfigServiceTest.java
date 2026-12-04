package com.trading.ui.javafx.service;

import com.trading.config.AppConfig;
import com.trading.config.ConfigLoader;
import com.trading.model.TraderKind;
import com.trading.ui.javafx.model.RunSettings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The GUI builds a fresh backend config by overlaying properties; the backend
 * loader remains the only parser.
 */
class RunConfigServiceTest {

    @Test
    @DisplayName("overrides produce a new AppConfig without mutating the base")
    void buildsOverriddenConfig() throws Exception {
        AppConfig base = ConfigLoader.loadDefault();
        RunConfigService service = new RunConfigService(base);

        AppConfig run = service.build(new RunSettings(17, 5, Map.of(
                "strategy.grid.step.percent", "0.50",
                "strategy.grid.lower.percent", "-4.0",
                "strategy.grid.upper.percent", "6.0",
                "risk.cooldown.ticks", "3",
                "trader.manual.initial.balance", "123456.00")));

        assertEquals(17, run.getSimulationSteps());
        assertEquals(5, run.getTickDelayMillis());
        assertEquals(0.50, run.getAgents().get(0).getStrategyParameters()
                .getGridStepPercent(), 1e-9);
        assertEquals(-4.0, run.getAgents().get(0).getStrategyParameters()
                .getGridLowerPercent(), 1e-9);
        assertEquals(123456.00, run.getAgents().get(0).getInitialCash(), 1e-9);
        assertTrue(run.getAgents().stream()
                .anyMatch(agent -> agent.getTraderKind() == TraderKind.LLM));

        // The original config object is immutable and untouched.
        assertEquals(100, base.getSimulationSteps());
        assertEquals(100_000.00, base.getAgents().get(0).getInitialCash(), 1e-9);
    }

    @Test
    @DisplayName("chart tick minutes defaults to one")
    void chartTickMinutes() {
        RunConfigService service = new RunConfigService(ConfigLoader.loadDefault());
        assertEquals(1, service.chartTickMinutes());
    }

    @Test
    @DisplayName("the API key reaches the run config but never the generated file")
    void apiKeyIsNotPersisted(@TempDir Path directory) throws Exception {
        Path output = directory.resolve("out");
        Path baseFile = directory.resolve("base.properties");
        Files.writeString(baseFile, """
                stocks=AAPL,GOOGL,TSLA
                AAPL=100.00
                GOOGL=200.00
                TSLA=300.00
                trader.manual.count=1
                trader.manual.initial.balance=100000.00
                output.directory=%s
                llm.api.key=sk-super-secret-9999
                """.formatted(output.toString().replace('\\', '/')), StandardCharsets.UTF_8);

        AppConfig base = ConfigLoader.load(baseFile);
        RunConfigService service = new RunConfigService(base);
        AppConfig run = service.build(new RunSettings(3, 0, Map.of()));

        assertEquals("sk-super-secret-9999", run.getLlmConfig().getApiKey(),
                "the key must reach the in-memory config");
        Path generatedDirectory = output.resolve("gui-config");
        try (var files = Files.list(generatedDirectory)) {
            for (Path file : files.toList()) {
                assertFalse(Files.readString(file).contains("sk-super-secret-9999"),
                        "generated config must not contain the API key: " + file);
            }
        }
    }
}
