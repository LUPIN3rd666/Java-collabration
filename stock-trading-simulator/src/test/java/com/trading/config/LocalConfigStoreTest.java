package com.trading.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Local secret/override store: keys are persisted only in the gitignored file
 * and always displayed masked.
 */
class LocalConfigStoreTest {

    @TempDir
    Path directory;

    @Test
    @DisplayName("save and read a key without exposing it")
    void savesAndMasksKey() throws Exception {
        Path file = directory.resolve("config.properties");
        LocalConfigStore.save(file, Map.of("llm.api.key", "sk-abcdef123456"));

        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(content.contains("llm.api.key=sk-abcdef123456"));
        assertEquals("sk-****3456", LocalConfigStore.maskedKey("sk-abcdef123456"));
        assertEquals("(未配置)", LocalConfigStore.maskedKey(""));
    }

    @Test
    @DisplayName("multi-line system prompts survive the properties round trip")
    void multiLineValuesAreEscaped() throws Exception {
        Path file = directory.resolve("config.properties");
        String prompt = "line1\nline2\ttabbed";
        LocalConfigStore.save(file, Map.of("llm.system.prompt", prompt));

        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertFalse(content.contains("line1\nline2"), "value must stay on one properties line");
        assertTrue(content.contains("line1\\nline2\\ttabbed"));
    }

    @Test
    @DisplayName("save merges into an existing file")
    void mergesExistingValues() throws Exception {
        Path file = directory.resolve("config.properties");
        LocalConfigStore.save(file, Map.of("llm.model", "deepseek-chat"));
        LocalConfigStore.save(file, Map.of("trader.llm.count", "3"));

        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(content.contains("llm.model=deepseek-chat"));
        assertTrue(content.contains("trader.llm.count=3"));
    }
}
