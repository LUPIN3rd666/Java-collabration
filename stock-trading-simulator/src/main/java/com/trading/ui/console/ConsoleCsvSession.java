package com.trading.ui.console;

import com.trading.engine.MatchingEngine;
import com.trading.io.CsvAgentErrorRecorder;
import com.trading.io.CsvEquityCurveWriter;
import com.trading.io.CsvEventRecorder;
import com.trading.io.CsvMarketSnapshotWriter;
import com.trading.io.CsvOrderRecorder;
import com.trading.io.CsvTradeRecorder;
import com.trading.simulation.SimulationMarket;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * One independent CSV output set: a manual session or a single simulation run.
 *
 * <p>Every simulation run gets its own {@code run_N} directory and its own
 * writers. This keeps tick numbers, trades, orders and equity curves from
 * different runs from being appended into the same files, which was the root
 * cause of the multi-run duplication defect.</p>
 */
final class ConsoleCsvSession implements AutoCloseable {

    private final Path directory;
    private final String runId;
    private final MatchingEngine engine;
    private final SimulationMarket market;

    private final CsvTradeRecorder tradeRecorder;
    private final CsvOrderRecorder orderRecorder;
    private final CsvEventRecorder eventRecorder;
    private final CsvAgentErrorRecorder agentErrorRecorder;
    private final CsvMarketSnapshotWriter marketSnapshotWriter;
    private final CsvEquityCurveWriter equityCurveWriter;

    private boolean attached;
    private boolean closed;

    private ConsoleCsvSession(Path directory,
                              String runId,
                              MatchingEngine engine,
                              SimulationMarket market,
                              CsvTradeRecorder tradeRecorder,
                              CsvOrderRecorder orderRecorder,
                              CsvEventRecorder eventRecorder,
                              CsvAgentErrorRecorder agentErrorRecorder,
                              CsvMarketSnapshotWriter marketSnapshotWriter,
                              CsvEquityCurveWriter equityCurveWriter) {
        this.directory = directory;
        this.runId = runId;
        this.engine = engine;
        this.market = market;
        this.tradeRecorder = tradeRecorder;
        this.orderRecorder = orderRecorder;
        this.eventRecorder = eventRecorder;
        this.agentErrorRecorder = agentErrorRecorder;
        this.marketSnapshotWriter = marketSnapshotWriter;
        this.equityCurveWriter = equityCurveWriter;
    }

    /**
     * Creates all writers for one run/session. On failure, already-opened
     * writers are closed before the exception is rethrown.
     */
    static ConsoleCsvSession open(Path directory,
                                  String runId,
                                  MatchingEngine engine,
                                  SimulationMarket market,
                                  boolean snapshotEnabled) throws IOException {
        Files.createDirectories(directory);

        List<AutoCloseable> opened = new ArrayList<>();
        try {
            CsvTradeRecorder trade = new CsvTradeRecorder(directory.resolve("trades.csv"));
            opened.add(trade);
            CsvOrderRecorder orders = new CsvOrderRecorder(directory.resolve("orders.csv"));
            opened.add(orders);
            CsvEventRecorder events = new CsvEventRecorder(directory.resolve("events.csv"));
            opened.add(events);
            CsvAgentErrorRecorder errors = new CsvAgentErrorRecorder(
                    directory.resolve("agent_errors_" + runId + ".csv"));
            opened.add(errors);
            CsvEquityCurveWriter equity = new CsvEquityCurveWriter(
                    directory.resolve("equity_curve_" + runId + ".csv"));
            opened.add(equity);
            CsvMarketSnapshotWriter snapshots = snapshotEnabled
                    ? new CsvMarketSnapshotWriter(
                    directory.resolve("market_snapshot_" + runId + ".csv"))
                    : null;
            if (snapshots != null) {
                opened.add(snapshots);
            }
            return new ConsoleCsvSession(directory, runId, engine, market,
                    trade, orders, events, errors, snapshots, equity);
        } catch (IOException e) {
            for (AutoCloseable closeable : opened) {
                closeQuietly(closeable);
            }
            throw e;
        }
    }

    void attach() {
        if (attached || closed) {
            return;
        }
        engine.addListener(tradeRecorder);
        engine.addListener(orderRecorder);
        market.addEventListener(eventRecorder);
        attached = true;
    }

    void detach() {
        if (!attached) {
            return;
        }
        engine.removeListener(tradeRecorder);
        engine.removeListener(orderRecorder);
        market.removeEventListener(eventRecorder);
        attached = false;
    }

    Path getDirectory() {
        return directory;
    }

    String getRunId() {
        return runId;
    }

    CsvTradeRecorder getTradeRecorder() {
        return tradeRecorder;
    }

    CsvOrderRecorder getOrderRecorder() {
        return orderRecorder;
    }

    CsvEventRecorder getEventRecorder() {
        return eventRecorder;
    }

    CsvAgentErrorRecorder getAgentErrorRecorder() {
        return agentErrorRecorder;
    }

    CsvMarketSnapshotWriter getMarketSnapshotWriter() {
        return marketSnapshotWriter;
    }

    CsvEquityCurveWriter getEquityCurveWriter() {
        return equityCurveWriter;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        detach();
        closeQuietly(tradeRecorder);
        closeQuietly(orderRecorder);
        closeQuietly(eventRecorder);
        closeQuietly(agentErrorRecorder);
        closeQuietly(marketSnapshotWriter);
        closeQuietly(equityCurveWriter);
    }

    private static void closeQuietly(AutoCloseable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (Exception e) {
            System.err.println("WARNING: cannot close CSV writer: " + e.getMessage());
        }
    }
}
