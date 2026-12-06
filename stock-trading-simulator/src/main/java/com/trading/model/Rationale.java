package com.trading.model;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Structured, append-only rationale strings of the form
 * {@code key=value;key=value}.
 *
 * <p>Commas and line breaks are deliberately left untouched so that the CSV
 * layer can quote them; only the separators that would break the key/value
 * grammar ({@code \}, {@code ;}, {@code =}) are backslash-escaped. Newlines
 * therefore survive a CSV round-trip unchanged.</p>
 *
 * <p>Every value is truncated to {@link #MAX_LENGTH} characters. Truncation is
 * a hard cut; callers that need a complete key should put it first.</p>
 */
public final class Rationale {

    /** Maximum persisted length of a rationale field. */
    public static final int MAX_LENGTH = 500;

    private Rationale() {
    }

    /**
     * Formats attributes in insertion order.
     */
    public static String format(Map<String, String> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(';');
            }
            builder.append(escape(entry.getKey()))
                    .append('=')
                    .append(escape(entry.getValue() == null ? "" : entry.getValue()));
        }
        return truncate(builder.toString());
    }

    /**
     * Appends attributes to an already formatted rationale.
     *
     * <p>When the result would exceed {@link #MAX_LENGTH}, the base is shortened
     * first so that the appended attributes (for example a rejection reason)
     * are never cut off.</p>
     */
    public static String append(String base, Map<String, String> extra) {
        String suffix = format(extra);
        if (base == null || base.isBlank()) {
            return suffix;
        }
        if (suffix.isEmpty()) {
            return truncate(base);
        }
        int maxBaseLength = MAX_LENGTH - suffix.length() - 1;
        if (maxBaseLength <= 0) {
            return truncate(suffix);
        }
        String trimmedBase = base.length() <= maxBaseLength
                ? base
                : base.substring(0, maxBaseLength);
        return trimmedBase + ';' + suffix;
    }

    /**
     * Parses a rationale back into a map. Used by tests and by future audit
     * tooling; a malformed segment without {@code =} is ignored.
     */
    public static Map<String, String> parse(String rationale) {
        Map<String, String> attributes = new LinkedHashMap<>();
        if (rationale == null || rationale.isEmpty()) {
            return attributes;
        }
        StringBuilder current = new StringBuilder();
        boolean escaped = false;
        java.util.List<String> segments = new java.util.ArrayList<>();
        for (int i = 0; i < rationale.length(); i++) {
            char c = rationale.charAt(i);
            if (escaped) {
                current.append(c);
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == ';') {
                segments.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        if (escaped) {
            current.append('\\');
        }
        segments.add(current.toString());

        for (String segment : segments) {
            int separator = indexOfUnescapedEquals(segment);
            if (separator < 0) {
                continue;
            }
            String key = segment.substring(0, separator);
            String value = segment.substring(separator + 1);
            attributes.put(key, value);
        }
        return attributes;
    }

    /**
     * @return the value at or below {@link #MAX_LENGTH}
     */
    public static String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= MAX_LENGTH ? value : value.substring(0, MAX_LENGTH);
    }

    private static String escape(String value) {
        StringBuilder builder = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || c == ';' || c == '=') {
                builder.append('\\');
            }
            builder.append(c);
        }
        return builder.toString();
    }

    private static int indexOfUnescapedEquals(String segment) {
        boolean escaped = false;
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (escaped) {
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '=') {
                return i;
            }
        }
        return -1;
    }
}
