package com.trading.io;

import com.trading.simulation.MarketSnapshotEvent;
import com.trading.simulation.MarketSnapshotListener;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Writes the periodic market snapshot to {@code market_snapshot.csv}.
 *
 * <p>Schema (fixed order):</p>
 * <pre>
 * tick,timestamp,symbol,lastPrice,totalCash,totalPositionQty
 * </pre>
 *
 * <p>The writer uses {@link CsvWriter}, so the header is written once and
 * values are escaped correctly. A write failure is reported once and then
 * ignored so market simulation can continue.</p>
 */
public final class CsvMarketSnapshotWriter implements MarketSnapshotListener, AutoCloseable {

    private final Path file;
    private final CsvWriter writer;
    private boolean failed;

    public CsvMarketSnapshotWriter(Path file) throws IOException {
        this(file, false);
    }

    public CsvMarketSnapshotWriter(Path file, boolean append) throws IOException {
        this.file = file;
        this.writer = new CsvWriter(file, append, CsvSchemas.MARKET_SNAPSHOT);
    }

    public Path getFile() {
        return file;
    }

    @Override
    public synchronized void onSnapshot(MarketSnapshotEvent snapshot) {
        if (failed) {
            return;
        }
        try {
            writer.writeRow(
                    snapshot.getTick(),
                    CsvSupport.timestamp(snapshot.getTimestamp()),
                    snapshot.getSymbol(),
                    CsvSupport.money(snapshot.getLastPrice()),
                    CsvSupport.money(snapshot.getTotalCash()),
                    snapshot.getTotalPositionQty());
            writer.flush();
        } catch (IOException e) {
            failed = true;
            System.err.println("WARNING: cannot write market snapshot " + file
                    + ": " + e.getMessage());
        }
    }

    @Override
    public synchronized void close() throws IOException {
        writer.close();
    }
}
