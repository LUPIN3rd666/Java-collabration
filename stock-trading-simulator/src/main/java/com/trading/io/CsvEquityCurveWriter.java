package com.trading.io;

import com.trading.simulation.EquityCurveEvent;
import com.trading.simulation.EquityCurveListener;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Writes the per-tick aggregate equity curve.
 *
 * <p>Schema (fixed order, batch C):</p>
 * <pre>
 * tick,timestamp,totalCash,totalMarketValue,totalEquity,totalPositionQty
 * </pre>
 *
 * <p>The header is written once; values are escaped by {@link CsvWriter} and a
 * write failure is reported once without stopping the simulation.</p>
 */
public final class CsvEquityCurveWriter implements EquityCurveListener, AutoCloseable {

    private final Path file;
    private final CsvWriter writer;
    private boolean failed;

    public CsvEquityCurveWriter(Path file) throws IOException {
        this(file, false);
    }

    public CsvEquityCurveWriter(Path file, boolean append) throws IOException {
        this.file = file;
        this.writer = new CsvWriter(file, append, CsvSchemas.EQUITY_CURVE);
    }

    public Path getFile() {
        return file;
    }

    @Override
    public synchronized void onEquityCurve(EquityCurveEvent event) {
        if (failed) {
            return;
        }
        try {
            writer.writeRow(
                    event.getTick(),
                    CsvSupport.timestamp(event.getTimestamp()),
                    CsvSupport.money(event.getTotalCash()),
                    CsvSupport.money(event.getTotalMarketValue()),
                    CsvSupport.money(event.getTotalEquity()),
                    event.getTotalPositionQty());
            writer.flush();
        } catch (IOException e) {
            failed = true;
            System.err.println("WARNING: cannot write equity curve " + file
                    + ": " + e.getMessage());
        }
    }

    @Override
    public synchronized void close() throws IOException {
        writer.close();
    }
}
