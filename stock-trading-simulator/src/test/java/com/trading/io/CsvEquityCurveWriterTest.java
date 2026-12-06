package com.trading.io;

import com.trading.simulation.EquityCurveEvent;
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
 * Aggregate equity_curve.csv contract and values.
 */
class CsvEquityCurveWriterTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("equity_curve.csv writes the fixed six columns once")
    void writesFixedColumns() throws IOException {
        Path file = tempDir.resolve("equity_curve_run_test.csv");
        LocalDateTime time = LocalDateTime.of(2026, 1, 2, 3, 4, 5);

        try (CsvEquityCurveWriter writer = new CsvEquityCurveWriter(file)) {
            writer.onEquityCurve(new EquityCurveEvent(10, time, 1_000.0, 500.0, 1_500.0, 20));
            writer.onEquityCurve(new EquityCurveEvent(11, time, 1_010.0, 490.0, 1_500.0, 20));
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));

        assertEquals(3, rows.size());
        assertEquals(CsvSchemas.EQUITY_CURVE, rows.get(0));
        assertEquals(List.of("10", "2026-01-02 03:04:05.000",
                "1000.00", "500.00", "1500.00", "20"), rows.get(1));
    }
}
