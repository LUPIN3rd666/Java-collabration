package com.trading.io;

import com.trading.event.MarketEvent;
import com.trading.event.MarketEventType;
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
 * Event logs keep only the key fields plus requested/applied shock magnitudes.
 */
class CsvEventRecorderTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("events.csv stores tick, type, symbol, requested and applied percent")    void eventLogHasRequestedAndAppliedFields() throws IOException {
        Path file = tempDir.resolve("events.csv");
        try (CsvEventRecorder recorder = new CsvEventRecorder(file)) {
            recorder.onEvent(new MarketEvent(5, MarketEventType.BLACK_SWAN, "AAPL", -20.0, -10.0));
            recorder.onEvent(new MarketEvent(6, MarketEventType.MACRO_SHOCK, "GOOGL", 2.0, 2.0));
        }

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(3, lines.size());
        assertEquals("tick,eventType,symbol,changePercent,appliedPercent", lines.get(0));
        assertEquals(5, lines.get(1).split(",").length);
        assertEquals("5,BLACK_SWAN,AAPL,-20.0000,-10.0000", lines.get(1));
        assertEquals("6,MACRO_SHOCK,GOOGL,2.0000,2.0000", lines.get(2));
    }
}
