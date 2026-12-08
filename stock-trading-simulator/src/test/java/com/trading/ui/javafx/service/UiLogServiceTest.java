package com.trading.ui.javafx.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * GUI log queue and UTF-8 export.
 */
class UiLogServiceTest {

    @Test
    @DisplayName("drain returns only new entries and keeps a bounded history")
    void drainAndHistory() {
        UiLogService service = new UiLogService();
        service.setTraceId("RUN-TEST");
        service.info("hello");
        service.warn("careful");

        List<LogEntry> first = service.drain();
        assertEquals(2, first.size());
        assertEquals(LogLevel.INFO, first.get(0).getLevel());
        assertEquals("RUN-TEST", first.get(0).getTraceId());
        assertTrue(service.drain().isEmpty());
        assertEquals(2, service.historySnapshot().size());
    }

    @Test
    @DisplayName("log rows keep a category for the GUI filter")
    void categoryFilterData() {
        UiLogService service = new UiLogService();
        service.info(LogCategory.MARKET, "market moved");
        service.warn(LogCategory.TRADE, "order rejected");

        List<LogEntry> entries = service.drain();

        assertEquals(LogCategory.MARKET, entries.get(0).getCategory());
        assertEquals(LogCategory.TRADE, entries.get(1).getCategory());
        assertTrue(entries.get(0).format().contains("行情"));
        assertTrue(entries.get(1).format().contains("交易委托"));
    }

    @Test
    @DisplayName("log rows export as UTF-8 text")
    void export(@TempDir Path directory) throws Exception {
        UiLogService service = new UiLogService();
        service.setTraceId("RUN-EXPORT");
        service.error("boom");
        List<LogEntry> entries = service.drain();

        Path file = directory.resolve("gui.log");
        UiLogService.export(file, entries);

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("ERROR"));
        assertTrue(lines.get(0).contains("boom"));
    }
}
