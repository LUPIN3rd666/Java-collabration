package com.trading.llm;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.util.Locale;

/**
 * Strict parser for the LLM action protocol.
 *
 * <pre>
 * WAIT  : {"action":"WAIT"}
 * BUY   : {"action":"BUY","price":175.50,"quantity":100,"reason":"..."}
 * SELL  : {"action":"SELL","price":175.50,"quantity":100,"reason":"..."}
 * CANCEL: {"action":"CANCEL","orderId":"12","reason":"..."}
 * </pre>
 *
 * <p>Markdown fences are tolerated because many models wrap JSON in
 * {@code ```json}; any other surrounding prose is rejected. Missing or invalid
 * fields throw {@link LlmProtocolException} so the strategy can count a
 * failure and keep the simulation alive.</p>
 */
public final class LlmDecisionParser {

    private LlmDecisionParser() {
    }

    public static LlmDecision parse(String rawContent) {
        if (rawContent == null || rawContent.isBlank()) {
            throw new LlmProtocolException("model returned an empty response");
        }
        String json = stripFences(rawContent.trim());

        JsonObject object;
        try {
            JsonElement element = JsonParser.parseString(json);
            if (!element.isJsonObject()) {
                throw new LlmProtocolException("response is not a JSON object");
            }
            object = element.getAsJsonObject();
        } catch (JsonSyntaxException | IllegalStateException ex) {
            throw new LlmProtocolException("invalid JSON: " + ex.getMessage(), ex);
        }

        JsonElement actionElement = object.get("action");
        if (actionElement == null || !actionElement.isJsonPrimitive()) {
            throw new LlmProtocolException("missing string field 'action'");
        }
        String action = actionElement.getAsString().trim().toUpperCase(Locale.ROOT);
        String reason = optionalString(object, "reason");

        return switch (action) {
            case "WAIT" -> LlmDecision.wait(reason);
            case "BUY" -> LlmDecision.buy(requiredSymbol(object), requiredPrice(object),
                    requiredQuantity(object), reason);
            case "SELL" -> LlmDecision.sell(requiredSymbol(object), requiredPrice(object),
                    requiredQuantity(object), reason);
            case "CANCEL" -> LlmDecision.cancel(requiredOrderId(object), reason);
            default -> throw new LlmProtocolException("unknown action '" + action + "'");
        };
    }

    /**
     * BUY/SELL must name a symbol; the strategy later verifies it is one of the
     * currently loaded instruments.
     */
    private static String requiredSymbol(JsonObject object) {
        JsonElement element = object.get("symbol");
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            throw new LlmProtocolException("missing string field 'symbol'");
        }
        String symbol = element.getAsString().trim().toUpperCase(Locale.ROOT);
        if (symbol.isEmpty()) {
            throw new LlmProtocolException("field 'symbol' must not be blank");
        }
        return symbol;
    }

    private static double requiredPrice(JsonObject object) {
        JsonElement element = object.get("price");
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            throw new LlmProtocolException("missing numeric field 'price'");
        }
        double price = element.getAsDouble();
        if (!(price > 0) || !Double.isFinite(price)) {
            throw new LlmProtocolException("price must be positive: " + price);
        }
        return price;
    }

    private static int requiredQuantity(JsonObject object) {
        JsonElement element = object.get("quantity");
        if (element == null) {
            // Some models abbreviate the field as "qty"; accept it as an alias.
            element = object.get("qty");
        }
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            throw new LlmProtocolException("missing numeric field 'quantity'");
        }
        double raw = element.getAsDouble();
        int quantity = (int) raw;
        if (quantity != raw || quantity <= 0) {
            throw new LlmProtocolException("quantity must be a positive integer: " + raw);
        }
        return quantity;
    }

    private static long requiredOrderId(JsonObject object) {
        JsonElement element = object.get("orderId");
        if (element == null || !element.isJsonPrimitive()) {
            throw new LlmProtocolException("missing field 'orderId'");
        }
        String raw = element.getAsString().trim();
        try {
            long id = Long.parseLong(raw);
            if (id <= 0) {
                throw new LlmProtocolException("orderId must be positive: " + raw);
            }
            return id;
        } catch (NumberFormatException ex) {
            throw new LlmProtocolException("orderId is not an integer: " + raw, ex);
        }
    }

    private static String optionalString(JsonObject object, String field) {
        JsonElement element = object.get(field);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (!element.isJsonPrimitive()) {
            throw new LlmProtocolException("field '" + field + "' must be a string");
        }
        String value = element.getAsString().trim();
        return value.isEmpty() ? null : value;
    }

    private static String stripFences(String value) {
        if (!value.startsWith("```")) {
            return value;
        }
        int firstNewline = value.indexOf('\n');
        if (firstNewline < 0) {
            return value;
        }
        String body = value.substring(firstNewline + 1).trim();
        if (body.endsWith("```")) {
            body = body.substring(0, body.length() - 3).trim();
        }
        return body;
    }
}
