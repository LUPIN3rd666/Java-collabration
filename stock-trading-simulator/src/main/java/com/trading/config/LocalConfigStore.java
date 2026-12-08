package com.trading.config;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Reads and writes the gitignored local {@code config.properties} overlay.
 *
 * <p>The tracked template lives in {@code src/main/resources}; this file in the
 * working directory holds machine-specific values such as the LLM API key and
 * UI-selected trader counts. It is loaded once by {@link ConfigLoader} at
 * start-up and is intentionally excluded from version control.</p>
 *
 * <p>Secrets are never written to logs. Callers should display
 * {@link #maskedKey(String)} instead of the raw value.</p>
 */
public final class LocalConfigStore {

    public static final Path DEFAULT_FILE = Path.of("config.properties");

    private LocalConfigStore() {
    }

    /**
     * Saves or updates one key in the local overlay.
     */
    public static synchronized void save(Path file, Map<String, String> values) {
        Properties properties = read(file);
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (entry.getValue() == null) {
                properties.remove(entry.getKey());
            } else {
                properties.setProperty(entry.getKey(), entry.getValue());
            }
        }
        write(file, properties);
    }

    /**
     * Persists the API key. A blank value leaves the existing key untouched.
     */
    public static synchronized void saveApiKey(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            return;
        }
        save(DEFAULT_FILE, Map.of("llm.api.key", apiKey.trim()));
    }

    /**
     * @return the stored key, or an empty string
     */
    public static synchronized String readApiKey() {
        return read(DEFAULT_FILE).getProperty("llm.api.key", "").trim();
    }

    /**
     * @param key raw key
     * @return masked value, for example {@code sk-****abcd}
     */
    public static String maskedKey(String key) {
        if (key == null || key.isBlank()) {
            return "(未配置)";
        }
        if (key.length() <= 8) {
            return "****";
        }
        return key.substring(0, 3) + "****" + key.substring(key.length() - 4);
    }

    private static Properties read(Path file) {
        Properties properties = new Properties();
        if (file == null || !Files.isRegularFile(file)) {
            return properties;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            StringBuilder text = new StringBuilder();
            char[] buffer = new char[4096];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                text.append(buffer, 0, read);
            }
            String content = text.toString();
            if (!content.isEmpty() && content.charAt(0) == '\uFEFF') {
                content = content.substring(1);
            }
            properties.load(new StringReader(content));
        } catch (IOException e) {
            throw new ConfigException("Cannot read local configuration " + file, e);
        }
        return properties;
    }

    private static void write(Path file, Properties properties) {
        if (file.getParent() != null) {
            try {
                Files.createDirectories(file.getParent());
            } catch (IOException e) {
                throw new ConfigException("Cannot create directory for " + file, e);
            }
        }
        Map<String, String> sorted = new LinkedHashMap<>();
        properties.stringPropertyNames().stream().sorted()
                .forEach(name -> sorted.put(name, properties.getProperty(name)));
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            writer.write("# Local overrides read at start-up. Gitignored: do not commit secrets.\n");
            for (Map.Entry<String, String> entry : sorted.entrySet()) {
                writer.write(entry.getKey() + "=" + escape(entry.getValue()) + "\n");
            }
        } catch (IOException e) {
            throw new ConfigException("Cannot write local configuration " + file, e);
        }
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
                .replace("\t", "\\t");
    }
}
