package com.trading.io;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Value formatting shared by the CSV recorders. Escaping and row writing live
 * in {@link CsvWriter}.
 */
final class CsvSupport {

    static final DateTimeFormatter TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private CsvSupport() {
    }

    static String money(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    /**
     * Fee amounts are kept at six decimals so aggregate and per-side columns
     * reconcile exactly. Rounding each column to cents independently used to
     * produce a one-cent mismatch between {@code commission} and
     * {@code buyerCommission + sellerCommission}.
     */
    static String fee(double value) {
        return String.format(Locale.US, "%.6f", value);
    }

    static String timestamp(LocalDateTime time) {
        return time.format(TIMESTAMP_FORMAT);
    }

    /**
     * Truncates a field to a hard maximum length.
     */
    static String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        if (maxLength < 0) {
            throw new IllegalArgumentException("maxLength must be >= 0");
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
