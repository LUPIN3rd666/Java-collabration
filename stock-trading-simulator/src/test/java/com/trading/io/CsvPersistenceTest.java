package com.trading.io;

import com.trading.engine.MatchingEngine;
import com.trading.engine.TradingException;
import com.trading.model.FeeSchedule;
import com.trading.model.Rationale;
import com.trading.model.Side;
import com.trading.simulation.Agent;
import com.trading.simulation.LeaderboardRow;
import com.trading.model.AgentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CSV persistence must produce a stable, readable format.
 */
class CsvPersistenceTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("every execution becomes one CSV row")
    void tradeLogHasHeaderAndRows() throws IOException {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("buyer", 10_000);
        engine.addAccount("seller", 10_000);
        engine.endowShares("seller", "AAPL", 100, 100.0);

        Path file = tempDir.resolve("trades.csv");
        try (CsvTradeRecorder recorder = new CsvTradeRecorder(file)) {
            engine.addListener(recorder);
            engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
            engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 100);
        }

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(2, lines.size());
        assertEquals("sequence,tradeId,time,symbol,price,quantity,notional,commission,"
                + "stampTax,transferFee,buyer,seller,buyOrderId,sellOrderId,"
                + "buyerCommission,sellerCommission,buyerTransferFee,"
                + "sellerTransferFee,sellerStampTax",
                lines.get(0));

        String[] columns = lines.get(1).split(",");
        assertEquals("AAPL", columns[3]);
        assertEquals("100.00", columns[4]);
        assertEquals("100", columns[5]);
        assertEquals("10000.00", columns[6]);
        assertEquals("0.000000", columns[7]);
        assertEquals("0.000000", columns[8]);
        assertEquals("0.000000", columns[9]);
        assertEquals("buyer", columns[10]);
        assertEquals("seller", columns[11]);
        assertEquals("0.000000", columns[14]);
        assertEquals("0.000000", columns[15]);
        assertEquals("0.000000", columns[16]);
        assertEquals("0.000000", columns[17]);
        assertEquals("0.000000", columns[18]);
    }

    @Test
    @DisplayName("commission, stamp tax and transfer fee are persisted")
    void tradeLogContainsFees() throws IOException {
        FeeSchedule fees = new FeeSchedule(0.0003, 0.0005, 0.00001);
        MatchingEngine engine = new MatchingEngine(
                Map.of("AAPL", 100.0), Set.of(), fees);
        engine.addAccount("buyer", 20_000);
        engine.addAccount("seller", 20_000);
        engine.endowShares("seller", "AAPL", 100, 100.0);

        Path file = tempDir.resolve("trades-with-fees.csv");
        try (CsvTradeRecorder recorder = new CsvTradeRecorder(file)) {
            engine.addListener(recorder);
            engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
            engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 100);
        }

        String[] columns = Files.readAllLines(file, StandardCharsets.UTF_8).get(1).split(",");
        assertEquals("6.000000", columns[7]);
        assertEquals("5.000000", columns[8]);
        assertEquals("0.200000", columns[9]);
        assertEquals("3.000000", columns[14]);
        assertEquals("3.000000", columns[15]);
        assertEquals("0.100000", columns[16]);
        assertEquals("0.100000", columns[17]);
        assertEquals("5.000000", columns[18]);
    }

    @Test
    @DisplayName("accepted and cancelled orders are logged")
    void orderLogRecordsLifecycle() throws IOException {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("buyer", 10_000);

        Path file = tempDir.resolve("orders.csv");
        try (CsvOrderRecorder recorder = new CsvOrderRecorder(file)) {
            engine.addListener(recorder);
            var order = engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
            engine.cancelOrder(order.getId(), "buyer");
        }

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(3, lines.size());
        assertEquals(String.join(",", CsvSchemas.ORDERS), lines.get(0));
        assertTrue(lines.get(1).contains("ACCEPTED"));
        assertTrue(lines.get(2).contains("CANCELLED"));
        assertTrue(lines.get(2).contains("CANCELLED") && lines.get(2).contains("AAPL"));

        List<List<String>> rows = CsvTestSupport.parse(lines.get(1) + "\n");
        assertEquals(CsvSchemas.ORDERS.size(), rows.get(0).size());
        assertEquals(CsvSchemas.ORDERS.size() - 1, 11);
        assertTrue(rows.get(0).get(11).contains("trader=buyer"), rows.get(0).get(11));
    }

    @Test
    @DisplayName("a rejected submission is persisted with status REJECTED and its reason")
    void rejectedOrderIsPersisted() throws IOException {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("buyer", 1_000.0);

        Path file = tempDir.resolve("orders-rejected.csv");
        try (CsvOrderRecorder recorder = new CsvOrderRecorder(file)) {
            engine.addListener(recorder);
            assertThrows(TradingException.class,
                    () -> engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100));
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(2, rows.size());
        List<String> rejected = rows.get(1);
        assertEquals(CsvSchemas.ORDERS.size(), rejected.size());
        assertEquals("REJECTED", rejected.get(1));
        assertEquals("REJECTED", rejected.get(10));
        assertEquals("0", rejected.get(8));
        assertEquals("100", rejected.get(9));
        assertTrue(rejected.get(11).contains("reason=INSUFFICIENT_CASH"), rejected.get(11));
        assertTrue(rejected.get(11).contains("status=REJECTED"), rejected.get(11));
    }

    @Test
    @DisplayName("a rationale containing a comma and a line break round-trips through orders.csv")
    void rationaleWithCommaAndNewlineRoundTrips() throws IOException {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("buyer", 100_000.0);

        String rationale = "source=test;detail=hello, world\nsecond line";
        Path file = tempDir.resolve("orders-rationale.csv");
        try (CsvOrderRecorder recorder = new CsvOrderRecorder(file)) {
            engine.addListener(recorder);
            engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100, rationale);
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(2, rows.size());
        assertEquals(rationale, rows.get(1).get(11));
    }

    @Test
    @DisplayName("an overlong rationale is truncated to 500 characters on disk")
    void overlongRationaleIsTruncatedOnDisk() throws IOException {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("buyer", 100_000.0);

        String rationale = "source=test;detail=hello, world\n" + "x".repeat(600);
        Path file = tempDir.resolve("orders-truncated.csv");
        try (CsvOrderRecorder recorder = new CsvOrderRecorder(file)) {
            engine.addListener(recorder);
            engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100, rationale);
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(2, rows.size());
        String stored = rows.get(1).get(11);
        assertEquals(Rationale.MAX_LENGTH, stored.length());
        assertTrue(stored.startsWith("source=test;detail=hello, world\n"), stored);
    }

    @Test
    @DisplayName("the leaderboard report can be written")
    void leaderboardReportIsWritten() throws IOException {
        List<LeaderboardRow> rows = List.of(
                new LeaderboardRow(1, "AI_1", AgentType.AI, "momentum",
                        51_000.00, 20_000.00, 51_000.00, 2.0,
                        0.12, 1.5, 0.6, 0.8, 4, 2, 1, Agent.Status.HALTED),
                new LeaderboardRow(2, "Human_1", AgentType.HUMAN, "random",
                        99_000.00, 80_000.00, 99_000.00, -1.0));

        Path file = CsvReportWriter.writeLeaderboard(tempDir, rows);

        List<List<String>> parsed = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(3, parsed.size());
        assertEquals(CsvSchemas.LEADERBOARD, parsed.get(0));
        assertEquals("1", parsed.get(1).get(0));
        assertEquals("0.1200", parsed.get(1).get(8));
        assertEquals("1.5000", parsed.get(1).get(9));
        assertEquals("0.6000", parsed.get(1).get(10));
        assertEquals("0.8000", parsed.get(1).get(11));
        assertEquals("4", parsed.get(1).get(12));
        assertEquals("2", parsed.get(1).get(13));
        assertEquals("1", parsed.get(1).get(14));
        assertEquals("HALTED", parsed.get(1).get(15));
        assertEquals("NORMAL", parsed.get(2).get(15));
    }
}
