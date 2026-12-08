package com.trading.ui.console;

import com.trading.config.AppConfig;
import com.trading.config.ConfigLoader;
import com.trading.simulation.MarketBootstrap;
import com.trading.simulation.SimulationMarket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Console session must not create market_snapshot.csv when the feature is off.
 */
class ConsoleSessionFileTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("enabled=false and interval=0 create no market_snapshot file")
    void disabledSnapshotCreatesNoFile() throws Exception {
        assertNoSnapshotFile(false, 10, "disabled");
        assertNoSnapshotFile(true, 0, "zero-interval");
    }

    private void assertNoSnapshotFile(boolean enabled, int interval, String name)
            throws Exception {
        Path output = tempDir.resolve("out-" + name);
        Files.createDirectories(output);
        Path configFile = tempDir.resolve("config-" + name + ".properties");
        String configText = """
                stocks=AAPL
                AAPL=100.00
                agent.human.count=1
                agent.human.initial.balance=10000.00
                agent.human.strategies=random
                agent.ai.count=0
                agent.initial.shares=AAPL:10
                market.snapshot.enabled=%s
                market.snapshot.interval=%d
                output.directory=%s
                """.formatted(enabled, interval,
                output.toAbsolutePath().toString().replace('\\', '/'));
        Files.writeString(configFile, configText, StandardCharsets.UTF_8);

        AppConfig config = ConfigLoader.load(configFile);
        SimulationMarket market = MarketBootstrap.create(config);
        try (ConsoleApp app = new ConsoleApp(market,
                new ByteArrayInputStream(new byte[0]),
                new PrintStream(OutputStream.nullOutputStream()))) {
            // Construction is enough: recorders are created here.
        }

        Path session;
        try (Stream<Path> paths = Files.list(output)) {
            session = paths.filter(Files::isDirectory).findFirst().orElseThrow();
        }
        boolean hasSnapshot;
        try (Stream<Path> files = Files.list(session)) {
            hasSnapshot = files.anyMatch(path -> path.getFileName().toString()
                    .startsWith("market_snapshot_"));
        }
        assertFalse(hasSnapshot, "market_snapshot must not be created for " + name);
        assertTrue(Files.exists(session.resolve("agent_errors_"
                + session.getFileName().toString().replaceFirst("^run_", "") + ".csv")));
    }
}
