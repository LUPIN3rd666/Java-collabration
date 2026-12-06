package com.trading.io;

import com.trading.engine.MatchingEngineListener;
import com.trading.engine.OrderRejection;
import com.trading.model.Order;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;

/**
 * Appends accepted, cancelled and rejected orders to {@code orders.csv}.
 *
 * <p>Version 4 keeps the eleven historical columns in place and appends
 * {@code rationale} as the last column. Rejected submissions are persisted with
 * status {@code REJECTED}; they carry no fill and their rationale contains the
 * machine-readable reason plus the human-readable message.</p>
 */
public final class CsvOrderRecorder implements MatchingEngineListener, AutoCloseable {

    private final Path file;
    private final CsvWriter writer;
    private boolean failed;

    public CsvOrderRecorder(Path file) throws IOException {
        this(file, false);
    }

    public CsvOrderRecorder(Path file, boolean append) throws IOException {
        this.file = file;
        this.writer = new CsvWriter(file, append, CsvSchemas.ORDERS);
    }

    public Path getFile() {
        return file;
    }

    @Override
    public synchronized void onOrderAccepted(Order order) {
        write("ACCEPTED", order);
    }

    @Override
    public synchronized void onOrderCancelled(Order order) {
        write("CANCELLED", order);
    }

    @Override
    public synchronized void onOrderRejected(OrderRejection rejection) {
        if (failed) {
            return;
        }
        try {
            writer.writeRow(
                    CsvSupport.timestamp(rejection.getTimestamp()),
                    "REJECTED",
                    rejection.getOrderId(),
                    rejection.getTraderId(),
                    rejection.getSymbol(),
                    rejection.getSide(),
                    CsvSupport.money(rejection.getPrice()),
                    rejection.getQuantity(),
                    0,
                    rejection.getQuantity(),
                    rejection.getStatus(),
                    rejection.getRationale());
            writer.flush();
        } catch (IOException e) {
            fail(e);
        }
    }

    private void write(String event, Order order) {
        if (failed) {
            return;
        }
        try {
            writer.writeRow(
                    CsvSupport.timestamp(LocalDateTime.now()),
                    event,
                    order.getId(),
                    order.getTraderId(),
                    order.getSymbol(),
                    order.getSide(),
                    CsvSupport.money(order.getPrice()),
                    order.getQuantity(),
                    order.getFilledQuantity(),
                    order.getRemainingQuantity(),
                    order.getStatus(),
                    order.getRationale());
            writer.flush();
        } catch (IOException e) {
            fail(e);
        }
    }

    private void fail(IOException e) {
        failed = true;
        System.err.println("WARNING: cannot write order log " + file + ": " + e.getMessage());
    }

    @Override
    public synchronized void close() throws IOException {
        writer.close();
    }
}
