package com.trading.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Fetches the A-share hot list once at startup from Eastmoney's public ranking
 * endpoint.
 *
 * <p>The response shape used here is
 * {@code data.diff[].{f12 code, f14 name, f2 last price}}. Suspended or
 * non-numeric prices are skipped. The caller must provide a fallback (the fixed
 * backup pool) because this is an external, best-effort source.</p>
 */
public final class HotStockFetcher {

    private HotStockFetcher() {
    }

    public static List<HotStock> fetch(String url, int limit, long timeoutMillis)
            throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(3_000, timeoutMillis)))
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(timeoutMillis))
                .header("User-Agent", "Mozilla/5.0 stock-trading-simulator")
                .GET()
                .build();
        HttpResponse<String> response = client.send(request,
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("hot-list HTTP " + response.statusCode());
        }
        return parse(response.body(), limit);
    }

    /**
     * Parses the Eastmoney JSON payload. Exposed for unit tests.
     */
    public static List<HotStock> parse(String body, int limit) throws IOException {
        List<HotStock> result = new ArrayList<>();
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonObject data = root.getAsJsonObject("data");
            if (data == null) {
                return result;
            }
            JsonElement diffElement = data.get("diff");
            if (diffElement == null || !diffElement.isJsonArray()) {
                return result;
            }
            JsonArray diff = diffElement.getAsJsonArray();
            for (JsonElement element : diff) {
                if (result.size() >= limit) {
                    break;
                }
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject row = element.getAsJsonObject();
                String code = text(row, "f12");
                String name = text(row, "f14");
                double price = number(row, "f2");
                if (code.isEmpty() || !(price > 0)) {
                    continue;
                }
                result.add(new HotStock(code.toUpperCase(Locale.ROOT), name, price));
            }
        } catch (RuntimeException ex) {
            throw new IOException("cannot parse hot-list response", ex);
        }
        return List.copyOf(result);
    }

    private static String text(JsonObject row, String field) {
        JsonElement element = row.get(field);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return "";
        }
        return element.getAsString().trim();
    }

    private static double number(JsonObject row, String field) {
        JsonElement element = row.get(field);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return 0.0;
        }
        try {
            return element.getAsDouble();
        } catch (RuntimeException ex) {
            return 0.0;
        }
    }
}
