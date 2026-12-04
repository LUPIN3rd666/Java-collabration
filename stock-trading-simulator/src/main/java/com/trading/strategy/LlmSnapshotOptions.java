package com.trading.strategy;

/**
 * Controls how much of the market is copied into the LLM prompt snapshot.
 *
 * <p>By default every symbol is included so all agents share the same public
 * information set. For a very large universe the compact mode keeps only:</p>
 * <ul>
 *   <li>symbols currently held by the agent (available, frozen or T+1);</li>
 *   <li>symbols with an active order of the agent;</li>
 *   <li>the top-N symbols by change percent.</li>
 * </ul>
 *
 * <p>When compact mode is on, the agent's information set is deliberately
 * trimmed; this must be documented when comparing strategies.</p>
 */
public final class LlmSnapshotOptions {

    /** Full-market snapshot with the default top-gainer limit. */
    public static final LlmSnapshotOptions FULL = new LlmSnapshotOptions(false, 10);

    private final boolean compact;
    private final int topGainers;

    public LlmSnapshotOptions(boolean compact, int topGainers) {
        if (topGainers < 1) {
            throw new IllegalArgumentException("topGainers must be >= 1: " + topGainers);
        }
        this.compact = compact;
        this.topGainers = topGainers;
    }

    public boolean isCompact() {
        return compact;
    }

    public int getTopGainers() {
        return topGainers;
    }

    @Override
    public String toString() {
        return "LlmSnapshotOptions[compact=" + compact + ", topGainers=" + topGainers + ']';
    }
}
