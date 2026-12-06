package com.trading.io;

import com.trading.engine.MatchingEngineListener;
import com.trading.model.Trade;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Appends every execution to {@code trades.csv}.
 *
 * <p>The recorder is a {@link MatchingEngineListener}. A logging failure must
 * never break trading, so I/O errors are reported once on stderr and then
 * ignored; the simulation keeps running.</p>
 */
public final class CsvTradeRecorder implements MatchingEngineListener, AutoCloseable {

    private final Path file;
    private final CsvWriter writer;
    private boolean failed;

    public CsvTradeRecorder(Path file) throws IOException {
        this(file, false);
    }

    public CsvTradeRecorder(Path file, boolean append) throws IOException {
        this.file = file;
        this.writer = new CsvWriter(file, append, CsvSchemas.TRADES);
    }

    public Path getFile() {
        return file;
    }

    @Override
    public synchronized void onTrade(Trade trade) {
        if (failed) {
            return;
        }
        try {
            writer.writeRow(
                    trade.getSequence(),
                    trade.getId(),
                    CsvSupport.timestamp(trade.getTimestamp()),
                    trade.getSymbol(),
                    CsvSupport.money(trade.getPrice()),
                    trade.getQuantity(),
                    CsvSupport.money(trade.getNotional()),
                    CsvSupport.fee(trade.getCommission()),
                    CsvSupport.fee(trade.getStampTax()),
                    CsvSupport.fee(trade.getTransferFee()),
                    trade.getBuyerId(),
                    trade.getSellerId(),
                    trade.getBuyOrderId(),
                    trade.getSellOrderId(),
                    CsvSupport.fee(trade.getBuyerCommission()),
                    CsvSupport.fee(trade.getSellerCommission()),
                    CsvSupport.fee(trade.getBuyerTransferFee()),
                    CsvSupport.fee(trade.getSellerTransferFee()),
                    CsvSupport.fee(trade.getSellerStampTax()));
            writer.flush();
        } catch (IOException e) {
            failed = true;
            System.err.println("WARNING: cannot write trade log " + file + ": " + e.getMessage());
        }
    }

    @Override
    public synchronized void close() throws IOException {
        writer.close();
    }
}
