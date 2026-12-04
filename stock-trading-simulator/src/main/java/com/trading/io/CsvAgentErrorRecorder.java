package com.trading.io;

import com.trading.simulation.AgentErrorEvent;
import com.trading.simulation.AgentErrorListener;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Writes strategy failures to {@code agent_errors.csv}.
 *
 * <p>Schema (v4 contract extension, fixed order):</p>
 * <pre>
 * tick,agent,exceptionType,message,consecutiveErrors,totalErrors,halted
 * </pre>
 *
 * <p>{@code message} is truncated to 300 characters. The writer uses
 * {@link CsvWriter}, so commas, quotes and line breaks in the exception message
 * are escaped correctly.</p>
 */
public final class CsvAgentErrorRecorder implements AgentErrorListener, AutoCloseable {

    /** Maximum length of the persisted message column. */
    public static final int MAX_MESSAGE_LENGTH = 300;

    private final Path file;
    private final CsvWriter writer;
    private boolean failed;

    public CsvAgentErrorRecorder(Path file) throws IOException {
        this(file, false);
    }

    public CsvAgentErrorRecorder(Path file, boolean append) throws IOException {
        this.file = file;
        this.writer = new CsvWriter(file, append, CsvSchemas.AGENT_ERRORS);
    }

    public Path getFile() {
        return file;
    }

    @Override
    public synchronized void onAgentError(AgentErrorEvent event) {
        if (failed) {
            return;
        }
        try {
            writer.writeRow(
                    event.getTick(),
                    event.getAgentId(),
                    event.getExceptionType(),
                    CsvSupport.truncate(event.getMessage(), MAX_MESSAGE_LENGTH),
                    event.getConsecutiveErrors(),
                    event.getTotalErrors(),
                    event.isHalted());
            writer.flush();
        } catch (IOException e) {
            failed = true;
            System.err.println("WARNING: cannot write agent error log " + file
                    + ": " + e.getMessage());
        }
    }

    @Override
    public synchronized void close() throws IOException {
        writer.close();
    }
}
