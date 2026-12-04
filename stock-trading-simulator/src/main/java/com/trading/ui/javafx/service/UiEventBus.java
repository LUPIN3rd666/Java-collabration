package com.trading.ui.javafx.service;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Tiny typed event bus for the UI layer.
 *
 * <p>It is deliberately not the backend event system: backend listeners stay
 * on {@code MatchingEngine} / {@code SimulationMarket}. This bus only carries
 * presentation events and returns a {@link Subscription} that controllers must
 * close when a view or run is replaced.</p>
 */
public final class UiEventBus {

    private final List<Sub<?>> subscriptions = new CopyOnWriteArrayList<>();

    public <T> Subscription subscribe(Class<T> type, Consumer<T> consumer) {
        Sub<T> sub = new Sub<>(type, consumer);
        subscriptions.add(sub);
        return sub;
    }

    public void publish(Object event) {
        if (event == null) {
            return;
        }
        for (Sub<?> sub : subscriptions) {
            sub.deliver(event);
        }
    }

    public void clear() {
        for (Sub<?> sub : subscriptions) {
            sub.active = false;
        }
        subscriptions.clear();
    }

    public int size() {
        return subscriptions.size();
    }

    /**
     * Closeable subscription handle; closing twice is safe.
     */
    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    private final class Sub<T> implements Subscription {

        private final Class<T> type;
        private final Consumer<T> consumer;
        private volatile boolean active = true;

        private Sub(Class<T> type, Consumer<T> consumer) {
            this.type = type;
            this.consumer = consumer;
        }

        @SuppressWarnings("unchecked")
        private void deliver(Object event) {
            if (active && type.isInstance(event)) {
                consumer.accept((T) event);
            }
        }

        @Override
        public void close() {
            if (active) {
                active = false;
                UiEventBus.this.subscriptions.remove(this);
            }
        }
    }
}
