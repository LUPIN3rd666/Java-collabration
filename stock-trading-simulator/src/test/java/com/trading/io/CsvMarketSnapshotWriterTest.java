package com.trading.io;

import com.trading.simulation.MarketSnapshotEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Long-format market_snapshot.csv contract and field values.
 */
class CsvMarketSnapshotWriterTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("market_snapshot.csv writes the fixed six columns and formatted values")
    void writesFixedColumns() throws IOException {
        Path file = tempDir.resolve("market_snapshot_run_test.csv");
        LocalDateTime time = LocalDateTime.of(2026, 1, 2, 3, 4, 5);

        try (CsvMarketSnapshotWriter writer = new CsvMarketSnapshotWriter(file)) {
            writer.onSnapshot(new MarketSnapshotEvent(
                    10, time, "AAPL", 100.5, 1234.5, 200));
            writer.onSnapshot(new MarketSnapshotEvent(
                    10, time, "GOOGL", 200.25, 1234.5, 50));
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));

        assertEquals(3, rows.size());
        assertEquals(CsvSchemas.MARKET_SNAPSHOT, rows.get(0));
        assertEquals(List.of("10", "2026-01-02 03:04:05.000", "AAPL",
                "100.50", "1234.50", "200"), rows.get(1));
        assertEquals(List.of("10", "2026-01-02 03:04:05.000", "GOOGL",
                "200.25", "1234.50", "50"), rows.get(2));
    }
}
