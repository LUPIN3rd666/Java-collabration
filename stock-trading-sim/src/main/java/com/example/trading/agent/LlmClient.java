package com.example.trading.agent;

import java.util.Locale;

/**
 * LLM 客户端（简化版）。
 */
public class LlmClient {

    private final String apiKey;

    public LlmClient() {
        this.apiKey = System.getenv("LLM_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            System.out.println("[LlmClient] LLM_API_KEY not set, AI uses random strategy.");
        }
    }

    public boolean isAvailable() { return apiKey != null && !apiKey.isBlank(); }

    public Decision decide(String prompt) {
        return Decision.hold();
    }

    public static class Decision {
        public final String action;
        public final double price;
        public final int quantity;

        public Decision(String action, double price, int quantity) {
            this.action = action;
            this.price = price;
            this.quantity = quantity;
        }

        public static Decision hold() { return new Decision("HOLD", 0, 0); }
    }
}