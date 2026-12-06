package com.trading.io;

import com.trading.simulation.LeaderboardRow;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Writes the end-of-session report.
 */
public final class CsvReportWriter {

    private CsvReportWriter() {
    }

    /**
     * Writes the ranking to {@code leaderboard.csv}.
     *
     * @return the written file
     */
    public static Path writeLeaderboard(Path directory, List<LeaderboardRow> rows) throws IOException {
        Files.createDirectories(directory);
        Path file = directory.resolve("leaderboard.csv");

        try (CsvWriter writer = new CsvWriter(file, false, CsvSchemas.LEADERBOARD)) {
            for (LeaderboardRow row : rows) {
                writer.writeRow(
                        row.getRank(),
                        row.getAgentId(),
                        row.getAgentType(),
                        row.getStrategyName(),
                        CsvSupport.money(row.getCash()),
                        CsvSupport.money(row.getMarketValue()),
                        CsvSupport.money(row.getEquity()),
                        String.format(Locale.US, "%.4f", row.getReturnPercent()),
                        String.format(Locale.US, "%.4f", row.getMaxDrawdown()),
                        String.format(Locale.US, "%.4f", row.getSharpeRatio()),
                        String.format(Locale.US, "%.4f", row.getWinRate()),
                        String.format(Locale.US, "%.4f", row.getTurnoverRate()),
                        row.getClosedTradeCount(),
                        row.getTotalErrors(),
                        row.getConsecutiveErrors(),
                        row.getAgentStatus(),
                        String.format(Locale.US, "%.4f", row.getBenchmarkReturnPercent()),
                        String.format(Locale.US, "%.4f", row.getExcessReturnPercent()),
                        row.getFillCount(),
                        row.isTraded());
            }
        }
        return file;
    }
}
