package com.trading.ui.javafx.service;

import java.util.ArrayList;
import java.util.List;

/**
 * Collects resources that must be released together when a run or view is
 * replaced, so a stale backend listener cannot keep the old market alive.
 */
public final class SubscriptionBag implements AutoCloseable {

    private final List<AutoCloseable> items = new ArrayList<>();
    private boolean closed;

    public <T extends AutoCloseable> T add(T item) {
        if (closed) {
            throw new IllegalStateException("SubscriptionBag is already closed");
        }
        items.add(item);
        return item;
    }

    public void addCleanup(Runnable cleanup) {
        add((AutoCloseable) cleanup::run);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        for (AutoCloseable item : items) {
            try {
                item.close();
            } catch (Exception ignored) {
                // Cleanup must not abort the remaining releases.
            }
        }
        items.clear();
    }

    public boolean isClosed() {
        return closed;
    }
}
