package com.trading.io;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Objects;

/**
 * Small, dependency-free CSV writer shared by every recorder.
 *
 * <p>It handles the four RFC 4180 cases that matter for the simulator:
 * commas, double quotes, line breaks and {@code null} values. A value is quoted
 * only when needed, and embedded quotes are doubled.</p>
 *
 * <p>Append mode never writes a second header: the constructor checks whether
 * the target already has content, and validates the existing header before a
 * single row is appended. A schema mismatch fails loudly instead of producing a
 * silently corrupted file.</p>
 *
 * <p>Instances are thread-safe. Callers decide when to flush; the recorders
 * flush after each row so a crash loses at most the in-flight row.</p>
 */
public final class CsvWriter implements AutoCloseable {

    private final Path file;
    private final int columnCount;
    private final BufferedWriter writer;
    private boolean closed;

    /**
     * Creates a writer that truncates the target and writes the header.
     */
    public CsvWriter(Path file, List<String> header) throws IOException {
        this(file, false, header);
    }

    /**
     * @param file   target CSV file
     * @param append {@code true} to append, {@code false} to truncate
     * @param header expected column names, in order
     * @throws IOException           when the file cannot be opened or an
     *                               existing header does not match
     * @throws IllegalArgumentException when the header is empty
     */
    public CsvWriter(Path file, boolean append, List<String> header) throws IOException {
        this.file = Objects.requireNonNull(file, "file");
        Objects.requireNonNull(header, "header");
        if (header.isEmpty()) {
            throw new IllegalArgumentException("CSV header must not be empty");
        }
        this.columnCount = header.size();

        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }

        boolean hasContent = append && Files.exists(file) && Files.size(file) > 0;
        if (hasContent) {
            validateHeader(file, header);
        }

        this.writer = hasContent
                ? Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                        StandardOpenOption.APPEND)
                : Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                        StandardOpenOption.TRUNCATE_EXISTING);

        if (!hasContent) {
            writeRow(header.toArray());
            flush();
        }
    }

    public Path getFile() {
        return file;
    }

    public int getColumnCount() {
        return columnCount;
    }

    /**
     * Appends one row.
     *
     * @param values one value per column; {@code null} becomes an empty field
     * @throws IllegalArgumentException when the column count does not match
     * @throws IOException              when the underlying write fails
     */
    public synchronized void writeRow(Object... values) throws IOException {
        if (values.length != columnCount) {
            throw new IllegalArgumentException("Expected " + columnCount
                    + " columns but got " + values.length + " for " + file);
        }
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                writer.write(',');
            }
            writer.write(escape(values[i] == null ? null : values[i].toString()));
        }
        writer.newLine();
    }

    public synchronized void flush() throws IOException {
        writer.flush();
    }

    @Override
    public synchronized void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        writer.close();
    }

    /**
     * Escapes a single field according to RFC 4180.
     *
     * @param value raw value, may be {@code null}
     * @return the field ready to be written between commas
     */
    public static String escape(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        boolean needsQuotes = value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0
                || value.charAt(0) == ' '
                || value.charAt(value.length() - 1) == ' ';
        if (!needsQuotes) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    /**
     * Reads only the first line of an existing file and compares it with the
     * expected header. This is the single read performed in append mode.
     */
    private static void validateHeader(Path file, List<String> expected) throws IOException {
        String actual;
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            actual = reader.readLine();
        }
        if (actual == null) {
            return;
        }
        if (!actual.isEmpty() && actual.charAt(0) == '\uFEFF') {
            actual = actual.substring(1);
        }
        String expectedLine = joinHeader(expected);
        if (!expectedLine.equals(actual)) {
            throw new IOException("CSV schema mismatch in " + file
                    + ": expected header [" + expectedLine + "] but found [" + actual + "]");
        }
    }

    private static String joinHeader(List<String> header) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < header.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(escape(header.get(i)));
        }
        return builder.toString();
    }
}
