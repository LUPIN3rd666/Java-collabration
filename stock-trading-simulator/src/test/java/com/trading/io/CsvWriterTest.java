package com.trading.io;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * RFC 4180 escaping, one-time headers and append behaviour of {@link CsvWriter}.
 */
class CsvWriterTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("a header is written once and append mode does not duplicate it")
    void headerIsWrittenOnce() throws IOException {
        Path file = tempDir.resolve("sample.csv");
        List<String> header = List.of("a", "b");

        try (CsvWriter writer = new CsvWriter(file, header)) {
            writer.writeRow("1", "2");
        }
        try (CsvWriter writer = new CsvWriter(file, true, header)) {
            writer.writeRow("3", "4");
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(3, rows.size());
        assertEquals(header, rows.get(0));
        assertEquals(List.of("1", "2"), rows.get(1));
        assertEquals(List.of("3", "4"), rows.get(2));
    }

    @Test
    @DisplayName("commas, quotes, line breaks and null are escaped losslessly")
    void escapesSpecialCharacters() throws IOException {
        Path file = tempDir.resolve("escaped.csv");
        String value = "a,b \"quoted\"\nsecond line";

        try (CsvWriter writer = new CsvWriter(file, List.of("value"))) {
            writer.writeRow(value);
            writer.writeRow((Object) null);
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(3, rows.size());
        assertEquals(value, rows.get(1).get(0));
        assertEquals("", rows.get(2).get(0));
        assertEquals("", CsvWriter.escape(null));
    }

    @Test
    @DisplayName("append mode refuses a file with a different header")
    void appendRejectsHeaderMismatch() throws IOException {
        Path file = tempDir.resolve("mismatch.csv");
        Files.writeString(file, "a,b\n1,2\n", StandardCharsets.UTF_8);

        assertThrows(IOException.class,
                () -> new CsvWriter(file, true, List.of("a", "c")));
    }

    @Test
    @DisplayName("a row must match the declared column count")
    void rejectsWrongColumnCount() throws IOException {
        Path file = tempDir.resolve("columns.csv");
        try (CsvWriter writer = new CsvWriter(file, List.of("a", "b"))) {
            assertThrows(IllegalArgumentException.class, () -> writer.writeRow("only-one"));
        }
    }

    @Test
    @DisplayName("the v6 contract keeps the old order columns and appends alpha columns")
    void schemaContractIsFrozen() {
        assertEquals(6, CsvSchemas.SCHEMA_VERSION);
        assertEquals(List.of(
                        "time", "event", "orderId", "trader", "symbol", "side",
                        "price", "quantity", "filled", "remaining", "status"),
                CsvSchemas.ORDERS.subList(0, CsvSchemas.ORDERS.size() - 1));
        assertEquals("rationale", CsvSchemas.ORDERS.get(CsvSchemas.ORDERS.size() - 1));
        assertEquals(List.of("tick", "timestamp", "symbol", "lastPrice",
                "totalCash", "totalPositionQty"), CsvSchemas.MARKET_SNAPSHOT);
        assertEquals(List.of("tick", "agent", "exceptionType", "message",
                "consecutiveErrors", "totalErrors", "halted"), CsvSchemas.AGENT_ERRORS);
        assertEquals(List.of("tick", "timestamp", "totalCash", "totalMarketValue",
                "totalEquity", "totalPositionQty"), CsvSchemas.EQUITY_CURVE);
        assertEquals(List.of("rank", "agent", "type", "strategy", "cash", "positionsValue",
                "equity", "returnPercent", "maxDrawdown", "sharpeRatio", "winRate",
                "turnoverRate", "closedTradeCount", "totalErrors", "consecutiveErrors",
                "agentStatus", "benchmarkReturnPercent", "excessReturnPercent",
                "fillCount", "traded"), CsvSchemas.LEADERBOARD);
    }
}
