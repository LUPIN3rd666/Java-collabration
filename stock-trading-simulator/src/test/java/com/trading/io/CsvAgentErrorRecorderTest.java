package com.trading.io;

import com.trading.simulation.AgentErrorEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Schema, truncation and append behaviour of {@code agent_errors.csv}.
 */
class CsvAgentErrorRecorderTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("agent_errors.csv has the fixed v5 extension columns and truncates messages")
    void writesHeaderAndTruncatesMessage() throws IOException {
        Path file = tempDir.resolve("agent_errors_run_test.csv");
        String longMessage = "x".repeat(400);

        try (CsvAgentErrorRecorder recorder = new CsvAgentErrorRecorder(file)) {
            recorder.onAgentError(new AgentErrorEvent(
                    3, "AI_1", "IllegalStateException", longMessage, 1, 1, false));
            recorder.onAgentError(new AgentErrorEvent(
                    4, "AI_2", "RuntimeException", "bad, value\nline two", 2, 3, true));
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));

        assertEquals(3, rows.size());
        assertEquals(CsvSchemas.AGENT_ERRORS, rows.get(0));
        assertEquals("3", rows.get(1).get(0));
        assertEquals("AI_1", rows.get(1).get(1));
        assertEquals("IllegalStateException", rows.get(1).get(2));
        assertEquals(300, rows.get(1).get(3).length());
        assertEquals("1", rows.get(1).get(4));
        assertEquals("1", rows.get(1).get(5));
        assertEquals("false", rows.get(1).get(6));

        assertEquals("bad, value\nline two", rows.get(2).get(3));
        assertEquals("true", rows.get(2).get(6));
    }

    @Test
    @DisplayName("reopening in append mode does not write a second header")
    void appendKeepsOneHeader() throws IOException {
        Path file = tempDir.resolve("agent_errors_append.csv");
        try (CsvAgentErrorRecorder recorder = new CsvAgentErrorRecorder(file)) {
            recorder.onAgentError(new AgentErrorEvent(
                    1, "A", "E", "first", 1, 1, false));
        }
        try (CsvAgentErrorRecorder recorder = new CsvAgentErrorRecorder(file, true)) {
            recorder.onAgentError(new AgentErrorEvent(
                    2, "A", "E", "second", 2, 2, false));
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(3, rows.size());
        assertEquals(CsvSchemas.AGENT_ERRORS, rows.get(0));
        assertEquals("first", rows.get(1).get(3));
        assertEquals("second", rows.get(2).get(3));
    }
}
