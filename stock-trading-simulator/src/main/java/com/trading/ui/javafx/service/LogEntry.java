package com.trading.ui.javafx.service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * One GUI log row. Immutable and safe to hand to the FX thread.
 */
public final class LogEntry {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final LocalDateTime timestamp;
    private final LogLevel level;
    private final LogCategory category;
    private final String traceId;
    private final String message;

    public LogEntry(LocalDateTime timestamp, LogLevel level, String traceId, String message) {
        this(timestamp, level, LogCategory.SYSTEM, traceId, message);
    }

    public LogEntry(LocalDateTime timestamp, LogLevel level, LogCategory category,
                    String traceId, String message) {
        this.timestamp = timestamp;
        this.level = level;
        this.category = category == null ? LogCategory.SYSTEM : category;
        this.traceId = traceId == null ? "-" : traceId;
        this.message = message == null ? "" : message;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public LogLevel getLevel() {
        return level;
    }

    public LogCategory getCategory() {
        return category;
    }

    public String getTraceId() {
        return traceId;
    }

    public String getMessage() {
        return message;
    }

    public String format() {
        return String.format(Locale.ROOT, "%s %-5s [%s] [%s] %s",
                timestamp.format(TIME), level, category.getLabel(), traceId, message);
    }

    @Override
    public String toString() {
        return format();
    }
}
