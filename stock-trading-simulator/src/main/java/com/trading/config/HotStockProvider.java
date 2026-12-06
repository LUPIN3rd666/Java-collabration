package com.trading.config;

import java.io.IOException;
import java.util.List;

/**
 * Process-wide cache for the startup hot list.
 *
 * <p>The upstream is queried at most once per configured URL/limit, and the
 * result (including a failed/empty result) is reused by the GUI and by every
 * later {@code ConfigLoader} call in the same process. No tick-time code ever
 * performs this I/O.</p>
 */
public final class HotStockProvider {

    private static String cacheKey = "";
    private static List<HotStock> cache = List.of();
    private static boolean loaded;

    private HotStockProvider() {
    }

    /**
     * @return hot list, or an empty list when the upstream failed
     */
    public static synchronized List<HotStock> load(String url, int limit, long timeoutMillis) {
        String key = url + "|" + limit + "|" + timeoutMillis;
        if (loaded && key.equals(cacheKey)) {
            return cache;
        }
        try {
            cache = HotStockFetcher.fetch(url, limit, timeoutMillis);
            if (cache.isEmpty()) {
                System.err.println("WARNING: hot-list returned no usable symbols; using backup pool");
            }
        } catch (IOException | InterruptedException | RuntimeException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            System.err.println("WARNING: cannot load hot-list (" + ex.getMessage()
                    + "); using backup pool");
            cache = List.of();
        }
        cacheKey = key;
        loaded = true;
        return cache;
    }

    /**
     * Clears the cache; used by tests and by an explicit reset.
     */
    public static synchronized void reset() {
        cache = List.of();
        cacheKey = "";
        loaded = false;
    }

    /**
     * @return hot-list Chinese name for the symbol, or an empty string when it
     *         is a backup symbol or the cache is not loaded
     */
    public static synchronized String nameOf(String symbol) {
        for (HotStock stock : cache) {
            if (stock.getSymbol().equals(symbol)) {
                return stock.getName();
            }
        }
        return "";
    }
}
