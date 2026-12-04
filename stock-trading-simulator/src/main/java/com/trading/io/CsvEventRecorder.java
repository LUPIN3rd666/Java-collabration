package com.trading.io;

import com.trading.event.MarketEvent;
import com.trading.event.MarketEventListener;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Writes exogenous events to a minimal CSV.
 *
 * <p>Each row stores the tick, event type, affected symbol, requested shock
 * magnitude ({@code changePercent}, retained for compatibility) and the actual
 * applied magnitude after daily-limit clamping ({@code appliedPercent}). No
 * order-book or market snapshot is appended, keeping later reads cheap.</p>
 */
public final class CsvEventRecorder implements MarketEventListener, AutoCloseable {

    private final Path file;
    private final CsvWriter writer;
    private boolean failed;

    public CsvEventRecorder(Path file) throws IOException {
        this(file, false);
    }

    public CsvEventRecorder(Path file, boolean append) throws IOException {
        this.file = file;
        this.writer = new CsvWriter(file, append, CsvSchemas.EVENTS);
    }

    public Path getFile() {
        return file;
    }

    @Override
    public synchronized void onEvent(MarketEvent event) {
        if (failed) {
            return;
        }
        try {
            writer.writeRow(
                    event.getTick(),
                    event.getType().name(),
                    event.getSymbol(),
                    String.format(Locale.US, "%.4f", event.getRequestedPercent()),
                    String.format(Locale.US, "%.4f", event.getAppliedPercent()));
            writer.flush();
        } catch (IOException e) {
            failed = true;
            System.err.println("WARNING: cannot write event log " + file + ": " + e.getMessage());
        }
    }

    @Override
    public synchronized void close() throws IOException {
        writer.close();
    }
}
