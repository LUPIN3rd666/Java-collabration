package com.trading.ui.javafx.service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Thread-safe GUI log sink.
 *
 * <p>Background threads only append to a lock-free queue. The FX refresh timer
 * drains it at most every 200 ms, which is the required UI throttle.</p>
 */
public final class UiLogService {

    public static final int MAX_HISTORY = 2000;

    private final ConcurrentLinkedQueue<LogEntry> pending = new ConcurrentLinkedQueue<>();
    private final List<LogEntry> history = new ArrayList<>();
    private volatile String traceId = "-";

    public void setTraceId(String traceId) {
        this.traceId = traceId == null ? "-" : traceId;
    }

    public String getTraceId() {
        return traceId;
    }

    public void info(String message) {
        log(LogCategory.SYSTEM, LogLevel.INFO, message);
    }

    public void info(LogCategory category, String message) {
        log(category, LogLevel.INFO, message);
    }

    public void warn(String message) {
        log(LogCategory.ERROR, LogLevel.WARN, message);
    }

    public void warn(LogCategory category, String message) {
        log(category, LogLevel.WARN, message);
    }

    public void error(String message) {
        log(LogCategory.ERROR, LogLevel.ERROR, message);
    }

    public void error(LogCategory category, String message) {
        log(category, LogLevel.ERROR, message);
    }

    public void error(String message, Throwable throwable) {
        log(LogCategory.ERROR, LogLevel.ERROR, withThrowable(message, throwable));
    }

    public void error(LogCategory category, String message, Throwable throwable) {
        log(category, LogLevel.ERROR, withThrowable(message, throwable));
    }

    private static String withThrowable(String message, Throwable throwable) {
        String suffix = throwable == null ? "" : ": " + throwable.getClass().getSimpleName()
                + ": " + (throwable.getMessage() == null ? "" : throwable.getMessage());
        return message + suffix;
    }

    public void log(LogLevel level, String message) {
        log(LogCategory.SYSTEM, level, message);
    }

    public void log(LogCategory category, LogLevel level, String message) {
        pending.add(new LogEntry(LocalDateTime.now(), level, category, traceId, message));
    }

    /**
     * @return entries appended since the previous drain; also appends them to
     *         the bounded history
     */
    public List<LogEntry> drain() {
        List<LogEntry> drained = new ArrayList<>();
        LogEntry entry;
        while ((entry = pending.poll()) != null) {
            drained.add(entry);
        }
        synchronized (history) {
            history.addAll(drained);
            while (history.size() > MAX_HISTORY) {
                history.remove(0);
            }
        }
        return drained;
    }

    public List<LogEntry> historySnapshot() {
        synchronized (history) {
            return List.copyOf(history);
        }
    }

    public void clear() {
        pending.clear();
        synchronized (history) {
            history.clear();
        }
    }

    /**
     * Writes the given rows as UTF-8 text.
     */
    public static Path export(Path file, List<LogEntry> entries) throws IOException {
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            for (LogEntry entry : entries) {
                writer.write(entry.format());
                writer.newLine();
            }
        }
        return file;
    }
}
