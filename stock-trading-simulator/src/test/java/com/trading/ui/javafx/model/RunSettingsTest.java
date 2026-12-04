package com.trading.ui.javafx.model;

import com.trading.config.AppConfig;
import com.trading.config.ConfigLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Run settings are validated before they reach the backend config loader.
 */
class RunSettingsTest {

    @Test
    @DisplayName("defaults come from the loaded configuration")
    void defaults() {
        AppConfig config = ConfigLoader.loadDefault();
        RunSettings settings = RunSettings.defaults(config);

        assertEquals(config.getSimulationSteps(), settings.getSteps());
        assertEquals(config.getTickDelayMillis(), settings.getDelayMillis());
        assertEquals(config.getTicksPerDay(), settings.getTicksPerDay());
        assertTrue(settings.getOverrides().isEmpty());
    }

    @Test
    @DisplayName("invalid steps/delay are rejected")
    void invalidValues() {
        assertThrows(IllegalArgumentException.class,
                () -> new RunSettings(0, 0, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new RunSettings(1, -1, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new RunSettings(RunSettings.MAX_STEPS + 1, 0, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new RunSettings(1, 0, 0, Map.of()));
    }

    @Test
    @DisplayName("the day length is independent and can be changed per run")
    void ticksPerDay() {
        RunSettings settings = new RunSettings(10, 0, 20, Map.of());

        assertEquals(20, settings.getTicksPerDay());
        assertEquals(20, settings.withSteps(20).getTicksPerDay());
        assertEquals(300, new RunSettings(10, 0, Map.of()).getTicksPerDay());
    }

    @Test
    @DisplayName("the GUI max-tick cap is 10000")
    void maxTickCap() {
        assertEquals(10_000, RunSettings.MAX_STEPS);
        assertEquals(10_000, new RunSettings(10_000, 0, Map.of()).getSteps());
    }

    @Test
    @DisplayName("overrides are copied and immutable")
    void overrides() {
        RunSettings settings = new RunSettings(10, 0, Map.of("risk.cooldown.ticks", "3"));

        assertEquals("3", settings.getOverrides().get("risk.cooldown.ticks"));
        assertThrows(UnsupportedOperationException.class,
                () -> settings.getOverrides().put("x", "y"));
    }
}
